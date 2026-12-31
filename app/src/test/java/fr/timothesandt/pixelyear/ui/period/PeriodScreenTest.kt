package fr.timothesandt.pixelyear.ui.period

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class PeriodScreenTest {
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

    private fun periods() = runBlocking { app.database.periodDao().all() }
    private fun save(vararg periods: PeriodEntity) = runBlocking { periods.forEach { app.database.periodDao().save(it) } }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun press(text: String) = compose.onNode(hasText(text, substring = true) and hasClickAction()).performClick()
    private fun pressInDialog(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

    private fun openYear() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Mercredi 16 septembre")
        compose.onNode(hasText("Année") and hasClickAction()).performClick()
        waitFor("Plusieurs jours")
    }

    private fun openNew() {
        openYear()
        compose.onNode(hasText("Plusieurs jours") and hasClickAction()).performScrollTo().performClick()
        waitFor("Premier jour")
    }

    /** Choisit un jour de septembre 2026 dans le calendrier. */
    private fun pick(row: String, day: String) {
        press(row)
        compose.onNode(hasText(day, substring = true) and hasClickAction() and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        pressInDialog("Choisir")
    }

    private fun slide(score: Int) = compose.onNodeWithContentDescription("Note de la période").performScrollTo()
        .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(score.toFloat()) }

    @Test
    fun `un seul jour est refuse avec l'explication, deux suffisent`() {
        openNew()
        waitFor("Choisis au moins deux jours. Un seul jour")
        slide(80)
        compose.onNode(hasText("Choisis au moins deux jours") and hasClickAction()).assertIsNotEnabled()
        pick("Premier jour", "September 15, 2026")
        waitFor("Choisis au moins deux jours. Un seul jour")
        pick("Dernier jour", "September 16, 2026")
        waitFor("2 jours.")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, today.minusDays(1), today, 80)), periods())
        waitFor("15 au 16 septembre")
    }

    @Test
    fun `seulement un texte, et les jours deja notes sont comptes quand il y a une note`() {
        runBlocking { app.database.journalDao().saveDay(today.minusDays(2), 40, null) }
        openNew()
        pick("Premier jour", "September 10, 2026")
        pick("Dernier jour", "September 16, 2026")
        waitFor("7 jours.")
        waitFor("Donne une note ou un texte")
        compose.onNodeWithContentDescription("Que s’est-il passé ces jours-là ?").performScrollTo().performTextInput("Vacances")
        slide(80)
        waitFor("7 jours, dont 1 déjà noté qui garde sa note.")
        compose.onNodeWithContentDescription("Note de la période : effacer la note").performClick()
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, today.minusDays(6), today, null, "Vacances")), periods())
    }

    @Test
    fun `un chevauchement est explique et mene a l'autre periode, qui se supprime`() {
        save(PeriodEntity(start = today.minusDays(5), end = today.minusDays(3), score = 60, text = "Rhume"))
        openNew()
        pick("Premier jour", "September 12, 2026")
        pick("Dernier jour", "September 16, 2026")
        slide(80)
        waitFor("11 au 13 septembre")
        waitFor("donne déjà 6,0")
        press("Ouvrir cette période")
        waitFor("Modifier la période")
        waitFor("Rhume")
        compose.onNodeWithContentDescription("Supprimer la période").performClick()
        waitFor("Supprimer cette période ?")
        assertEquals("rien avant la confirmation", 1, periods().size)
        pressInDialog("Supprimer la période")
        waitUntilIdle { periods().isEmpty() }
        waitFor("Plusieurs jours")
    }

    @Test
    fun `un jour de la periode montre sa note et son texte, et se note a part`() {
        save(PeriodEntity(start = today.minusDays(5), end = today.minusDays(3), score = 60, text = "Rhume"))
        openYear()
        compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(today.minusDays(4).dayOfYear - 1f) }
        waitFor("Note de la période · Rhume")
        press("Samedi 12 septembre")
        waitFor("11 au 13 septembre")
        waitFor("6,0")
        compose.onNodeWithContentDescription("Modifier cette journée").performClick()
        waitFor("Période : correcte")
        compose.onNodeWithContentDescription("Note globale du jour").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(20f) }
        press("Enregistrer la journée")
        waitUntilIdle { runBlocking { app.database.journalDao().findDay(today.minusDays(4)) }?.globalScore == 20 }
        assertEquals("la période ne bouge pas", 60, periods().single().score)
    }

    @Test
    fun `aujourd'hui dans une periode reste a noter`() {
        save(PeriodEntity(start = today.minusDays(1), end = today, score = 60, text = "Rhume"))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Période : correcte")
        waitFor("Glisse le curseur pour noter")
        compose.onNode(hasText("Hier n’a pas encore", substring = true)).assertDoesNotExist()
    }
}
