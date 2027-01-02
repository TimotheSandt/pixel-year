package fr.timothesandt.pixelyear.ui.tag

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodTags
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagSource
import fr.timothesandt.pixelyear.domain.TagSuggestion
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class TagScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val tags get() = app.database.tagDao()
    private val journal get() = app.database.journalDao()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        runBlocking { journal.saveDay(today.minusDays(1), 60, null) }
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun launch(destination: Destination) {
        scenario = ActivityScenario.launch(shadowOf(destination.pendingIntent(app)).savedIntent)
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun isNamed(name: String) = compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun waitNamed(name: String) = waitUntilIdle { isNamed(name) }
    private fun named(name: String) = compose.onNodeWithContentDescription(name)
    private fun press(text: String) {
        val node = compose.onNode(hasText(text) and hasClickAction())
        if (hasAnyAncestor(hasScrollAction()).matches(node.fetchSemanticsNode())) node.performScrollTo()
        node.performClick()
    }
    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))
    private val dialogField get() = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
    private fun ofDay(date: LocalDate) = runBlocking { tags.observeDay(date).first() }.names()
    private fun all() = runBlocking { tags.observeAll().first() }.names()
    private fun write(hint: String, text: String) = named(hint).performScrollTo().performTextReplacement(text)

    @Test
    fun `une proposition s'ajoute d'un toucher, se refuse pour ce texte, et jamais toute seule`() {
        launch(Destination.Today)
        waitFor("Tags")
        write(REASON, "Foot avec des amis")
        waitNamed("Ajouter le tag proposé Sport")
        waitNamed("Ajouter le tag proposé Amis")
        assertEquals("rien sans un toucher", emptyList<String>(), all())

        named("Ajouter le tag proposé Sport").performScrollTo().performClick()
        waitNamed("Retirer le tag Sport")
        named("Ne pas proposer Amis").performScrollTo().performClick()
        waitUntilIdle { !isNamed("Ajouter le tag proposé Amis") }
        assertEquals(listOf("Sport"), ofDay(today))
        assertEquals("un tag ne ferme pas la journée", null, runBlocking { journal.findDay(today) }?.globalScore)

        // Retiré à la main, il n'est pas reproposé aussitôt ; un mot nouveau le fait revenir.
        named("Retirer le tag Sport").performScrollTo().performClick()
        waitUntilIdle { ofDay(today).isEmpty() && !isNamed("Retirer le tag Sport") }
        assertEquals(false, isNamed("Ajouter le tag proposé Sport"))
        write(REASON, "Foot avec des amis, puis piscine")
        waitNamed("Ajouter le tag proposé Sport")
        assertEquals(false, isNamed("Ajouter le tag proposé Amis"))
        write(REASON, "Pas de piscine")
        waitUntilIdle { !isNamed("Ajouter le tag proposé Sport") }
    }

    @Test
    fun `une autre source de propositions se branche sans changer l'ecran`() {
        app.tagSource = TagSource { input -> listOf(TagSuggestion("Vu par la source", setOf(input.text))) }
        launch(Destination.Today)
        waitNamed("Ajouter le tag proposé Vu par la source")
    }

    @Test
    fun `choisir un tag existant ou en creer un, puis le retrouver depuis la journee`() {
        runBlocking {
            tags.create("Échecs")
            journal.saveDay(today.minusDays(3), 80, "Tournoi")
        }
        launch(Destination.Read(today.minusDays(3)))
        waitNamed("Modifier cette journée")
        named("Modifier cette journée").performClick()
        waitNamed("Ajouter un tag")
        named("Ajouter un tag").performScrollTo().performClick()
        dialogField.performTextInput("echecs")
        compose.onNode(hasText("Échecs") and isToggleable()).performClick()
        waitUntilIdle { ofDay(today.minusDays(3)) == listOf("Échecs") }
        dialogField.performTextReplacement("Club")
        inDialog("Créer « Club »").performClick()
        waitUntilIdle { ofDay(today.minusDays(3)) == listOf("Club", "Échecs") }

        waitUntilIdle { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        named("Retour").performScrollTo().performClick()
        waitNamed("Modifier cette journée")
        press("Club")
        waitFor("1 journée")
        waitFor("Tournoi")
    }

    @Test
    fun `liste des tags - creer, renommer sans doublon, supprimer en sachant ce qui part`() {
        runBlocking {
            tags.addToDay(today.minusDays(1), "Sport")
            app.database.periodDao().save(PeriodEntity(start = today.minusDays(9), end = today.minusDays(7)), tags = PeriodTags(listOf("Sport")))
        }
        launch(Destination.Year)
        waitFor("Voir les tags")
        press("Voir les tags")
        waitFor("1 journée et 1 période")
        named("Créer un tag").performClick()
        dialogField.performTextInput("SPORT")
        waitFor("Ce tag existe déjà.")
        inDialog("Créer").assertIsNotEnabled()
        dialogField.performTextReplacement("Amis")
        inDialog("Créer").performClick()
        waitFor("Pas encore utilisé")

        compose.onNode(hasText("Sport") and hasClickAction()).performClick()
        waitNamed("Renommer le tag")
        named("Renommer le tag").performClick()
        dialogField.performTextReplacement("Course")
        inDialog("Enregistrer").performClick()
        waitFor("Course")
        assertEquals(listOf("Course"), ofDay(today.minusDays(1)))

        named("Supprimer le tag").performClick()
        waitFor("Il sera retiré de : 1 journée et 1 période.")
        waitFor("Dont 1 période qui n’a rien d’autre")
        inDialog("Annuler").performClick()
        assertEquals(listOf("Amis", "Course"), all())
        named("Supprimer le tag").performClick()
        inDialog("Supprimer le tag").performClick()
        waitUntilIdle { all() == listOf("Amis") }
        waitFor("Pas encore utilisé")
        assertEquals("la note reste", 60, runBlocking { journal.findDay(today.minusDays(1)) }?.globalScore)
        assertEquals(0, runBlocking { app.database.periodDao().all() }.size)
    }

    @Test
    fun `un tag dans l'annee - ses jours, ceux de ses periodes, et sa liste`() {
        runBlocking {
            tags.addToDay(today.minusDays(1), "Sport")
            app.database.periodDao().save(PeriodEntity(start = today.minusDays(1), end = today.plusDays(4), text = "Stage"), tags = PeriodTags(listOf("Sport")))
        }
        launch(Destination.Year)
        waitFor("Voir les tags")
        compose.onNode(hasText("Sport") and isToggleable()).performScrollTo().performClick()
        // Les jours à venir de la période ne comptent pas encore.
        waitFor("Sport : 2 jours cette année")
        val grid = compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
        fun described() = grid.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
        waitUntilIdle { described().endsWith(", Sport") }
        grid.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(today.dayOfYear - 5f) }
        waitUntilIdle { !described().endsWith("Sport") }

        press("Voir la liste")
        waitFor("Stage")
        press("Voir dans l’année")
        waitFor("Sport : 2 jours cette année")
        compose.onNode(hasText("Sport") and isToggleable()).performScrollTo().performClick()
        waitUntilIdle { !isShown("cette année") }
    }

    @Test
    fun `les tags d'une periode attendent son enregistrement`() {
        val id = runBlocking { app.database.periodDao().save(PeriodEntity(start = today.minusDays(5), end = today.minusDays(3), score = 70, text = "Vacances à la mer")) }
        launch(Destination.Period(id))
        waitFor("Vacances à la mer")
        press("Modifier")
        waitNamed("Ajouter le tag proposé Voyage")
        named("Ajouter le tag proposé Voyage").performScrollTo().performClick()
        waitNamed("Retirer le tag Voyage")
        named("Ne pas proposer Nature").performScrollTo().performClick()
        waitUntilIdle { !isNamed("Ajouter le tag proposé Nature") }
        assertEquals(emptyList<String>(), runBlocking { app.database.periodDao().all() }.single().tags.names())
        scenario?.recreate()
        waitNamed("Retirer le tag Voyage")
        press("Enregistrer la période")
        waitUntilIdle { runBlocking { app.database.periodDao().all() }.single().tags.names() == listOf("Voyage") }
        assertNotNull(runBlocking { tags.periodRefusals(id) }.find { it.key == "nature" })
    }

    private companion object {
        const val REASON = "Pourquoi cette note ?"
    }
}
