package fr.timothesandt.pixelyear.ui.period

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.ui.year.PixelLayout
import fr.timothesandt.pixelyear.ui.year.YearMode
import kotlinx.coroutines.flow.first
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

    private fun records() = runBlocking { app.database.periodDao().all() }
    private fun periods() = records().map { it.period }
    private fun day(day: Int) = today.withDayOfMonth(day)
    private fun save(vararg periods: PeriodEntity) = runBlocking { periods.forEach { app.database.periodDao().save(it) } }

    private fun waitFor(text: String) = waitUntilIdle {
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
        waitFor(HINT)
    }

    private val pixels get() = compose.onNodeWithContentDescription(" en pixels", substring = true)

    /** Pose le doigt et le déplace pour de vrai, d'après la place de chaque jour. */
    private fun touch(mode: YearMode = YearMode.WEEKS, year: Int = today.year, gesture: TouchInjectionScope.((LocalDate) -> Offset) -> Unit) {
        pixels.performScrollTo().performTouchInput {
            val layout = PixelLayout(year, mode, width.toFloat(), density)
            gesture { date -> layout.boxOf(date).let { Offset(it.left + it.width / 2, it.top + it.height / 2) } }
        }
        compose.waitForIdle()
    }

    private fun TouchInjectionScope.longPress(at: Offset) {
        down(at)
        advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
    }

    /** Un appui long sur [from], puis glisser jusqu'à [to] sans lâcher. */
    private fun drag(from: LocalDate, to: LocalDate, mode: YearMode = YearMode.WEEKS) = touch(mode) { at ->
        longPress(at(from))
        moveTo((at(from) + at(to)) / 2f)
        moveTo(at(to))
        up()
    }

    private fun openNew(start: Int, end: Int) {
        openYear()
        drag(day(start), day(end))
        press("Noter ces jours")
        waitFor("Changer les jours sur les pixels")
    }

    private fun slide(score: Int) = compose.onNodeWithContentDescription("Note de la période").performScrollTo()
        .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(score.toFloat()) }

    @Test
    fun `maintenir et glisser choisit une periode, dans les deux sens et les deux vues`() {
        openYear()
        drag(day(3), day(9))
        waitFor("3 au 9 septembre, 7 jours")
        press("Annuler")
        waitFor(HINT)
        press("Mois")
        drag(day(9), LocalDate.of(2026, 8, 30), YearMode.MONTHS)
        waitFor("30 août au 9 septembre, 11 jours")
        press("Noter ces jours")
        waitFor("11 jours.")
        waitFor("30 août au 9 septembre")
        slide(80)
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, LocalDate.of(2026, 8, 30), day(9), 80)), periods())
        waitFor(HINT)
    }

    @Test
    fun `une poignee corrige, l'avenir est refuse, et un seul jour ne suffit pas`() {
        openYear()
        touch { at ->
            longPress(at(day(9)))
            up()
        }
        waitFor("9 septembre, 1 jour")
        compose.onNode(hasText("Noter ces jours") and hasClickAction()).assertIsNotEnabled()
        touch { at ->
            down(at(day(9)) + Offset(6f, 6f))
            moveTo(at(day(12)))
            moveTo(at(day(30)))
            up()
        }
        waitFor("9 au 16 septembre, 8 jours")
        scenario.recreate()
        waitFor("9 au 16 septembre, 8 jours")
        touch { at ->
            down(at(day(9)) - Offset(6f, 6f))
            moveTo(at(day(7)))
            moveTo(at(day(4)))
            up()
        }
        waitFor("4 au 16 septembre, 13 jours")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor(HINT)
    }

    @Test
    fun `un toucher et un glissement rapide choisissent toujours un seul jour`() {
        openYear()
        touch { at -> click(at(day(4))) }
        waitFor("Vendredi 4 septembre")
        touch { at ->
            down(at(day(4)))
            moveTo(at(day(11)))
            moveTo(at(day(15)))
            up()
        }
        waitFor("Mardi 15 septembre")
        compose.onNode(hasText("Noter ces jours")).assertDoesNotExist()
        drag(day(3), day(9))
        waitFor("Noter ces jours")
        touch { at -> click(at(LocalDate.of(2026, 1, 15))) }
        waitFor("Jeudi 15 janvier")
        compose.onNode(hasText("Noter ces jours")).assertDoesNotExist()
    }

    private fun action(name: String) {
        val actions = pixels.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnUiThread { actions.single { it.label == name }.action() }
        compose.waitForIdle()
    }

    @Test
    fun `un lecteur d'ecran choisit plusieurs jours sans le geste, un seul est refuse`() {
        openYear()
        action("Noter plusieurs jours")
        waitFor("16 septembre, 1 jour")
        compose.onNode(hasText("Noter ces jours") and hasClickAction()).assertIsNotEnabled()
        assertEquals(
            "ni l'avenir, ni croiser",
            listOf("Commencer un jour plus tôt", "Commencer une semaine plus tôt"),
            pixels.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        action("Commencer une semaine plus tôt")
        action("Commencer un jour plus tard")
        action("Finir un jour plus tôt")
        waitFor("10 au 15 septembre, 6 jours")
        press("Noter ces jours")
        waitFor("6 jours.")
        slide(80)
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, day(10), day(15), 80)), periods())
    }

    @Test
    fun `changer les jours d'une periode sur les pixels garde tout le reste`() {
        val work = runBlocking { app.database.criterionDao().observeActive().first().first().id }
        val period = PeriodEntity(1, day(8), day(10), 60, "Rhume", manuallyMemorable = true)
        runBlocking { app.database.periodDao().save(period.copy(id = 0), mapOf(work to 30)) }
        openYear()
        touch { at -> click(at(day(9))) }
        waitFor("Rhume")
        compose.onNode(hasText("Changer les jours") and hasClickAction()).performScrollTo().performClick()
        waitFor("8 au 10 septembre, 3 jours")
        fun pullEnd(to: LocalDate) = touch { at ->
            down(at(day(10)) + Offset(6f, 6f))
            moveTo(at(day(12)))
            moveTo(at(to))
            up()
        }
        pullEnd(day(14))
        waitFor("8 au 14 septembre, 7 jours")
        // Un toucher de trop ne perd pas la correction.
        touch { at -> click(at(day(3))) }
        waitFor("8 au 14 septembre, 7 jours")
        press("Annuler")
        waitFor("Changer les jours")
        assertEquals("rien avant Enregistrer", listOf(period), periods())
        compose.onNode(hasText("Changer les jours") and hasClickAction()).performScrollTo().performClick()
        waitFor("8 au 10 septembre, 3 jours")
        pullEnd(day(14))
        waitFor("8 au 14 septembre, 7 jours")
        press("Enregistrer")
        waitUntilIdle { periods().single().end == day(14) }
        assertEquals(period.copy(end = day(14)), periods().single())
        assertEquals(listOf(30), records().single().scores.map { it.score })
        waitFor("8 au 14 septembre")
        waitFor("Lundi 14 septembre")
    }

    @Test
    fun `changer les jours depuis la saisie ne perd pas ce qui est en cours`() {
        openNew(10, 12)
        compose.onNodeWithContentDescription("Que s’est-il passé ces jours-là ?").performScrollTo().performTextInput("Vacances")
        slide(80)
        compose.onNodeWithContentDescription("Période mémorable").performClick()
        compose.onNode(hasText("Changer les jours sur les pixels") and hasClickAction()).performScrollTo().performClick()
        waitFor("10 au 12 septembre, 3 jours")
        touch { at ->
            down(at(day(12)) + Offset(6f, 6f))
            moveTo(at(day(14)))
            moveTo(at(day(15)))
            up()
        }
        waitFor("10 au 15 septembre, 6 jours")
        scenario.recreate()
        waitFor("10 au 15 septembre, 6 jours")
        press("Garder ces jours")
        waitFor("6 jours.")
        waitFor("Vacances")
        // Revenir sans garder ne change rien.
        compose.onNode(hasText("Changer les jours sur les pixels") and hasClickAction()).performScrollTo().performClick()
        waitFor("10 au 15 septembre, 6 jours")
        press("Annuler")
        waitFor("6 jours.")
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, day(10), day(15), 80, "Vacances", manuallyMemorable = true)), periods())
    }

    private fun changeYear(name: String, year: Int) {
        compose.onNodeWithContentDescription(name).performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Année $year en pixels", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `une periode a cheval sur deux annees, dans les deux sens, puis de plus d'un an`() {
        app.now = { LocalDate.of(2027, 1, 10).atTime(20, 0) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Dimanche 10 janvier")
        compose.onNode(hasText("Année") and hasClickAction()).performClick()
        waitFor(HINT)
        fun hold(date: LocalDate) = touch(year = date.year) { at ->
            longPress(at(date))
            up()
        }
        // De janvier vers décembre.
        touch(year = 2027) { at ->
            longPress(at(LocalDate.of(2027, 1, 2)))
            moveTo(at(LocalDate.of(2027, 1, 4)))
            up()
        }
        waitFor("2 au 4 janvier, 3 jours")
        changeYear("Année précédente", 2026)
        waitFor("Maintiens un jour de 2026")
        touch(year = 2026) { at -> click(at(LocalDate.of(2026, 6, 3))) }
        hold(LocalDate.of(2026, 12, 28))
        waitFor("28 décembre 2026 au 4 janvier 2027, 8 jours")
        // De décembre vers janvier, sur la même sélection : la fin est la plus proche.
        changeYear("Année suivante", 2027)
        waitFor("Maintiens un jour de 2027")
        hold(LocalDate.of(2027, 1, 7))
        waitFor("28 décembre 2026 au 7 janvier 2027, 11 jours")
        // Plus d'un an.
        changeYear("Année précédente", 2026)
        changeYear("Année précédente", 2025)
        hold(LocalDate.of(2025, 11, 1))
        waitFor("1er novembre 2025 au 7 janvier 2027, 433 jours")
        press("Noter ces jours")
        waitFor("433 jours.")
        slide(80)
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, LocalDate.of(2025, 11, 1), LocalDate.of(2027, 1, 7), 80)), periods())
    }

    @Test
    fun `voir les periodes n'est propose que s'il y en a, et montre la choisie dans son annee`() {
        openYear()
        compose.onNode(hasText("Voir les périodes")).assertDoesNotExist()
        save(
            PeriodEntity(start = day(11), end = day(13), score = 60, text = "Rhume"),
            PeriodEntity(start = LocalDate.of(2025, 7, 1), end = LocalDate.of(2025, 7, 20), text = "Voyage"),
        )
        waitFor("Voir les périodes")
        compose.onNode(hasText("Rhume", substring = true)).assertDoesNotExist()
        press("Mois")
        compose.onNode(hasText("Voir les périodes") and hasClickAction()).performScrollTo().performClick()
        waitFor("Rhume")
        press("Voyage")
        waitFor("Dimanche 20 juillet")
        waitFor("Changer les jours")
        compose.onNode(hasText("Mois") and isSelectable()).assertIsSelected()
        waitFor("Voyage")
        compose.onNodeWithContentDescription("Période mémorable").performScrollTo().performClick()
        waitUntilIdle { periods().any { it.text == "Voyage" && it.manuallyMemorable } }
        compose.onNode(hasText("Mémorables") and isSelectable()).performClick()
        waitFor("1er au 20 juillet 2025 · Période")
        press("Voyage")
        waitFor("Dimanche 20 juillet")
    }

    @Test
    fun `seulement un texte, et les jours deja notes sont comptes quand il y a une note`() {
        runBlocking { app.database.journalDao().saveDay(day(14), 40, null) }
        openNew(10, 16)
        waitFor("7 jours.")
        waitFor("Donne une note, un texte ou un tag")
        compose.onNodeWithContentDescription("Que s’est-il passé ces jours-là ?").performScrollTo().performTextInput("Vacances")
        slide(80)
        waitFor("7 jours, dont 1 déjà noté qui garde sa note.")
        compose.onNodeWithContentDescription("Note de la période : effacer la note").performClick()
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(listOf(PeriodEntity(1, day(10), today, null, "Vacances")), periods())
    }

    @Test
    fun `une periode superposee note une categorie, puis se supprime`() {
        save(PeriodEntity(start = day(11), end = day(13), score = 60, text = "Rhume"))
        openNew(12, 16)
        // Les catégories arrivent de la base juste après l'écran.
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Travail")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Travail").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(30f) }
        waitFor("Enregistrer la période")
        press("Enregistrer la période")
        waitUntilIdle { periods().size == 2 }
        assertEquals("la catégorie seule suffit", PeriodEntity(2, day(12), today), periods().last())
        assertEquals(listOf(30), records().last().scores.map { it.score })
        waitFor("Travail 3,0")
        compose.onNode(hasText("12 au 16 septembre", substring = true) and hasClickAction()).performScrollTo().performClick()
        waitFor("Modifier la période")
        compose.onNodeWithContentDescription("Supprimer la période").performClick()
        waitFor("Supprimer cette période ?")
        assertEquals("rien avant la confirmation", 2, periods().size)
        pressInDialog("Supprimer la période")
        waitUntilIdle { periods().size == 1 }
        waitFor(HINT)
    }

    @Test
    fun `le detail d'un jour dit ce qui vient des periodes, et les liste toutes`() {
        val work = runBlocking { app.database.criterionDao().observeActive().first().first().id }
        runBlocking {
            app.database.periodDao().save(PeriodEntity(start = day(8), end = day(12), score = 60, text = "Rhume"))
            app.database.periodDao().save(PeriodEntity(start = day(11), end = day(14), score = 90, text = "Voyage"), mapOf(work to 30))
        }
        openYear()
        touch { at -> click(at(day(12))) }
        // Sous le jour, chaque période avec de quoi la modifier.
        waitFor("Rhume")
        waitFor("Voyage")
        press("Samedi 12 septembre")
        waitFor("Moyenne des périodes")
        waitFor("7,5")
        waitFor("d’après la période")
        waitFor("8 au 12 septembre")
        waitFor("11 au 14 septembre")
        assertEquals("rien n'est recopié", null, runBlocking { app.database.journalDao().findDay(day(12)) })
    }

    @Test
    fun `un jour de la periode montre sa note et son texte, et se note a part`() {
        save(PeriodEntity(start = today.minusDays(5), end = today.minusDays(3), score = 60, text = "Rhume"))
        openYear()
        compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(today.minusDays(4).dayOfYear - 1f) }
        waitFor("Note de la période · Correcte")
        waitFor("Rhume")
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

    private companion object {
        const val HINT = "Maintiens un jour et glisse"
    }
}
