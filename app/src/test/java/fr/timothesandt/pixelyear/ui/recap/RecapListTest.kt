package fr.timothesandt.pixelyear.ui.recap

import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.ui.Destination
import java.time.LocalDate
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Les trois sortes de récap, ouvertes depuis l'année, la liste et l'annonce. */
@RunWith(AndroidJUnit4::class)
class RecapListTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { LocalDate.of(2026, 8, 20).atTime(20, 0) }
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rate("2026-08-01", 12)
        rate("2026-07-10", 3)
    }

    @After
    fun tearDown() {
        scenario?.close()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        app.closeAfterWork()
    }

    private fun rate(from: String, days: Int, text: (Int) -> String? = { null }) = runBlocking {
        repeat(days) { i -> app.database.journalDao().saveDay(LocalDate.parse(from).plusDays(i.toLong()), 35 + i * 13 % 60, text(i)) }
    }
    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun has(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { has(hasText(text, substring = true)) }
    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { has(matcher and hasClickAction()) }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun press(text: String) = press(hasText(text))
    private fun open(destination: Destination) {
        scenario?.close()
        scenario = ActivityScenario.launch(shadowOf(destination.pendingIntent(app)).savedIntent)
    }

    @Test
    fun `les mois assez notes se touchent dans l'annee, et leur recap n'a pas de page`() {
        open(Destination.Year)
        waitFor("Récap d’un mois")
        assertFalse("trois jours en juillet", has(hasContentDescription("Récap : Juillet 2026")))
        press(hasContentDescription("Récap : Août 2026"))
        waitFor("Août 2026")
        waitUntilIdle { has(hasContentDescription("Fermer les stories")) }
        assertFalse(has(hasContentDescription("Voir la page complète")))
    }

    @Test
    fun `tous mes recaps - une seule annee, depuis le debut le dit`() {
        open(Destination.Year)
        press("Tous mes récaps")
        waitFor("2026, en cours")
        press("Depuis le début")
        waitFor("une seule année assez notée")
        press(hasContentDescription("Retour"))
        press(hasText("2026, en cours"))
        waitUntilIdle { has(hasContentDescription("Voir la page complète")) }
    }

    @Test
    fun `un mois fini s'annonce au-dessus des onglets, s'ouvre, et ne revient pas`() {
        open(Destination.Today)
        waitFor("Jeudi 20 août")
        app.now = { LocalDate.of(2026, 9, 1).atTime(9, 0) }
        open(Destination.Today)
        waitFor("Ton récap d’août 2026 est prêt")
        press("Voir")
        waitUntilIdle { has(hasContentDescription("Fermer les stories")) }
        press(hasContentDescription("Fermer les stories"))
        waitFor("Mardi 1er septembre")
        assertFalse(has(hasText("est prêt", substring = true)))
    }

    @Test
    fun `depuis le debut, tres long - le cout et le choix des textes avant d'envoyer`() {
        rate("2025-01-01", 300) { "Une longue journée à raconter, numéro $it. ".repeat(12) }
        app.connections.vault.secret = { KEY }
        app.reports.setWriter(checkNotNull(app.connections.add(Provider.CLAUDE, "", "", "sk-fausse")))
        app.reports.consent()
        FakeService(500).use { service ->
            app.onlineWriter.gateway.open = service::open
            open(Destination.Year)
            press("Tous mes récaps")
            press("Depuis le début")
            waitFor("Toutes tes années ensemble font un long texte")
            waitFor("Coût estimé")
            assertEquals(0, service.requests.size)
            press(hasText("Aucun texte"))
            press("Lancer le récap")
            waitFor("Claude est en panne ou débordé")
            assertEquals(1, service.requests.size)
            assertFalse("aucun texte n'est parti", "Une longue journée" in service.requests.single().body)
            press("Réessayer")
            waitFor("Toutes tes années ensemble font un long texte")
            assertEquals("le coût repasse avant", 1, service.requests.size)
            press("Lancer le récap")
            waitUntilIdle { service.requests.size == 2 }
            assertFalse("et le choix est gardé", "Une longue journée" in service.requests.last().body)
        }
    }

    private companion object {
        val KEY = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}
