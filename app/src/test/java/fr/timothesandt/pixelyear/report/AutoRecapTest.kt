package fr.timothesandt.pixelyear.report

import android.content.Context
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.story.FakeStoryteller
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.story.STORY
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** « Voir le récap » ouvre les stories, et l'IA les écrit seule si elle est autorisée : une fois, et jamais sans accord. */
@RunWith(AndroidJUnit4::class)
class AutoRecapTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private var scenario: ActivityScenario<MainActivity>? = null
    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val key = "sk-ceci-est-une-fausse-cle-WXYZ"

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.connections.vault.secret = { secret }
        // Sans animations, aucune story n'avance seule : la première reste à l'écran.
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        runBlocking { listOf(90, 40, 55, 62, 71, 58).forEachIndexed { i, score -> app.database.journalDao().saveDay(today.minusDays(i.toLong()), score, if (i == 0) "Mot intime, écrit ce soir." else null) } }
    }

    @After
    fun tearDown() {
        scenario?.close()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        app.closeAfterWork()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun has(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun isShown(text: String) = has(hasText(text, substring = true))
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { has(matcher and hasClickAction()) }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun press(text: String) = press(hasText(text))
    private fun report() = runBlocking { app.database.reportDao().observe(2026).first() }
    private fun openRecap() {
        scenario?.close()
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        press("Voir le récap")
    }
    private fun waitStories() = waitUntilIdle { has(hasTestTag(STORY)) }
    /** L'action du lecteur d'écran, plutôt qu'un toucher qui pourrait se perdre pendant l'ouverture. */
    private fun toEnd() = waitUntilIdle {
        val next = compose.onAllNodes(hasContentDescription("Story ", substring = true)).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsActions.CustomActions)?.find { it.label == "Suivante" }
        if (!isShown("Revoir")) compose.runOnUiThread { next?.action?.invoke() }
        isShown("Revoir")
    }

    private fun claude(authorized: Boolean = true): Connection {
        val connection = checkNotNull(app.connections.add(Provider.CLAUDE, "", "", key))
        app.reports.setWriter(connection)
        if (authorized) app.reports.consent()
        return connection
    }

    private fun answering(vararg answers: (String) -> String): FakeService {
        lateinit var service: FakeService
        service = FakeService(answer = {
            val asked = JSONObject(service.requests.last().body).getJSONArray("messages").getJSONObject(0).getString("content")
            """{"content":[{"type":"text","text":${JSONObject.quote(answers[(service.requests.size - 1).coerceAtMost(answers.lastIndex)](asked))}}],"stop_reason":"end_turn","usage":{"input_tokens":3000,"output_tokens":2000}}"""
        })
        app.onlineWriter.gateway.open = service::open
        return service
    }

    @Test
    fun `autorisee en ligne - le recap se fait seul, une fois, et le texte parti se retrouve`() {
        claude()
        answering(FakeStoryteller::answer).use { service ->
            openRecap()
            waitFor("Calme semble être le mot ici.")
            assertEquals(1, service.requests.size)
            assertEquals(ReportAuthor.API, report()?.author)
            openRecap()
            waitFor("Calme semble être le mot ici.")
            assertEquals("déjà fait", 1, service.requests.size)
            val sent = app.sentLog.list.value.single()
            val text = JSONObject(service.requests.single().body).getJSONArray("messages").getJSONObject(0).getString("content")
            assertEquals("mot pour mot", text, app.sentLog.text(sent.id))
            assertTrue("Mot intime" in text)
            assertFalse("jamais la clé", app.filesDir.resolve("sent").listFiles()!!.any { key in it.readText() })
            assertEquals("Claude" to 3000, sent.service to sent.spent?.read)
            app.sentLog.clear()
            assertEquals(0, app.sentLog.list.value.size)
        }
    }

    @Test
    fun `aucun octet avant l'accord, et il se perd si le service ou le contenu change`() {
        val connection = claude(authorized = false)
        answering(FakeStoryteller::answer).use { service ->
            openRecap()
            waitStories()
            assertFalse(isShown("Interprété par l’IA"))
            assertEquals(0, service.requests.size)
            app.reports.consent()
            assertEquals(ReportWriter.ONLINE, app.reports.writer.value)
            app.reports.setParts(ReportPart.DEFAULT - ReportPart.TAGS)
            assertEquals("en enlever ne demande rien", ReportWriter.ONLINE, app.reports.writer.value)
            app.reports.setParts(ReportPart.DEFAULT + ReportPart.CITIES)
            assertEquals("en ajouter redemande", ReportWriter.NOBODY, app.reports.writer.value)
            app.reports.setParts(ReportPart.DEFAULT)
            assertEquals("et ne revient pas seul", ReportWriter.NOBODY, app.reports.writer.value)
            app.reports.consent()
            app.connections.setModel(connection.id, "claude-haiku-5-5")
            assertEquals("un autre modèle du même service", ReportWriter.ONLINE, app.reports.writer.value)
            val other = checkNotNull(app.connections.add(Provider.MISTRAL, "", "", key))
            app.reports.setWriter(other)
            assertEquals(ReportWriter.NOBODY, app.reports.writer.value)
            app.reports.setWriter(connection)
            assertEquals("revenir au premier le redemande", ReportWriter.NOBODY, app.reports.writer.value)
            app.reports.consent()
            app.reports.turn(false)
            app.reports.turn(true)
            assertEquals("rallumer aussi", ReportWriter.NOBODY, app.reports.writer.value)
            assertEquals(0, service.requests.size)
        }
    }

    @Test
    fun `un serveur deplace n'est plus celui qui etait autorise`() {
        val home = checkNotNull(app.connections.add(Provider.OTHER, "Maison", "https://un.maison/v1", ""))
        app.connections.setModel(home.id, "modele")
        app.reports.setWriter(checkNotNull(app.connections.find(home.id)))
        app.reports.consent()
        assertEquals(ReportWriter.ONLINE, app.reports.writer.value)
        app.connections.edit(home.id, "Maison", "https://deux.maison/v1", "")
        assertEquals(ReportWriter.NOBODY, app.reports.writer.value)
    }

    @Test
    fun `echec - les stories de l'app, la raison, et aucun nouvel essai sans geste`() {
        claude()
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Claude est en panne ou débordé")
            waitStories()
            openRecap()
            waitStories()
            assertEquals("un seul essai automatique", 1, service.requests.size)
        }
        answering(FakeStoryteller::answer).use { service ->
            press("Réessayer")
            waitFor("Calme semble être le mot ici.")
            assertEquals(1, service.requests.size)
        }
    }

    @Test
    fun `fermee pendant l'envoi - rien ne repart seul, et c'est dit`() {
        app.getSharedPreferences("sending", Context.MODE_PRIVATE).edit(commit = true) { putString("2026", "Claude") }
        claude()
        app.getSharedPreferences("reports", Context.MODE_PRIVATE).edit(commit = true) { putBoolean("tried_2026 en cours", true) }
        openRecap()
        waitFor("s’est fermée pendant l’envoi à Claude")
        waitStories()
    }

    @Test
    fun `rotation et depart pendant l'attente - toujours un seul envoi, puis couper l'annule`() {
        claude()
        val answers = CountDownLatch(1)
        FakeService(500, beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }).use { service ->
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Envoyé à Claude")
            scenario!!.recreate()
            waitFor("Envoyé à Claude")
            openRecap()
            waitFor("Envoyé à Claude")
            press("Voir sans IA")
            waitStories()
            app.reports.turn(false)
            waitUntilIdle { app.onlineWriter.state.value is AiState.Idle }
            answers.countDown()
            assertEquals(1, service.requests.size)
            assertNull(report())
        }
        // Coupée : aucun chemin ne demande plus rien.
        app.onlineWriter.gateway.open = { error("connexion non prévue") }
        openRecap()
        waitStories()
        assertFalse(isShown("Interprété par l’IA"))
    }

    @Test
    fun `un nouveau recap ne remplace l'ancien que s'il est reussi`() {
        val old = "[texte]\n## Un début calme\nCe début semble calme.\n[jours:annee]\n\n[question]\nEt la suite ?"
        runBlocking { app.database.reportDao().put(YearReportEntity(2026, old, ReportAuthor.API, today)) }
        claude()
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Ce début semble calme.")
            assertEquals("il existe : rien ne part", 0, service.requests.size)
            toEnd()
            press("Refaire")
            waitUntilIdle { service.requests.size == 1 }
            waitUntilIdle { isShown("Claude est en panne") }
            assertEquals(old, report()?.text)
        }
    }

    @Test
    fun `une journee corrigee depuis - proposer la mise a jour, sans la faire`() {
        claude()
        answering(FakeStoryteller::answer, { FakeStoryteller.answer(it).replace("Calme", "Brume") }).use { service ->
            openRecap()
            waitFor("Calme semble être le mot ici.")
            assertFalse(isShown("Tes journées ont changé"))
            runBlocking { app.database.journalDao().saveDay(today.minusDays(2), 20, "Corrigé après coup.") }
            waitFor("Tes journées ont changé")
            assertEquals(1, service.requests.size)
            press("Mettre à jour")
            waitFor("Brume semble être le mot ici.")
            assertEquals(2, service.requests.size)
            waitUntilIdle { !isShown("Tes journées ont changé") }
        }
    }

    @Test
    fun `supprimer le recap n'en demande pas un autre`() {
        claude()
        answering(FakeStoryteller::answer).use { service ->
            openRecap()
            waitFor("Calme semble être le mot ici.")
            toEnd()
            press("Supprimer ce récap")
            press("Effacer")
            waitUntilIdle { report() == null }
            openRecap()
            waitStories()
            assertEquals(1, service.requests.size)
        }
    }

    @Test
    fun `un recap importe puis supprime ne se refait pas seul non plus`() {
        runBlocking { app.database.reportDao().put(YearReportEntity(2026, "[texte]\n## Un début calme\nCe début semble calme.\n[jours:annee]", ReportAuthor.APP, today)) }
        claude()
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Ce début semble calme.")
            toEnd()
            press("Supprimer ce récap")
            press("Effacer")
            waitUntilIdle { report() == null }
            openRecap()
            waitStories()
            assertEquals(0, service.requests.size)
        }
    }

    @Test
    fun `une reponse deja payee se lit, au lieu d'en demander une autre`() {
        claude()
        val answers = CountDownLatch(1)
        lateinit var service: FakeService
        service = FakeService(beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }, answer = {
            val asked = JSONObject(service.requests.last().body).getJSONArray("messages").getJSONObject(0).getString("content")
            """{"content":[{"type":"text","text":${JSONObject.quote(FakeStoryteller.answer(asked))}}],"stop_reason":"end_turn","usage":{"input_tokens":3000,"output_tokens":2000}}"""
        })
        service.use {
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Envoyé à Claude")
            press("Voir sans IA")
            waitStories()
            answers.countDown()
            waitUntilIdle { 2026 in app.reports.incoming.value }
            toEnd()
            press("Voir avec l’IA")
            waitFor("Calme semble être le mot ici.")
            assertEquals(1, service.requests.size)
        }
    }

    @Test
    fun `passer a une autre IA arrete l'envoi, et sa correction prevue ne part pas`() {
        claude()
        val answers = CountDownLatch(1)
        FakeService(body = """{"content":[{"type":"text","text":"Désolé."}],"stop_reason":"end_turn"}""", beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }).use { service ->
            app.onlineWriter.gateway.open = service::open
            openRecap()
            waitFor("Envoyé à Claude")
            app.reports.setWriter(ReportWriter.APP)
            answers.countDown()
            waitUntilIdle { app.onlineWriter.state.value is AiState.Idle }
            Thread.sleep(300)
            assertEquals(1, service.requests.size)
        }
    }

    @Test
    fun `la seconde demande est aussi dans ce qui a ete envoye, et la raison survit a une fermeture`() {
        claude()
        answering({ "Désolé, non." }).use { service ->
            openRecap()
            waitFor("rien n’a pu en être gardé")
            assertEquals(2, service.requests.size)
            val turns = JSONObject(service.requests.last().body).getJSONArray("messages")
            val sent = checkNotNull(app.sentLog.text(app.sentLog.list.value.single().id))
            repeat(3) { assertTrue("$it", turns.getJSONObject(it).getString("content") in sent) }
            assertEquals(AiFailure.UNUSABLE to "Claude", Reports(app).lastFailure(2026)?.let { it.why to it.service })
        }
    }

    @Test
    fun `rien de coche n'a de contenu - le dire, sans attendre une reponse qui ne viendra pas`() {
        claude()
        app.reports.setParts(emptySet())
        assertEquals("décocher ne retire pas l'accord", ReportWriter.ONLINE, app.reports.writer.value)
        openRecap()
        waitFor("Il n’y a rien à envoyer")
        waitStories()
    }

    @Test
    fun `une journee notee pendant l'attente rend le recap perime`() {
        claude()
        answering({ asked ->
            runBlocking { app.database.journalDao().saveDay(today.minusDays(3), 12, "Noté pendant l’attente.") }
            FakeStoryteller.answer(asked)
        }).use {
            openRecap()
            waitFor("Calme semble être le mot ici.")
            waitFor("Tes journées ont changé")
        }
    }

    @Test
    fun `reglage d'avant - une IA du telephone reste autorisee, un service en ligne non`() {
        val preferences = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
        fun before(writer: ReportWriter?): Reports {
            preferences.edit(commit = true) {
                clear()
                if (writer != null) putString("writer", writer.name)
            }
            return Reports(app)
        }
        app.connections.choose(checkNotNull(app.connections.add(Provider.CLAUDE, "", "", key)).id)
        assertEquals(ReportWriter.NOBODY, before(null).writer.value)
        assertEquals(ReportWriter.PHONE, before(ReportWriter.PHONE).writer.value)
        assertEquals(ReportWriter.APP, before(ReportWriter.APP).writer.value)
        val online = before(ReportWriter.ONLINE)
        assertEquals("choisie, pas autorisée", ReportWriter.ONLINE to ReportWriter.NOBODY, online.picked.value to online.writer.value)
    }

    @Test
    fun `l'IA du telephone pas encore telechargee - les stories de l'app, et de quoi la preparer`() {
        app.phoneWriter.isSupported = true
        app.reports.setWriter(ReportWriter.PHONE)
        openRecap()
        waitFor("n’est pas encore prête")
        waitStories()
    }
}
