package fr.timothesandt.pixelyear.ui.tag

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.Battery
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.TagRunEntity
import fr.timothesandt.pixelyear.data.TagTarget
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagFound
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class TagPassScreenTest {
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
        app.tagPass.battery = { Battery(80, plugged = false) }
        runBlocking {
            tags.create("Sport")
            (1L..3L).forEach { journal.saveDay(today.minusDays(it), 60, "Foot") }
            journal.saveDay(today.minusDays(4), 60, "Foot avec des amis")
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun scrollTo(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
    private fun press(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()
    private fun at(target: TagTarget) = runBlocking { tags.tagsAt(target) }.map { it.tag }.names()

    private fun open() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir les tags")
        compose.onNode(hasText("Voir les tags") and hasClickAction()).performScrollTo().performClick()
        waitFor("Créer tous les tags")
        press("Créer tous les tags")
    }

    @Test
    fun `tout creer sans l'IA, relire en groupe, puis tout annuler`() {
        open()
        waitFor("Textes des journées")
        assertEquals("l'écran dit que les photos ne seront pas lues", true, isShown("Sans l’IA, seuls les mots de tes textes sont lus."))
        scrollTo("Commencer")
        press("Commencer")
        waitFor("Terminé : 4 tags posés")
        assertEquals(listOf("Sport"), at(TagTarget.Day(today.minusDays(1))))

        // « Amis » n'existait pas, et n'a qu'un endroit : à la personne de voir.
        scrollTo("Ajouter « Amis » à 1 endroit")
        compose.onNode(hasText("Foot avec des amis") and isToggleable()).assertIsOn()
        press("Ajouter « Amis » à 1 endroit")
        waitUntilIdle { at(TagTarget.Day(today.minusDays(4))) == listOf("Amis", "Sport") }
        waitUntilIdle { !isShown("À toi de voir") }

        scrollTo("Annuler tout")
        press("Annuler tout")
        compose.onNode(hasText("Annuler tout") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { at(TagTarget.Day(today.minusDays(1))).isEmpty() }
        assertEquals("accepté par la personne, il reste", listOf("Amis"), at(TagTarget.Day(today.minusDays(4))))
        waitFor("Commencer")
    }

    @Test
    fun `decocher un endroit ne met le tag qu'aux autres, et ne le repropose pas`() {
        runBlocking { journal.saveDay(today.minusDays(5), 60, "Ciné avec un ami") }
        open()
        waitFor("À lire")
        scrollTo("Commencer")
        press("Commencer")
        waitFor("Terminé")
        scrollTo("Ajouter « Amis » à 2 endroits")
        compose.onNode(hasText("Ciné avec un ami") and isToggleable() and hasAnyAncestor(hasScrollToNodeAction())).performClick()
        waitFor("Ajouter « Amis » à 1 endroit")
        press("Ajouter « Amis » à 1 endroit")
        waitUntilIdle { at(TagTarget.Day(today.minusDays(4))) == listOf("Amis", "Sport") }
        assertEquals(listOf("amis"), runBlocking { tags.refusedAt(TagTarget.Day(today.minusDays(5))) })
    }

    @Test
    fun `interrompu, l'ecran dit ou il en est d'un seul mot, et sait reprendre ou annuler`() {
        runBlocking {
            val run = app.database.tagRunDao().insertRun(TagRunEntity(started = today.atTime(10, 0), withAi = false))
            app.database.tagRunDao().record(run, TagTarget.Day(today.minusDays(1)), listOf(TagFound("Sport", sure = true), TagFound("Ballon", sure = false)))
        }
        open()
        waitUntilIdle { compose.onAllNodes(hasContentDescription("25 %")).fetchSemanticsNodes().size == 1 }
        waitFor("1 tag posé et 1 à relire")
        waitFor("1 sur 4")
        scrollTo("Reprendre")
        compose.onNode(hasText("Annuler") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Annuler tout") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { at(TagTarget.Day(today.minusDays(1))).isEmpty() }
        waitFor("Commencer")
    }

    @Test
    fun `les tags d'un moment se choisissent dans son editeur, et comptent pour la journee`() {
        val id = runBlocking { journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(12, 0), globalScore = 70, reason = "Piscine")) }
        scenario = ActivityScenario.launch(shadowOf(Destination.Today.pendingIntent(app)).savedIntent)
        waitFor("Piscine")
        // Par son action : la liste bouge encore pendant que ses photos se chargent, et un toucher tomberait à côté.
        compose.onNode(hasText("Piscine", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Ajouter le tag proposé Sport")).fetchSemanticsNodes().isNotEmpty() && isShown("Modifier le moment") }
        compose.onNode(hasContentDescription("Ajouter le tag proposé Sport")).performScrollTo().performClick()
        waitUntilIdle { at(TagTarget.Moment(id)) == listOf("Sport") }
        assertEquals("pas recopié dans la journée", emptyList<String>(), at(TagTarget.Day(today)))
        assertEquals(true, runBlocking { tags.tagsAt(TagTarget.Moment(id)) }.single().fromText)
        compose.onNode(hasContentDescription("Retour")).performScrollTo().performClick()
        waitFor("Par un moment ou une photo : Sport")
    }
}
