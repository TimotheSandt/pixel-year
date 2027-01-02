package fr.timothesandt.pixelyear.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.style.StyleSpan
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.RecapEntity
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.report.AnswerCheck
import fr.timothesandt.pixelyear.report.FakeWriter
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.story.FakeStoryteller
import fr.timothesandt.pixelyear.ui.Destination
import java.io.File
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
import org.robolectric.shadows.ShadowStatFs

@RunWith(AndroidJUnit4::class)
class ReportScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val first = today.minusDays(5)
    private val clipboard = app.getSystemService(ClipboardManager::class.java)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        // Sans animations, aucune story n'avance seule.
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        runBlocking {
            app.database.journalDao().saveDay(today, 90, "Mot intime, écrit ce soir.")
            listOf(40, 55, 62, 71, 58).forEachIndexed { i, score -> app.database.journalDao().saveDay(today.minusDays(i + 1L), score, if (i == 4) "Journal du matin, à garder pour moi." else null) }
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        app.closeAfterWork()
    }

    private fun report() = runBlocking { app.database.reportDao().observe("2026").first() }
    private fun launch(intent: Intent) {
        scenario = ActivityScenario.launch(intent)
    }
    private fun open(destination: Destination) = launch(shadowOf(destination.pendingIntent(app)).savedIntent)

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { compose.onAllNodes(matcher and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun press(text: String) = press(hasText(text))

    private fun shared(text: String?) = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    private fun isReceiving() = app.packageManager.getComponentEnabledSetting(ComponentName(app, "fr.timothesandt.pixelyear.ReceiveReport")) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    @Test
    fun `personne au depart - le recap n'en parle pas, et rien n'est recu`() {
        open(Destination.Year)
        press("Voir le récap")
        press(hasContentDescription("Voir la page complète"))
        waitFor("6 journées comptent")
        assertFalse(isShown("Récap par IA"))
        assertFalse(isReceiving())
        assertNull(app.reports.receive("Un texte"))
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `reglage - mon app d'IA apparait dans le partage, puis disparait`() {
        open(Destination.Year)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        press(hasText("Qui écrit le récap ?", substring = true))
        press(hasText("Mon app d’IA", substring = true))
        waitUntilIdle { app.reports.writer.value == ReportWriter.APP }
        assertTrue(isReceiving())
        app.reports.setWriter(ReportWriter.NOBODY)
        assertFalse(isReceiving())
    }

    @Test
    fun `ce qui part se voit en entier, et un texte se retire avant l'envoi`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Raconte mon année 2026 en stories")
        waitFor("« Mot intime, écrit ce soir. »")
        waitFor("Textes qui partent : 2 sur 2")
        press("Retirer des textes")
        press(hasText("Journal du matin, à garder pour moi.") and isToggleable())
        waitFor("Textes qui partent : 1 sur 2")
        waitUntilIdle { !isShown("« Journal du matin") }
        // Gardé pour la fois suivante, même si un import change le numéro d'un moment.
        assertEquals(1, Reports(app).without.value.count { it == "jour-$first" })
        press(hasContentDescription("Retour") and hasAnyAncestor(isDialog()))
        press("Envoyer à mon app d’IA")
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, sent.action)
        val text = sent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue("exactement ce qui est montré", compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `annee tres ecrite - le debut le dit, le reste se lit en entier, et un texte s'y cherche`() {
        runBlocking { repeat(40) { i -> app.database.journalDao().saveDay(today.minusDays(10L + i), 50, if (i == 30) "La guitare de Zoé." else "Une journée ordinaire à raconter, numéro $i. ".repeat(6)) } }
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Ce n’est que le début")
        assertFalse(isShown("La guitare de Zoé."))
        press("Lire le texte entier")
        waitFor("Tout ce qui part")
        press(hasContentDescription("Retour") and hasAnyAncestor(isDialog()))
        press("Retirer des textes")
        waitFor("Chercher dans mes textes")
        compose.onNode(hasSetTextAction()).performTextReplacement("guitare de zoe")
        press(hasText("La guitare de Zoé.") and isToggleable())
        waitFor("Textes qui partent : 41 sur 42")
        assertFalse("les autres ne sont plus dans la liste", compose.onAllNodes(hasText("Une journée ordinaire", substring = true) and isToggleable()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `coller la reponse, la relire, la garder, la corriger, l'effacer`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        press("Copier le texte")
        press("Coller la réponse")
        waitFor("Il n’y a pas de réponse à coller")
        clipboard.setPrimaryClip(ClipData.newPlainText("", "  Tu as vécu une belle année. "))
        press("Coller la réponse")
        waitFor("est un simple texte")
        assertNull("rien avant l'accord", report())
        press("Garder ce récap")
        waitFor("Écrit par ton app d’IA, le 16 septembre 2026")
        assertEquals("Tu as vécu une belle année.", report()?.text)
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextReplacement("Une année.")
        press("Garder ce récap")
        waitFor(", corrigé par toi")
        assertEquals("Une année." to true, report()?.let { it.text to it.edited })
        press("Effacer")
        press(hasText("Effacer") and hasAnyAncestor(isDialog()))
        waitUntilIdle { report() == null }
        waitFor("1. Ce que tu confies")
    }

    @Test
    fun `une reponse partagee s'ouvre a relire, pour l'annee demandee`() {
        app.reports.setWriter(ReportWriter.APP)
        app.reports.markAsked("2025", "demande")
        launch(shared("Réponse de l’IA"))
        waitFor("Récap par IA 2025")
        waitFor("Réponse de l’IA")
        press("Annuler")
        waitFor("Pas encore de quoi raconter cette année")
        assertNull(runBlocking { app.database.reportDao().observe("2025").first() })
    }

    @Test
    fun `une reponse arrivee alors que le rapport est deja ouvert n'est pas perdue`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        press("Copier le texte")
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared("Réponse tardive")) }
        waitFor("Réponse tardive")
        press("Garder ce récap")
        waitUntilIdle { report()?.text == "Réponse tardive" }
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `une reponse attend sa propre annee, meme apres une fermeture, et n'est pas la demande`() {
        app.reports.setWriter(ReportWriter.APP)
        app.reports.offer(Reports.Answer("2025", "Pour 2025", ReportAuthor.PHONE))
        open(Destination.Report(RecapScope.Year(2026)))
        press("Copier le texte")
        val asked = clipboard.primaryClip!!.getItemAt(0).text
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared(asked.toString())) }
        waitFor("1. Ce que tu confies")
        assertFalse("sa propre demande n'est pas une réponse", isShown("Relis-le avant de le garder"))
        val styled = SpannableString("Pour 2026").apply { setSpan(StyleSpan(Typeface.BOLD), 0, 4, 0) }
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared(null).putExtra(Intent.EXTRA_TEXT, styled as CharSequence)) }
        waitFor("Pour 2026")
        press("Garder ce récap")
        waitUntilIdle { report()?.text == "Pour 2026" }
        assertEquals("celle de 2025 attend toujours", setOf("2025"), app.reports.incoming.value.keys)
        assertEquals("même relue depuis le téléphone", mapOf("2025" to Reports.Answer("2025", "Pour 2025", ReportAuthor.PHONE)), Reports(app).incoming.value)
    }

    @Test
    fun `les cases restent comme elles sont apres une reponse annulee, et rien de vide ne part`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        press(hasText("Mes chiffres, et le nom de mes catégories") and isToggleable())
        press(hasText("Mes textes, en entier") and isToggleable())
        waitFor("Il n’y a rien à envoyer dans ce que tu as coché")
        press(hasText("Mes textes, en entier") and isToggleable())
        waitFor("« Mot intime, écrit ce soir. »")
        clipboard.setPrimaryClip(ClipData.newPlainText("", "Réponse"))
        press("Coller la réponse")
        waitFor("est un simple texte")
        press("Annuler")
        waitFor("« Mot intime, écrit ce soir. »")
        assertFalse("la partie refusée ne revient pas", isShown("Moyenne de l’année"))
    }

    @Test
    fun `un texte non attendu ou demesure est sans effet`() {
        launch(shared("Spam"))
        waitFor("Mercredi 16 septembre")
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
        app.reports.setWriter(ReportWriter.APP)
        assertNull(app.reports.receive("  "))
        app.reports.receive("a".repeat(90_000))
        assertEquals(AnswerCheck.LONGEST, app.reports.incoming.value.values.single().text.length)
    }

    @Test
    fun `l'IA du telephone - la choisir, lui donner son fichier, ecrire, relire, garder`() {
        val file = File(app.cacheDir, "bon.litertlm").apply { writeBytes(ByteArray(1_000) { 7 }) }
        val phone = app.phoneWriter
        phone.isSupported = true
        phone.model.expect(file)
        phone.open = { FakeWriter(FakeWriter.COPY) }
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        open(Destination.Year)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        press(hasText("Qui écrit le récap ?", substring = true))
        press(hasText("L’IA du téléphone", substring = true))
        waitFor("À télécharger (2,5 Go)")
        press("Télécharger l’IA")
        waitFor("Attends-toi à peu de différence")
        scenario!!.close()

        open(Destination.Report(RecapScope.Year(2026)))
        waitUntilIdle {
            // L'écran vient de charger : un premier toucher peut se perdre.
            if (isShown("Préparer l’IA")) press("Préparer l’IA")
            isShown("J’ai déjà le fichier")
        }
        runBlocking { phone.model.import(file.toUri()).join() }
        waitFor("L’IA est prête.")
        press(hasContentDescription("Retour"))
        waitFor("Elle peut se tromper.")
        waitUntilIdle {
            if (compose.onAllNodes(hasText("Écrire") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()) press("Écrire")
            report() != null
        }
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Phrase de l’IA", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ReportAuthor.PHONE, report()?.author)
        assertTrue(report()!!.text, "[graphique:annee]\n" in report()!!.text)
        assertFalse("aucun texte de la personne n'y est recopié", "Mot intime" in report()!!.text)
        assertFalse(isShown("[graphique"))
    }

    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun authorize(connection: Connection) {
        app.reports.setWriter(connection)
        app.reports.consent()
    }
    private fun connect(provider: Provider): Connection {
        app.connections.vault.secret = { secret }
        return checkNotNull(app.connections.add(provider, "", "", "sk-ceci-est-une-fausse-cle-WXYZ"))
    }

    @Test
    fun `IA en ligne - lire a qui et combien, envoyer, comprendre une erreur, garder`() {
        app.reports.setWriter(ReportWriter.ONLINE)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Aucune IA")
        authorize(connect(Provider.CLAUDE))
        val online = app.onlineWriter
        waitFor("À Claude (api.anthropic.com), modèle « claude-opus-5-6 »")
        waitFor("Coût estimé : 0,06 $")
        waitFor("Au plus deux demandes")
        waitFor("La forme attendue de la réponse part aussi")
        waitFor("sous 30 jours")
        FakeService(401).use { service ->
            online.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude refuse ta clé")
            waitFor("(code 401)")
            waitFor("Le récap de l’app est toujours là")
        }
        answering({ FakeStoryteller.answer(it) + "\n" }) { service ->
            press("Envoyer")
            waitFor("Calme semble être le mot ici.")
            waitFor("D’après 6 jours notés")
            assertEquals(1, service.requests.size)
            assertTrue("ses textes partent, puisqu'ils sont cochés", "Mot intime" in service.requests.single().body)
        }
        assertEquals(ReportAuthor.API, report()?.author)
        listOf("[", "##", "{", "graphique:").forEach { assertFalse("« $it » à l'écran", isShown(it)) }
        assertTrue("les constats par leur clé", "[jours:annee]" in report()!!.text)
    }

    /** Un faux Claude, qui lit la demande et y répond par [answer]. */
    private fun answering(answer: (String) -> String, then: (FakeService) -> Unit) {
        lateinit var service: FakeService
        service = FakeService(answer = {
            val asked = JSONObject(service.requests.last().body).getJSONArray("messages").getJSONObject(0).getString("content")
            """{"content":[{"type":"text","text":${JSONObject.quote(answer(asked))}}],"stop_reason":"end_turn","usage":{"input_tokens":1000,"output_tokens":2000}}"""
        })
        service.use {
            app.onlineWriter.gateway.open = it::open
            then(it)
        }
    }

    private fun keep(text: String, edited: Boolean = false) = runBlocking { app.database.reportDao().put(RecapEntity("2026", text, ReportAuthor.API, today, edited)) }
    private val kept = "## Un début calme\nCe début semble calme.\n[jours:annee]\n\n[graphique:annee]\nPeu de jours, mais ils varient.\n\n[question]\nEt la suite ?"

    @Test
    fun `rien d'utilisable - deux demandes, leur cout, et rien a garder`() {
        authorize(connect(Provider.CLAUDE))
        open(Destination.Report(RecapScope.Year(2026)))
        answering({ "Désolé, non." }) { service ->
            press("Envoyer")
            waitFor("rien n’a pu en être gardé")
            waitFor("Coût réel : 0,09 $ (2000 jetons lus, 4000 écrits)")
            assertEquals(2, service.requests.size)
        }
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `un passage refuse se dit, et la personne corrige avant de garder`() {
        app.reports.offer(Reports.Answer("2026", "$kept\n\n## Faux\nUne moyenne de 9,9 partout.\n[jours:annee]", ReportAuthor.API))
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Un début calme")
        assertEquals(mapOf("2026" to 1), app.reports.removedPassages.value)
        assertFalse("9,9" in report()!!.text)
        scenario!!.close()
        open(Destination.Report(RecapScope.Year(2026)))
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction() and hasText("Ce début semble calme.")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction() and hasText("Ce début semble calme.")).performTextReplacement("Mes mots [à moi].")
        press("Garder ce récap")
        waitFor(", corrigé par toi")
        assertEquals(true, report()?.edited)
        waitFor("Mes mots (à moi).")
    }

    @Test
    fun `une reponse payee arrivee pendant une correction attend son tour`() {
        keep(kept)
        open(Destination.Report(RecapScope.Year(2026)))
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction() and hasText("Ce début semble calme.")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction() and hasText("Ce début semble calme.")).performTextReplacement("Mes mots.")
        app.reports.offer(Reports.Answer("2026", "Réponse suivante", ReportAuthor.APP))
        press("Garder ce récap")
        waitUntilIdle { report()?.edited == true }
        assertEquals(Triple(true, ReportAuthor.API, true), report()?.let { Triple("Mes mots." in it.text, it.author, it.edited) })
        waitFor("Réponse suivante")
        assertEquals("Réponse suivante", app.reports.incoming.value["2026"]?.text)
    }

    @Test
    fun `une correction n'est pas ecrasee par une reponse demandee avant, sauf si on la prend`() {
        keep(kept)
        open(Destination.Report(RecapScope.Year(2026)))
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction() and hasText("Ce début semble calme.")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction() and hasText("Ce début semble calme.")).performTextReplacement("Mes mots.")
        app.reports.offer(Reports.Answer("2026", kept.replace("semble calme", "semble vif"), ReportAuthor.API))
        press("Garder ce récap")
        waitFor("Un nouveau récap est arrivé")
        assertTrue("Mes mots." in report()!!.text)
        press("Garder le mien")
        waitUntilIdle { app.reports.incoming.value.isEmpty() }
        assertEquals(true, report()?.edited)
        app.reports.offer(Reports.Answer("2026", kept.replace("semble calme", "semble vif"), ReportAuthor.API))
        press("Le prendre")
        waitUntilIdle { "semble vif" in report()!!.text }
    }

    @Test
    fun `les cles des constats d'une annee survivent a une demande pour une autre`() {
        app.reports.markAsked("2026", "a", listOf("annee", "mois.1"))
        app.reports.markAsked("2025", "b", listOf("serie"))
        assertEquals(listOf("annee", "mois.1"), app.reports.askedKeys("2026"))
        assertEquals(listOf("serie"), app.reports.askedKeys("2025"))
        assertNull(app.reports.askedKeys("2024"))
    }

    @Test
    fun `voir en stories, puis recap sans IA, et rien n'est efface`() {
        keep(kept)
        app.settings.saveAiPhrases(false)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Un début calme")
        press("Voir en stories")
        waitFor("Ce début semble calme.")
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Fermer les stories")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("les stories demandées ici ont leurs phrases", app.settings.aiPhrases.value)
        press(hasContentDescription("Fermer les stories"))
        press("Récap sans IA")
        waitFor("Récap 2026")
        waitFor("6 journées comptent")
        assertFalse(app.settings.aiPhrases.value)
        assertEquals(kept, report()?.text)
    }

    @Test
    fun `un ancien rapport se lit et se corrige tel quel`() {
        val old = "Une année à part.\n\nLe 1er mai, 9,5 : « Plage [avec Lou] »"
        keep(old)
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor(old)
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction() and hasText(old)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextReplacement("$old !")
        press("Garder ce récap")
        waitUntilIdle { report()?.text == "$old !" }
    }

    @Test
    fun `une reponse d'app sans rien de vrai - demander une correction, sans rien garder`() {
        app.reports.setWriter(ReportWriter.APP)
        app.reports.offer(Reports.Answer("2026", "## Faux\nUne moyenne de 9,9 partout.\n[jours:1]", ReportAuthor.APP))
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("n’a pu être confirmé par tes données")
        assertFalse(isShown("9,9"))
        press("Copier la demande de correction")
        assertTrue("un nombre" in clipboard.primaryClip!!.getItemAt(0).text)
        press("Oublier cette réponse")
        waitFor("1. Ce que tu confies")
        assertNull(report())
    }

    @Test
    fun `essayer avec une autre IA redemande l'accord, et n'envoie rien`() {
        val claude = connect(Provider.CLAUDE)
        connect(Provider.MISTRAL)
        authorize(claude)
        open(Destination.Report(RecapScope.Year(2026)))
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude est en panne ou débordé")
            waitFor("En changer n’envoie rien")
            press("Essayer avec Mistral")
            waitFor("Mistral n’est pas encore autorisée")
            app.reports.consent()
            waitFor("À Mistral (api.mistral.ai), modèle « mistral-large-latest »")
            waitFor("Mistral peut entraîner ses modèles")
            assertFalse("l'erreur de Claude n'est pas celle de Mistral", isShown("Claude est en panne"))
            assertEquals("rien n'est parti tout seul", 1, service.requests.size)
            press("Envoyer")
            waitFor("Mistral est en panne ou débordé")
            assertEquals("POST /v1/chat/completions HTTP/1.1", service.requests.last().line)
            press("Essayer avec mon app d’IA")
            waitFor("4. Rapporter la réponse")
            assertEquals(2, service.requests.size)
        }
    }

    @Test
    fun `changer d'IA pendant l'envoi l'annule, et rien ne part a la nouvelle`() {
        val claude = connect(Provider.CLAUDE)
        val mistral = connect(Provider.MISTRAL)
        authorize(claude)
        open(Destination.Report(RecapScope.Year(2026)))
        val answers = CountDownLatch(1)
        FakeService(500, beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Envoyé à Claude")
            authorize(mistral)
            waitUntilIdle { app.connections.chosen.value == mistral.id }
            waitFor("À Mistral (api.mistral.ai)")
            answers.countDown()
            assertFalse(isShown("Claude est en panne"))
            assertEquals(1, service.requests.size)
        }
    }

    @Test
    fun `l'echec d'une annee ne se montre pas sur une autre`() {
        authorize(connect(Provider.CLAUDE))
        open(Destination.Report(RecapScope.Year(2026)))
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude est en panne ou débordé")
        }
        scenario!!.close()
        open(Destination.Report(RecapScope.Year(2025)))
        waitFor("Pas encore de quoi raconter cette année")
        assertFalse(isShown("Claude est en panne"))
    }

    @Test
    fun `une reponse arrivee derriere un texte colle n'est ni effacee, ni melangee avec lui`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(RecapScope.Year(2026)))
        clipboard.setPrimaryClip(ClipData.newPlainText("", "Texte collé"))
        press("Coller la réponse")
        waitFor("est un simple texte")
        app.reports.accept("2026", "Réponse payée", ReportAuthor.API)
        press("Garder ce récap")
        waitUntilIdle { report() != null }
        assertEquals("signé par la bonne IA", "Texte collé" to ReportAuthor.APP, report()?.let { it.text to it.author })
        waitFor("Réponse payée")
        compose.onNode(hasSetTextAction()).performTextReplacement("Réponse payée, corrigée")
        press("Garder ce récap")
        waitUntilIdle { report()?.text == "Réponse payée, corrigée" }
        assertEquals(ReportAuthor.API, report()?.author)
        assertEquals("vue, elle n'attend plus", emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `apres une fermeture pendant l'envoi, le dire avant de pouvoir renvoyer`() {
        app.getSharedPreferences("sending", Context.MODE_PRIVATE).edit(commit = true) { putString("2026", "Claude") }
        authorize(connect(Provider.CLAUDE))
        open(Destination.Report(RecapScope.Year(2026)))
        waitFor("Pixel Year s’est fermée pendant l’envoi à Claude")
        assertFalse(isShown("3. Envoyer"))
        press("J’ai compris")
        waitFor("3. Envoyer")
        assertFalse(isShown("s’est fermée"))
    }
}
