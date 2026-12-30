package fr.timothesandt.pixelyear.ui

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.reminder.Reminders
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class PixelYearAppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val journal get() = app.database.journalDao()
    private val today = LocalDate.of(2026, 9, 16)
    private val yesterday = today.minusDays(1)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        runBlocking { journal.closeDay(yesterday, 60, null) }
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.database.close()
    }

    private fun launch(dayToOpen: LocalDate? = null) {
        val intent = Intent(app, MainActivity::class.java)
        dayToOpen?.let { intent.putExtra(Reminders.EXTRA_DAY, it.toString()) }
        scenario = ActivityScenario.launch(intent)
    }

    /** Room répond hors du fil de l'interface : on attend le texte. */
    private fun waitFor(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun slide(label: String, score: Int) {
        compose.onNodeWithContentDescription(label).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(score.toFloat()) }
    }

    private fun press(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
    }

    private fun stored(date: LocalDate): DayEntity? = runBlocking { journal.observeDay(date).first() }

    private fun waitForStored(date: LocalDate, expected: (DayEntity) -> Boolean) {
        compose.waitUntil(10_000) { stored(date)?.let(expected) == true }
    }

    @Test
    fun `les onglets sans ecran disent ce qui viendra`() {
        launch()
        waitFor("Pas encore notée")
        listOf("Année" to "un pixel par jour", "Mémorables" to "journées extrêmes").forEach { (tab, text) ->
            compose.onNode(hasText(tab) and hasClickAction()).performClick().assertIsSelected()
            waitFor(text)
        }
        compose.onNode(hasText("Aujourd’hui") and hasClickAction()).performClick()
        waitFor("Mercredi 16 septembre")
    }

    @Test
    fun `noter, donner une raison, enregistrer, puis corriger`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithText("Glisse le curseur pour noter").assertIsNotEnabled()

        slide("Note globale du jour", 74)
        waitFor("Pas encore enregistrée")
        assertNull("rien n'est écrit avant d'enregistrer", stored(today))
        compose.onNodeWithContentDescription("Santé")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "7,4 sur 10, suit la note du jour"))

        slide("Travail", 88)
        compose.onNodeWithContentDescription("Travail")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "8,8 sur 10, Très bonne"))
        compose.onNodeWithContentDescription("Pourquoi cette note ?").performScrollTo().performTextInput("Présentation")
        press("Enregistrer la journée")
        waitFor("Journée enregistrée")
        assertEquals(DayEntity(today, 74, "Présentation"), stored(today))
        assertEquals(listOf(88), runBlocking { journal.observeCriterionScores(today).first() }.map { it.score })

        compose.onNodeWithContentDescription("Travail : suivre à nouveau la note du jour").performScrollTo().performClick()
        slide("Note globale du jour", 30)
        waitFor("Changements non enregistrés")
        press("Enregistrer les changements")
        waitFor("Journée enregistrée")
        assertEquals(DayEntity(today, 30, "Présentation"), stored(today))
        assertEquals(0, runBlocking { journal.observeCriterionScores(today).first() }.size)
    }

    @Test
    fun `toucher le curseur choisit la note visee, meme au premier geste`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithContentDescription("Note globale du jour").performTouchInput { click(percentOffset(0.9f, 0.5f)) }
        waitFor("Exceptionnelle")
    }

    @Test
    fun `toucher le curseur la ou il attend choisit 5`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithContentDescription("Note globale du jour").performTouchInput { click(center) }
        waitFor("Pas encore enregistrée")
    }

    @Test
    fun `marquer une journee ne la clot pas`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithContentDescription("Journée mémorable").performClick()
        waitForStored(today) { it.manuallyMemorable }
        assertNull(stored(today)!!.globalScore)
        waitFor("Pas encore notée")
    }

    @Test
    fun `ajouter, modifier et supprimer un moment, puis clore avec la proposition`() {
        launch()
        waitFor("Pas encore notée")
        press("Moment")
        waitFor("Aucun moment noté")
        slide("Note du moment", 40)
        press("Relations")
        compose.onNodeWithContentDescription("Pourquoi ?").performScrollTo().performTextInput("Désaccord")
        press("Ajouter ce moment")
        waitFor("Désaccord")
        slide("Note du moment", 80)
        press("Ajouter ce moment")
        compose.waitUntil(10_000) { moments().size == 2 }
        assertEquals(listOf(LocalTime.of(20, 0), LocalTime.of(20, 0)), moments().map { it.time })
        assertNull("un moment ne clôt pas", stored(today)!!.globalScore)

        compose.onNode(hasText("Désaccord") and hasClickAction()).performScrollTo().performClick()
        waitFor("Modifier le moment")
        slide("Note du moment", 60)
        press("Enregistrer le moment")
        compose.waitUntil(10_000) { moments().map { it.score } == listOf(60, 80) }

        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("2 moments notés")
        compose.onNodeWithContentDescription("Pourquoi cette note ?").performScrollTo().performTextInput("Écrit avant")
        press("Clore la journée")
        waitFor("Écrit avant")
        waitFor("Proposition : moyenne de tes 2 moments")
        waitFor("7,0")
        assertNull("une proposition n'est pas une note", stored(today)!!.globalScore)
        press("Valider la note globale")
        waitForStored(today) { it.globalScore == 70 && it.reason == "Écrit avant" }
        waitFor("Journée enregistrée")

        press("Moment")
        waitFor("Désaccord")
        compose.onNode(hasText("Désaccord") and hasClickAction()).performScrollTo().performClick()
        waitFor("Modifier le moment")
        press("Supprimer")
        waitFor("Supprimer ce moment ?")
        compose.onAllNodes(hasText("Supprimer") and hasClickAction())[1].performClick()
        compose.waitUntil(10_000) { moments().map { it.score } == listOf(80) }
        assertEquals("supprimer un moment ne change pas la note", 70, stored(today)!!.globalScore)
    }

    private fun moments(): List<MomentEntity> = runBlocking { journal.observeMoments(today).first() }

    @Test
    fun `hier sans note est signale et se clot`() {
        app.now = { today.plusDays(1).atTime(8, 0) }
        launch()
        waitFor("Hier n’a pas encore de note globale.")
        press("Noter hier")
        waitFor("Mercredi 16 septembre")
        slide("Note globale du jour", 45)
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 45 }
        waitFor("Jeudi 17 septembre")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Hier n’a pas", substring = true)).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `a minuit l'ecran passe au nouveau jour`() {
        launch()
        waitFor("Mercredi 16 septembre")
        app.now = { today.plusDays(1).atStartOfDay() }
        waitFor("Jeudi 17 septembre")
    }

    @Test
    fun `une note en cours a minuit reste sur son jour`() {
        launch()
        waitFor("Pas encore notée")
        slide("Note globale du jour", 74)
        app.now = { today.plusDays(1).atStartOfDay() }
        waitFor("Minuit est passé : tu notes encore le 16 septembre.")
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 74 }
        waitFor("Jeudi 17 septembre")
        assertNull(stored(today.plusDays(1)))
    }

    @Test
    fun `la relance du matin ouvre la journee d'hier`() {
        app.now = { today.plusDays(1).atTime(9, 5) }
        launch(dayToOpen = today)
        waitFor("Mercredi 16 septembre")
        compose.onNode(hasContentDescription("Retour")).performClick()
        waitFor("Jeudi 17 septembre")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `le rappel est propose apres une journee enregistree, et un refus est definitif`() {
        runBlocking { journal.closeDay(today, 74, null) }
        launch()
        waitFor("Veux-tu un rappel")
        compose.onNodeWithText("Non merci").assertIsDisplayed()
        press("Non merci")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Veux-tu un rappel", substring = true)).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(false, app.reminders.shouldOffer())
    }
}
