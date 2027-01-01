package fr.timothesandt.pixelyear.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Passer d'un onglet à l'autre, quelle que soit la façon dont l'app a été ouverte. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class TabsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun intent(destination: Destination) = shadowOf(destination.pendingIntent(app)).savedIntent

    private fun launch(destination: Destination? = null) {
        scenario = if (destination == null) {
            ActivityScenario.launch(MainActivity::class.java)
        } else {
            ActivityScenario.launch(intent(destination))
        }
    }

    /** Un lien touché alors que l'app est déjà ouverte. */
    private fun follow(destination: Destination) = scenario.onActivity {
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent(destination))
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction() and isSelectable())

    private fun back() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /** Touche [name] et vérifie que c'est bien cet écran qui s'affiche. */
    private fun open(name: String) {
        tab(name).performClick()
        compose.waitForIdle()
        waitFor(SCREENS.getValue(name))
        tab(name).assertIsSelected()
    }

    private fun openEachTab() = listOf(TODAY, YEAR, TODAY, MEMORABLE, TODAY, MEMORABLE, YEAR, TODAY).forEach(::open)

    @Test
    fun `ouverte normalement`() {
        launch()
        waitFor(SCREENS.getValue(TODAY))
        openEachTab()
    }

    @Test
    fun `ouverte par le widget de l'annee`() {
        launch(Destination.Year)
        waitFor(SCREENS.getValue(YEAR))
        openEachTab()
    }

    @Test
    fun `ouverte sur les jours memorables`() {
        launch(Destination.Memorable)
        waitFor(SCREENS.getValue(MEMORABLE))
        openEachTab()
    }

    @Test
    fun `ouverte sur un jour a relire, puis retour`() {
        launch(Destination.Read(today.minusDays(1)))
        waitFor("Mardi 15 septembre")
        back()
        waitFor(SCREENS.getValue(MEMORABLE))
        openEachTab()
    }

    @Test
    fun `un lien recu app ouverte, depuis chaque onglet`() {
        launch()
        waitFor(SCREENS.getValue(TODAY))
        listOf(TODAY, YEAR, MEMORABLE).forEach { from ->
            open(from)
            follow(Destination.Year)
            waitFor(SCREENS.getValue(YEAR))
            open(TODAY)
            open(from)
            follow(Destination.Memorable)
            waitFor(SCREENS.getValue(MEMORABLE))
            open(TODAY)
        }
        openEachTab()
    }

    @Test
    fun `apres une fermeture de l'app par Android`() {
        launch(Destination.Year)
        waitFor(SCREENS.getValue(YEAR))
        scenario.recreate()
        waitFor(SCREENS.getValue(YEAR))
        openEachTab()
        scenario.recreate()
        openEachTab()
    }

    @Test
    fun `apres une periode enregistree`() {
        launch(Destination.Year)
        waitFor(SCREENS.getValue(YEAR))
        listOf("Noter plusieurs jours", "Commencer une semaine plus tôt").forEach { name ->
            val actions = compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
                .fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnUiThread { actions.single { it.label == name }.action() }
            compose.waitForIdle()
        }
        compose.onNode(hasText("Noter ces jours") and hasClickAction()).performClick()
        waitFor("Changer les jours sur les pixels")
        back()
        waitFor(SCREENS.getValue(YEAR))
        openEachTab()
    }

    @Test
    fun `ouverte sur une periode, dans son annee`() {
        val period = PeriodEntity(start = LocalDate.of(2025, 12, 1), end = LocalDate.of(2025, 12, 20), text = "Voyage")
        val id = runBlocking { app.database.periodDao().save(period) }
        launch(Destination.Period(id))
        waitFor("Voyage")
        waitFor("Samedi 20 décembre")
        openEachTab()
    }

    @Test
    fun `un onglet garde l'ecran laisse ouvert, un lien montre l'onglet lui-meme`() {
        launch()
        waitFor(SCREENS.getValue(TODAY))
        open(YEAR)
        compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(9f) }
        waitFor("Samedi 10 janvier")
        open(MEMORABLE)
        open(TODAY)
        open(YEAR)
        waitFor("Samedi 10 janvier")
        open(TODAY)
    }

    private companion object {
        const val TODAY = "Aujourd’hui"
        const val YEAR = "Année"
        const val MEMORABLE = "Mémorables"
        val SCREENS = mapOf(
            TODAY to "Glisse le curseur pour noter",
            YEAR to "Maintiens un jour et glisse",
            MEMORABLE to "Aucun jour mémorable",
        )
    }
}
