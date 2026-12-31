package fr.timothesandt.pixelyear.ui.quick

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.DayEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class QuickEntryTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<QuickEntryActivity>
    private lateinit var activity: QuickEntryActivity

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
    }

    @After
    fun tearDown() {
        scenario.close()
        app.database.close()
    }

    private fun launch() {
        val intent: Intent = shadowOf(QuickEntryActivity.pendingIntent(app, today)).savedIntent
        scenario = ActivityScenario.launch(intent)
        scenario.onActivity { activity = it }
        waitFor("Mercredi 16 septembre")
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun slide(label: String, score: Int) = compose.onNodeWithContentDescription(label).performScrollTo()
        .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(score.toFloat()) }

    private fun record() = runBlocking { app.database.journalDao().observeRecord(today).first() }

    private fun waitClosed() = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        activity.isFinishing
    }

    @Test
    fun `noter, commenter et marquer sans ouvrir l'app, puis la fenetre se ferme`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithContentDescription("Journée mémorable").performClick()
        compose.waitUntil(10_000) { record()?.day?.manuallyMemorable == true }
        slide("Note globale du jour", 74)
        slide("Sommeil", 40)
        compose.onNodeWithContentDescription("Pourquoi cette note ?").performScrollTo().performTextInput("Présentation")
        compose.onNode(hasText("Enregistrer la journée") and hasClickAction()).assertIsDisplayed().performClick()
        waitClosed()
        assertEquals(DayEntity(today, 74, "Présentation", manuallyMemorable = true), record()!!.day)
        assertEquals(listOf(40), record()!!.scores.map { it.score })
    }

    @Test
    fun `ce qui est deja note est repris, et toucher a cote ne perd pas une saisie`() {
        runBlocking { app.database.journalDao().saveDay(today, 60, "Déjà écrit") }
        launch()
        waitFor("Déjà écrit")
        waitFor("Journée enregistrée")
        slide("Note globale du jour", 80)
        waitFor("Changements non enregistrés")
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.03f)) }
        compose.waitForIdle()
        assertFalse("la saisie est gardée", activity.isFinishing)
        compose.onNodeWithContentDescription("Fermer").performClick()
        waitClosed()
        assertEquals(60, record()!!.day.globalScore)
    }

    @Test
    fun `sans saisie, toucher a cote ferme`() {
        launch()
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.03f)) }
        waitClosed()
    }
}
