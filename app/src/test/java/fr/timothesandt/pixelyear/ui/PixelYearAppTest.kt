package fr.timothesandt.pixelyear.ui

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.ui.settings.BackupStep
import fr.timothesandt.pixelyear.ui.settings.SettingsViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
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

    private fun launch(destination: Destination? = null) {
        val intent = destination?.let { shadowOf(it.pendingIntent(app)).savedIntent }
            ?: Intent(app, MainActivity::class.java)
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

    private fun openTab(name: String) {
        compose.onNode(hasText(name) and hasClickAction() and isSelectable()).performClick()
    }

    private fun waitGone(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()
        }
    }

    private val grid get() = compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)

    /** Choisit un jour comme le ferait un lecteur d'écran. */
    private fun pick(date: LocalDate) {
        grid.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(date.dayOfYear - 1f)
        }
    }

    @Test
    fun `l'annee - choisir un jour, le relire, le corriger`() {
        runBlocking { journal.closeDay(today.minusDays(10), 97, "Lac") }
        launch()
        openTab("Année")
        waitFor("106 jours restants, moyenne 7,9")
        waitFor("Aujourd’hui, Mercredi 16 septembre")

        pick(today.minusDays(10))
        waitFor("Lac")
        grid.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "Dimanche 6 septembre, 9,7 sur 10, Exceptionnelle, Journée mémorable",
            ),
        )
        press("Lac")
        waitFor("Exceptionnelle, record de l’année")
        waitFor("note à partir de 9,0")
        compose.onNodeWithContentDescription("Modifier cette journée").performClick()
        waitFor("Journée enregistrée")
        slide("Note globale du jour", 20)
        press("Enregistrer les changements")
        waitFor("Difficile, plus bas de l’année")
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("moyenne 4,0")
    }

    @Test
    fun `l'annee - un jour passe jamais note s'ouvre pour etre note, un jour a venir non`() {
        launch()
        openTab("Année")
        waitFor("jours restants")
        pick(today.minusDays(30))
        waitFor("Pas encore notée. Touche pour la noter.")
        pick(today.plusDays(1))
        waitFor("Lundi 17 août")
        press("Pas encore notée. Touche pour la noter.")
        waitFor("Pas encore notée")
        slide("Note globale du jour", 55)
        press("Enregistrer la journée")
        waitForStored(today.minusDays(30)) { it.globalScore == 55 }
        waitFor("Correcte")
    }

    @Test
    fun `l'annee - vue mois et annee precedente`() {
        runBlocking { journal.closeDay(LocalDate.of(2025, 3, 1), 40, "Mars") }
        launch()
        openTab("Année")
        waitFor("jours restants")
        press("Mois")
        grid.assertExists()
        compose.onNodeWithContentDescription("Année suivante").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Année précédente").performClick()
        waitFor("1 jour noté, moyenne 4,0")
        waitFor("Mars")
        compose.onNodeWithContentDescription("Année suivante").performClick()
        waitFor("jours restants")
    }

    @Test
    fun `toucher et glisser sur la grille choisissent un jour`() {
        launch()
        openTab("Année")
        waitFor("Aujourd’hui, Mercredi 16 septembre")
        grid.performTouchInput { click(percentOffset(0.5f, 0.2f)) }
        waitGone("Aujourd’hui, Mercredi 16 septembre")
        fun current() = grid.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        val touched = current()
        grid.performTouchInput {
            down(percentOffset(0.5f, 0.2f))
            repeat(6) { moveBy(Offset(width * 0.05f, 0f)) }
            up()
        }
        compose.waitUntil(10_000) { current() > touched + 7 }
    }

    @Test
    fun `memorables - filtres et ouverture`() {
        runBlocking {
            journal.closeDay(LocalDate.of(2026, 7, 18), 97, "Lac")
            journal.closeDay(LocalDate.of(2026, 3, 3), 6, "Réveil")
            journal.setManuallyMemorable(yesterday, true)
        }
        launch()
        openTab("Mémorables")
        waitFor("18 juillet · Record de l’année")
        waitFor("3 mars · Plus bas de l’année")
        waitFor("15 septembre · Ajouté par toi")
        press("Bas")
        waitGone("Lac")
        waitFor("Réveil")
        press("Réveil")
        waitFor("Journée noire, plus bas de l’année")
    }

    @Test
    fun `reglages - criteres, seuils et relance sont enregistres`() {
        launch()
        openTab("Mémorables")
        waitFor("Aucun jour mémorable")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Me demander ma journée")

        press("Me relancer si la note globale manque")
        compose.waitUntil(10_000) { !app.settings.settings.value.reminder.followUp }

        press("Ajouter un critère")
        compose.onNode(hasSetTextAction()).performTextInput("travail")
        waitFor("Ce critère existe déjà")
        compose.onNode(hasSetTextAction()).performTextReplacement("Sommeil")
        pressInDialog("Ajouter")
        waitFor("Sommeil")
        compose.onNodeWithContentDescription("Modifier Sommeil").performScrollTo().performClick()
        pressInDialog("Monter")
        waitFor("Position : 4 sur 5")
        pressInDialog("Archiver")
        waitFor("Critères archivés")
        assertEquals(listOf("Travail", "Santé", "Relations", "Énergie"), activeCriteria())
        press("Restaurer")
        waitGone("Critères archivés")
        compose.waitUntil(10_000) { activeCriteria().last() == "Sommeil" }

        press("Note haute à partir de")
        compose.onNode(hasContentDescription("Note haute à partir de"))
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(80f) }
        pressInDialog("Enregistrer")
        compose.waitUntil(10_000) { app.settings.settings.value.thresholds.high == 80 }
    }

    /** Sans écran à relire, il faut faire avancer soi-même le fil de l'interface. */
    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun pressInDialog(text: String) {
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
    }

    private fun activeCriteria() = runBlocking { app.database.criterionDao().observeActive().first() }.map { it.name }

    @Test
    fun `importer verifie, demande confirmation, puis remplace`() {
        val source = File(app.cacheDir, "source.json")
        val file = Uri.parse("content://test/source.json")
        shadowOf(app.contentResolver).run {
            registerInputStreamSupplier(file) { source.inputStream() }
            registerOutputStreamSupplier(file) { source.outputStream() }
        }
        val model = SettingsViewModel(app)
        runBlocking { journal.closeDay(today, 74, "À garder") }
        launch()
        source.writeText("n'importe quoi")
        model.readImport(file)
        waitUntilIdle { model.step == BackupStep.Failed(BackupStep.Problem.INVALID) }

        model.export(file)
        waitUntilIdle { model.step == BackupStep.Exported(2) }
        runBlocking { journal.closeDay(today, 10, "Changé") }
        model.readImport(file)
        waitUntilIdle { model.step is BackupStep.Confirm }
        assertEquals("rien avant la confirmation", 10, stored(today)!!.globalScore)
        model.confirmImport((model.step as BackupStep.Confirm).backup)
        waitUntilIdle { model.step == BackupStep.Imported(2) }
        assertEquals(DayEntity(today, 74, "À garder"), stored(today))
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
        launch(Destination.Rate(today))
        waitFor("Mercredi 16 septembre")
        compose.onNode(hasContentDescription("Retour")).performClick()
        waitFor("Jeudi 17 septembre")
    }

    @Test
    fun `les widgets ouvrent l'annee, un jour memorable, et ignorent un lien inconnu`() {
        launch(Destination.Year)
        waitFor("jours restants")
        scenario?.close()
        launch(Destination.Read(yesterday))
        waitFor("Mardi 15 septembre")
        assertNull(Destination.of(Intent("fr.timothesandt.pixelyear.OPEN/read/hier")))
        assertNull(Destination.of(Intent("fr.timothesandt.pixelyear.OPEN/autre")))
        assertNull(Destination.of(Intent(Intent.ACTION_MAIN)))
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
