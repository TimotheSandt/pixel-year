package fr.timothesandt.pixelyear.ui.quick

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    /** Depuis l'en-tête, sans élan. */
    private fun dragHeader(dp: Int) = drag(compose.onNodeWithText("Mercredi 16 septembre"), dp)

    private fun drag(node: SemanticsNodeInteraction, dp: Int) = node.performTouchInput {
        down(center)
        repeat(10) {
            advanceEventTime(50)
            moveBy(Offset(0f, dp.dp.toPx() / 10))
        }
        // Le doigt s'arrête avant de se lever : pas de vitesse.
        advanceEventTime(500)
        move()
        up()
    }

    private fun opened(): Destination? = shadowOf(app).nextStartedActivity?.let(Destination::of)

    @Test
    fun `glisser vers le haut ouvre l'app sur le meme jour, avec la saisie`() {
        launch()
        slide("Note globale du jour", 74)
        slide("Sommeil", 40)
        compose.waitForIdle()
        dragHeader(-200)
        waitClosed()
        assertEquals(Destination.Rate(today), opened())
        val handed = app.handedDraft!!
        assertEquals(today, handed.date)
        assertEquals(74, handed.draft.global?.score)
        assertEquals(listOf(40), handed.draft.categories.values.map { it.score })
        assertNull("rien n'est enregistré", record())
    }

    @Test
    fun `un glissement trop court remet la fenetre en place`() {
        launch()
        val before = compose.onNodeWithText("Mercredi 16 septembre").getBoundsInRoot().top
        dragHeader(-60)
        compose.waitForIdle()
        assertFalse(activity.isFinishing)
        assertNull(opened())
        assertEquals(before, compose.onNodeWithText("Mercredi 16 septembre").getBoundsInRoot().top)
    }

    @Test
    fun `glisser vers le bas ferme, sauf si une saisie serait perdue`() {
        launch()
        slide("Note globale du jour", 74)
        compose.waitForIdle()
        dragHeader(200)
        waitFor("Enregistre d’abord")
        assertFalse(activity.isFinishing)
        scenario.close()

        launch()
        dragHeader(200)
        waitClosed()
        assertNull(opened())
    }

    @Test
    fun `le bouton retour garde aussi la saisie`() {
        launch()
        slide("Note globale du jour", 74)
        compose.waitForIdle()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Enregistre d’abord")
        assertFalse(activity.isFinishing)
        scenario.close()

        launch()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitClosed()
    }

    @Test
    @Config(qualifiers = "w411dp-h500dp")
    fun `le contenu defile d'abord, et n'ouvre l'app que depuis le bout`() {
        launch()
        val content = compose.onNode(hasScrollAction() and hasScrollToIndexAction().not() and hasSetTextAction().not())
        drag(content, -300)
        compose.waitForIdle()
        assertFalse("un défilement n'ouvre pas l'app", activity.isFinishing)
        repeat(5) { if (!activity.isFinishing) drag(content, -150) }
        waitClosed()
        assertEquals(Destination.Rate(today), opened())
    }

    @Test
    fun `la poignee ouvre l'app pour un lecteur d'ecran`() {
        launch()
        compose.onNodeWithContentDescription("Ouvrir l’app").performSemanticsAction(SemanticsActions.OnClick)
        waitClosed()
        assertEquals(Destination.Rate(today), opened())
        assertNull("rien n'a été saisi", app.handedDraft)
    }

    @Test
    fun `ouvrir la fenetre ne valide rien - annuler rend toujours la note normale`() {
        runBlocking { app.database.journalDao().saveDay(today, 74, null) }
        runBlocking { app.widgets.quickRate(today, 30).join() }
        launch()
        waitFor("3,0")
        compose.onNodeWithContentDescription("Fermer").performClick()
        waitClosed()
        runBlocking { app.widgets.quickRate(today, 50).join() }
        runBlocking { app.widgets.undoQuickRate(today).join() }
        assertEquals(74, record()!!.day.globalScore)
    }

    private fun rateAndLaunch() {
        runBlocking {
            app.database.journalDao().saveDay(today, 74, null)
            app.widgets.quickRate(today, 30).join()
        }
        launch()
        waitFor("Note du widget, à valider")
        waitFor("Avant : 7,4")
    }

    private fun press(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()

    private fun pending() = app.quickNotes.notes.value.isNotEmpty()

    @Test
    fun `dans la fenetre - une modification abandonnee ou l'etoile ne valident pas, glisser non plus`() {
        rateAndLaunch()
        compose.onNodeWithContentDescription("Journée mémorable").performClick()
        compose.waitUntil(10_000) { record()?.day?.manuallyMemorable == true }
        slide("Sommeil", 40)
        compose.onNodeWithContentDescription("Fermer").performClick()
        waitClosed()
        assertTrue(pending())
        scenario.close()
        launch()
        dragHeader(-200)
        waitClosed()
        assertTrue(pending())
        assertEquals(30, record()!!.day.globalScore)
    }

    @Test
    fun `dans la fenetre - enregistrer une modification valide la note du widget`() {
        rateAndLaunch()
        slide("Sommeil", 40)
        compose.onNode(hasText("Enregistrer les changements") and hasClickAction()).performClick()
        waitClosed()
        assertFalse(pending())
        assertEquals(30, record()!!.day.globalScore)
    }

    @Test
    fun `dans la fenetre - valider telle quelle`() {
        rateAndLaunch()
        press("Valider")
        compose.waitUntil(10_000) { !pending() }
        assertEquals(30, record()!!.day.globalScore)
    }

    @Test
    fun `dans la fenetre - annuler garde le reste de la saisie`() {
        rateAndLaunch()
        slide("Sommeil", 40)
        press("Annuler")
        compose.waitUntil(10_000) { record()?.day?.globalScore == 74 }
        waitFor("7,4")
        waitFor("4,0")
        waitFor("Changements non enregistrés")
        // La base change juste avant que la note du widget soit oubliée.
        compose.waitUntil(10_000) { !pending() }
    }
}
