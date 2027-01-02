package fr.timothesandt.pixelyear.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Looper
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
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.report.FakeWriter
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.ui.Destination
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
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class ReportScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val clipboard = app.getSystemService(ClipboardManager::class.java)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        runBlocking { app.database.journalDao().saveDay(today, 90, "Mot intime") }
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun report() = runBlocking { app.database.reportDao().observe(2026).first() }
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
        waitFor("Une seule journée compte")
        assertFalse(isShown("Rapport"))
        assertFalse(isReceiving())
        assertNull(app.reports.receive("Un texte"))
        assertEquals(emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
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
    fun `ce qui part se voit en entier, et rien d'intime n'est coche`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(2026))
        waitFor("récit de mon année 2026")
        assertFalse("« Mot intime »", isShown("Mot intime"))
        press(hasText("Mes textes") and isToggleable())
        waitFor("Mot intime")
        press("Envoyer à mon app d’IA")
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, sent.action)
        val text = sent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue("exactement ce qui est montré", compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `coller la reponse, la relire, la garder, la corriger, l'effacer`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(2026))
        press("Copier le texte")
        press("Coller la réponse")
        waitFor("Il n’y a pas de réponse à coller")
        clipboard.setPrimaryClip(ClipData.newPlainText("", "  Tu as vécu une belle année. "))
        press("Coller la réponse")
        waitFor("Relis-le avant de le garder")
        assertNull("rien avant l'accord", report())
        press("Garder ce rapport")
        waitFor("Écrit par ton app d’IA, le 16 septembre 2026")
        assertEquals("Tu as vécu une belle année.", report()?.text)
        press("Corriger")
        waitUntilIdle { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextReplacement("Une année.")
        press("Garder ce rapport")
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
        app.reports.markAsked(2025, "demande")
        launch(shared("Réponse de l’IA"))
        waitFor("Rapport 2025")
        waitFor("Réponse de l’IA")
        press("Annuler")
        waitFor("Pas encore de quoi raconter cette année")
        assertNull(runBlocking { app.database.reportDao().observe(2025).first() })
    }

    @Test
    fun `une reponse arrivee alors que le rapport est deja ouvert n'est pas perdue`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(2026))
        press("Copier le texte")
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared("Réponse tardive")) }
        waitFor("Réponse tardive")
        press("Garder ce rapport")
        waitUntilIdle { report()?.text == "Réponse tardive" }
        assertEquals(emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `une reponse attend sa propre annee, meme apres une fermeture, et n'est pas la demande`() {
        app.reports.setWriter(ReportWriter.APP)
        app.reports.offer(Reports.Answer(2025, "Pour 2025", ReportAuthor.PHONE))
        open(Destination.Report(2026))
        press("Copier le texte")
        val asked = clipboard.primaryClip!!.getItemAt(0).text
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared(asked.toString())) }
        waitFor("1. Ce que tu confies")
        assertFalse("sa propre demande n'est pas une réponse", isShown("Relis-le avant de le garder"))
        val styled = SpannableString("Pour 2026").apply { setSpan(StyleSpan(Typeface.BOLD), 0, 4, 0) }
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shared(null).putExtra(Intent.EXTRA_TEXT, styled as CharSequence)) }
        waitFor("Pour 2026")
        press("Garder ce rapport")
        waitUntilIdle { report()?.text == "Pour 2026" }
        assertEquals("celle de 2025 attend toujours", setOf(2025), app.reports.incoming.value.keys)
        assertEquals("même relue depuis le téléphone", mapOf(2025 to Reports.Answer(2025, "Pour 2025", ReportAuthor.PHONE)), Reports(app).incoming.value)
    }

    @Test
    fun `les cases restent comme elles sont apres une reponse annulee, et rien de vide ne part`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(2026))
        press(hasText("Mes chiffres, et le nom de mes catégories") and isToggleable())
        waitFor("Il n’y a rien à envoyer dans ce que tu as coché")
        press(hasText("Mes tags") and isToggleable())
        waitFor("Il n’y a rien à envoyer dans ce que tu as coché")
        press(hasText("Mes textes") and isToggleable())
        waitFor("« Mot intime »")
        clipboard.setPrimaryClip(ClipData.newPlainText("", "Réponse"))
        press("Coller la réponse")
        waitFor("Relis-le avant de le garder")
        press("Annuler")
        waitFor("« Mot intime »")
        assertFalse("la partie refusée ne revient pas", isShown("MES CHIFFRES"))
    }

    @Test
    fun `un texte non attendu ou demesure est sans effet`() {
        launch(shared("Spam"))
        waitFor("Mercredi 16 septembre")
        assertEquals(emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
        app.reports.setWriter(ReportWriter.APP)
        assertNull(app.reports.receive("  "))
        app.reports.receive("a".repeat(90_000))
        assertEquals(YearReportEntity.LONGEST, app.reports.incoming.value.values.single().text.length)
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
        waitFor("elle peut se tromper")
        scenario!!.close()

        open(Destination.Report(2026))
        waitUntilIdle {
            // L'écran vient de charger : un premier toucher peut se perdre.
            if (isShown("Préparer l’IA")) press("Préparer l’IA")
            isShown("J’ai déjà le fichier")
        }
        runBlocking { phone.model.import(file.toUri()).join() }
        waitFor("L’IA est prête.")
        press(hasContentDescription("Retour"))
        waitFor("Elle peut se tromper.")
        press("Écrire le rapport")
        waitFor("pas encore assez de journées")
        runBlocking { app.database.journalDao().saveDay(today.minusDays(1), 20, null) }
        waitUntilIdle {
            if (isShown("Écrire le rapport")) press("Écrire le rapport")
            isShown("Relis-le avant de le garder")
        }
        assertNull("rien avant l'accord", report())
        press("Garder ce rapport")
        waitFor("Écrit par l’IA du téléphone, le 16 septembre 2026")
        assertEquals(ReportAuthor.PHONE, report()?.author)
        assertTrue(report()!!.text, "« Mot intime »" in report()!!.text)
    }

    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun connect(provider: Provider): Connection {
        app.connections.vault.secret = { secret }
        return checkNotNull(app.connections.add(provider, "", "", "sk-ceci-est-une-fausse-cle-WXYZ"))
    }

    @Test
    fun `IA en ligne - lire a qui et combien, envoyer, comprendre une erreur, garder`() {
        app.reports.setWriter(ReportWriter.ONLINE)
        open(Destination.Report(2026))
        waitFor("n’est pas encore prête")
        app.reports.setWriter(connect(Provider.CLAUDE))
        val online = app.onlineWriter
        waitFor("À Claude (api.anthropic.com), modèle « claude-opus-5-6 »")
        waitFor("Coût estimé : 0,03 $")
        waitFor("sous 30 jours")
        FakeService(401).use { service ->
            online.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude refuse ta clé")
            waitFor("(code 401)")
            waitFor("Le récap de l’app est toujours là")
        }
        FakeService(body = """{"content":[{"type":"text","text":"Ton année en ligne."}],"stop_reason":"end_turn","usage":{"input_tokens":1000,"output_tokens":2000}}""").use { service ->
            online.gateway.open = service::open
            press("Envoyer")
            waitFor("Relis-le avant de le garder")
            waitFor("Coût réel : 0,04 $ (1000 jetons lus, 2000 écrits)")
            val sent = JSONObject(service.requests.single().body).getJSONArray("messages").getJSONObject(0).getString("content")
            assertFalse("rien d'intime sans le cocher", "Mot intime" in sent)
        }
        press("Garder ce rapport")
        waitFor("Écrit par une IA en ligne, le 16 septembre 2026")
        assertEquals("Ton année en ligne.", report()?.text)
    }

    @Test
    fun `essayer avec une autre IA redemande l'accord, et n'envoie rien`() {
        val claude = connect(Provider.CLAUDE)
        connect(Provider.MISTRAL)
        app.reports.setWriter(claude)
        open(Destination.Report(2026))
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude est en panne ou débordé")
            waitFor("En changer n’envoie rien")
            press("Essayer avec Mistral")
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
    fun `changer d'IA pendant l'envoi ne change ni le nom du service, ni celui de son echec`() {
        val claude = connect(Provider.CLAUDE)
        val mistral = connect(Provider.MISTRAL)
        app.reports.setWriter(claude)
        open(Destination.Report(2026))
        val answers = CountDownLatch(1)
        FakeService(500, beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Envoyé à Claude")
            app.reports.setWriter(mistral)
            waitUntilIdle { app.connections.chosen.value == mistral.id }
            assertTrue(isShown("Envoyé à Claude"))
            answers.countDown()
            waitFor("Claude est en panne ou débordé")
            waitFor("À Mistral (api.mistral.ai)")
        }
    }

    @Test
    fun `l'echec d'une annee ne se montre pas sur une autre`() {
        app.reports.setWriter(connect(Provider.CLAUDE))
        open(Destination.Report(2026))
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            press("Envoyer")
            waitFor("Claude est en panne ou débordé")
        }
        scenario!!.close()
        open(Destination.Report(2025))
        waitFor("Pas encore de quoi raconter cette année")
        assertFalse(isShown("Claude est en panne"))
    }

    @Test
    fun `une reponse arrivee derriere un texte colle n'est ni effacee, ni melangee avec lui`() {
        app.reports.setWriter(ReportWriter.APP)
        open(Destination.Report(2026))
        clipboard.setPrimaryClip(ClipData.newPlainText("", "Texte collé"))
        press("Coller la réponse")
        waitFor("Relis-le avant de le garder")
        app.reports.accept(2026, "Réponse payée", ReportAuthor.API)
        press("Garder ce rapport")
        waitUntilIdle { report() != null }
        assertEquals("signé par la bonne IA", "Texte collé" to ReportAuthor.APP, report()?.let { it.text to it.author })
        waitFor("Réponse payée")
        compose.onNode(hasSetTextAction()).performTextReplacement("Réponse payée, corrigée")
        press("Garder ce rapport")
        waitUntilIdle { report()?.text == "Réponse payée, corrigée" }
        assertEquals(ReportAuthor.API, report()?.author)
        assertEquals("vue, elle n'attend plus", emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `apres une fermeture pendant l'envoi, le dire avant de pouvoir renvoyer`() {
        app.getSharedPreferences("sending", Context.MODE_PRIVATE).edit(commit = true) { putString("2026", "Claude") }
        app.reports.setWriter(connect(Provider.CLAUDE))
        open(Destination.Report(2026))
        waitFor("Pixel Year s’est fermée pendant l’envoi à Claude")
        assertFalse(isShown("3. Envoyer"))
        press("J’ai compris")
        waitFor("3. Envoyer")
        assertFalse(isShown("s’est fermée"))
    }
}
