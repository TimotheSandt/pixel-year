package fr.timothesandt.pixelyear.ui.ai

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.download.Downloads
import fr.timothesandt.pixelyear.download.FakeFetcher
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Price
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.report.PhoneWriter
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.Destination
import java.time.LocalDate
import javax.crypto.KeyGenerator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AisScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val key = "sk-ant-ceci-est-une-fausse-cle-WXYZ"
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { LocalDate.of(2026, 9, 16).atTime(20, 0) }
        val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        app.connections.vault.secret = { secret }
        app.onlineWriter.gateway.open = { error("connexion non prévue") }
        app.phoneWriter.isSupported = true
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.closeAfterWork()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun isShown(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun isShown(text: String) = isShown(hasText(text, substring = true))
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { isShown(matcher and hasClickAction()) }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun press(text: String) = press(hasText(text))

    /** Une longue liste ne crée que ses lignes visibles. */
    private fun scrollTo(text: String) = waitUntilIdle {
        try {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
            true
        } catch (_: AssertionError) {
            false
        }
    }
    private fun fill(label: String, text: String) {
        waitUntilIdle { isShown(hasText(label) and hasSetTextAction()) }
        compose.onNode(hasText(label) and hasSetTextAction()).performTextReplacement(text)
    }

    private fun open() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        press(hasText("Qui écrit le récap ?", substring = true))
        waitFor("Tes connexions")
    }

    @Test
    fun `relier Claude - obtenir une cle, l'ajouter, tester, lui confier le rapport`() {
        open()
        assertEquals("coupée au départ", ReportWriter.NOBODY, app.reports.writer.value)
        press(hasText("Autoriser l’IA pour le récap", substring = true))
        waitFor("Choisis d’abord une IA")
        assertEquals(ReportWriter.NOBODY, app.reports.writer.value)
        press("Ajouter une connexion")
        Provider.entries.mapNotNull { it.title }.forEach { waitFor(it) }
        press(hasText("D’Anthropic", substring = true))
        press("Obtenir une clé sur platform.claude.com")
        val page = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to "https://platform.claude.com/keys/api-keys", page.action to page.dataString)
        assertTrue("pas sans clé", isShown(hasText("Ajouter") and isNotEnabled()))
        fill("Clé d’API", "avec espace")
        waitFor("Une clé n’a ni espace ni accent")
        fill("Clé d’API", key)
        press(hasText("Ajouter") and isEnabled())
        waitFor("Clé qui finit par WXYZ")
        waitFor("Prête")
        assertFalse("jamais en entier", isShown(key))
        waitFor("4 $ lus, 20 $ écrits")
        waitFor("Elle coûte au plus 0,03 $")
        FakeService(body = """{"content":[{"type":"text","text":"Prêt."}],"stop_reason":"end_turn","usage":{"input_tokens":12,"output_tokens":5}}""").use {
            app.onlineWriter.gateway.open = it::open
            press("Tester")
            waitFor("Ça marche : Claude a répondu. Coût réel : moins de 0,01 $")
        }
        assertEquals("tester ne choisit rien", ReportWriter.NOBODY, app.reports.writer.value)
        press("Lui confier le récap")
        waitFor("Claude fera tes récaps sans te montrer le texte")
        waitFor("À Claude (api.anthropic.com), modèle « claude-opus-5-6 »")
        assertEquals("choisir ne suffit pas", ReportWriter.NOBODY, app.reports.writer.value)
        press("Autoriser l’envoi automatique")
        waitFor("C’est elle qui écrit le récap")
        press(hasContentDescription("Retour"))
        waitFor("Tes connexions")
        assertTrue(isShown(hasText("Claude") and isSelected()))
        assertEquals(ReportWriter.ONLINE, app.reports.writer.value)
    }

    @Test
    fun `Ollama - le http est refuse clairement, et le modele se choisit dans sa liste`() {
        open()
        press("Ajouter une connexion")
        press(hasText("Ollama", substring = true))
        waitFor("Une adresse en http est refusée, même chez toi")
        fill("Adresse du service", "http://192.168.1.2:11434")
        waitFor("Il faut une adresse qui commence par https://")
        assertTrue(isShown(hasText("Ajouter") and isNotEnabled()))
        fill("Adresse du service", "https://pc.maison:11434")
        press(hasText("Ajouter") and isEnabled())
        waitFor("il manque le modèle")
        FakeService(body = """{"data":[{"id":"gemma4"},{"id":"qwen"}]}""").use {
            app.onlineWriter.gateway.open = it::open
            press(hasText("Aucun modèle choisi"))
            scrollTo("gemma4")
            press(hasText("gemma4", substring = true))
            waitFor("Prête")
            assertEquals("GET /v1/models HTTP/1.1", it.requests.single().line)
        }
        assertEquals("gemma4", app.connections.list.value.single().model)
        waitFor("Prix inconnu")
        assertFalse("rien n'a été relevé", isShown("Prix relevé"))
        press(hasText("Prix inconnu"))
        fill("Ce que l’IA lit", "0,5")
        fill("Ce que l’IA écrit", "x")
        waitFor("Il faut un nombre")
        fill("Ce que l’IA écrit", "2")
        press(hasText("Enregistrer") and hasAnyAncestor(isDialog()))
        waitFor("0,5 $ lus, 2 $ écrits")
        waitFor("Prix écrit par toi")
        assertEquals(Price(0.5, 2.0), app.connections.list.value.single().price)
    }

    @Test
    fun `modele - une liste en panne laisse les conseils et la saisie, et se relit`() {
        val added = checkNotNull(app.connections.add(Provider.MISTRAL, "", "", key))
        app.reports.setWriter(added)
        open()
        FakeService(503).use {
            app.onlineWriter.gateway.open = it::open
            waitFor("Elle coûte au plus 0,01 $")
            press("Changer de modèle")
            scrollTo("Mistral est en panne ou débordé. Réessaie plus tard. (code 503)")
            scrollTo("mistral-small-latest")
            scenario!!.recreate()
            scrollTo("Mistral est en panne")
            assertEquals("tourner le téléphone ne redemande rien", 1, it.requests.size)
        }
        FakeService(body = """{"data":[{"id":"mistral-nouveau","name":"Mistral Nouveau"}]}""").use {
            app.onlineWriter.gateway.open = it::open
            scrollTo("Relire la liste")
            press("Relire la liste")
            scrollTo("Liste de Mistral lue le 16 septembre à 20:00")
            scrollTo("Mistral Nouveau")
        }
        scrollTo("Chercher, ou écrire un modèle")
        fill("Chercher, ou écrire un modèle", "mon-modele")
        waitUntilIdle { !isShown("Mistral Nouveau") }
        press(hasText("Utiliser « mon-modele »", substring = true))
        waitFor("mon-modele")
        assertEquals("mon-modele", app.connections.list.value.single().model)
    }

    @Test
    fun `IA du telephone - a telecharger, puis en cours`() {
        val fetcher = FakeFetcher()
        app.downloads.fetcher = fetcher
        app.downloads.free = { Long.MAX_VALUE / 2 }
        open()
        waitFor("À télécharger (2,5 Go)")
        app.downloads.start(PhoneWriter.MODEL.downloadable, mobileData = false)
        waitUntilIdle { app.downloads.states.value[PhoneWriter.MODEL.id] is Downloads.State.Running }
        waitFor("Téléchargement en cours")
        press("Voir où ça en est")
        waitFor("Elle reçoit les phrases de l’app")
        app.downloads.cancel(PhoneWriter.MODEL.id)
        waitUntilIdle { app.downloads.states.value.isEmpty() }
    }

    @Test
    fun `corriger et effacer une connexion`() {
        val added = checkNotNull(app.connections.add(Provider.CLAUDE, "", "", key))
        app.reports.setWriter(added)
        open()
        press(hasText("Clé qui finit par WXYZ", substring = true))
        fill("Nom de la connexion", "Ma clé")
        press(hasText("Enregistrer") and isEnabled())
        waitFor("Enregistré. Rien n’a été envoyé.")
        assertEquals("Ma clé" to "WXYZ", app.connections.list.value.single().let { it.name to it.keyEnding })
        press("Effacer la clé")
        waitFor("il manque la clé")
        press("Effacer cette connexion")
        press(hasText("Effacer") and hasAnyAncestor(isDialog()))
        waitUntilIdle { app.connections.list.value.isEmpty() }
        waitFor("Tes connexions")
        assertEquals(ReportWriter.NOBODY, app.reports.writer.value)
    }
}
