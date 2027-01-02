package fr.timothesandt.pixelyear.ui

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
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
import androidx.test.platform.app.InstrumentationRegistry
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MediaSearchEntity
import fr.timothesandt.pixelyear.data.MemorableSort
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.QuickNote
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.data.SettingsStore
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.ui.day.Edit
import fr.timothesandt.pixelyear.ui.day.EntryDraft
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.day.HandedMoment
import fr.timothesandt.pixelyear.ui.day.StoredDay
import fr.timothesandt.pixelyear.ui.settings.BackupStep
import fr.timothesandt.pixelyear.ui.settings.SettingsViewModel
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
        runBlocking { journal.saveDay(yesterday, 60, null) }
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.closeAfterWork()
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
        val button = compose.onNode(hasText(text) and hasClickAction())
        // Le bouton d'enregistrement est fixé en bas : rien à faire défiler.
        val scrolls = hasAnyAncestor(hasScrollAction()).matches(button.fetchSemanticsNode())
        // L'écran peut encore bouger après un chargement : un toucher à un endroit précis tomberait parfois à côté.
        (if (scrolls) button.performScrollTo() else button).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun stored(date: LocalDate): DayEntity? = runBlocking { journal.observeDay(date).first() }

    private fun waitForStored(date: LocalDate, expected: (DayEntity) -> Boolean) {
        waitUntilIdle { stored(date)?.let(expected) == true }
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
        runBlocking { journal.saveDay(today.minusDays(10), 97, "Lac") }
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
        runBlocking { journal.saveDay(LocalDate.of(2025, 3, 1), 40, "Mars") }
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
    @Config(qualifiers = "w411dp-h891dp")
    fun `l'annee - n'afficher qu'une categorie`() {
        val sleep = runBlocking { app.database.criterionDao().observeActive().first() }.last()
        runBlocking {
            journal.saveDay(today, 90, "Fête", mapOf(sleep.id to 30))
            journal.saveMoment(MomentEntity(date = today.minusDays(2), time = LocalTime.NOON), mapOf(sleep.id to 50))
        }
        launch()
        openTab("Année")
        waitFor("moyenne 6,7")
        press("Sommeil")
        waitFor("moyenne 4,0")
        waitFor("Sommeil · Fête")
        pick(today.minusDays(2))
        waitFor("Sommeil, d’après tes moments")
        pick(yesterday)
        waitFor("Sommeil : pas noté ce jour-là")
        press("Global")
        waitFor("moyenne 6,7")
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
            journal.saveDay(LocalDate.of(2026, 7, 18), 97, "Lac")
            journal.saveDay(LocalDate.of(2026, 3, 3), 6, "Réveil")
            journal.setManuallyMemorable(yesterday, true)
        }
        launch()
        openTab("Mémorables")
        waitFor("18 juillet · Record de l’année")
        waitFor("3 mars · Plus bas de l’année")
        waitFor("15 septembre · Ajouté par toi")
        press("Raison : toutes")
        waitFor("Hauts")
        press("Bas")
        waitGone("Lac")
        waitFor("Réveil")
        press("Réveil")
        waitFor("Journée noire, plus bas de l’année")
    }

    @Test
    fun `memorables - le tri choisi est retenu`() {
        runBlocking {
            journal.saveDay(yesterday, 95, "Belle")
            journal.saveDay(today.minusDays(5), 3, "Triste")
            app.database.periodDao().save(PeriodEntity(start = today.minusDays(4), end = today.minusDays(2), score = 50, text = "Voyage", manuallyMemorable = true))
        }
        fun order() = listOf("Belle", "Voyage", "Triste").sortedBy {
            compose.onNode(hasText(it, substring = true)).fetchSemanticsNode().positionInRoot.y
        }
        fun sort(from: String, to: String) {
            press("Trier : $from")
            waitFor(to)
            compose.onNode(hasText(to) and hasClickAction()).performClick()
            waitFor("Trier : $to")
        }
        launch()
        openTab("Mémorables")
        waitFor("Voyage")
        assertEquals(listOf("Belle", "Voyage", "Triste"), order())
        sort("Plus récents", "Plus anciens")
        assertEquals(listOf("Triste", "Voyage", "Belle"), order())
        sort("Plus anciens", "Meilleures notes")
        assertEquals(listOf("Belle", "Voyage", "Triste"), order())
        sort("Meilleures notes", "Moins bonnes notes")
        assertEquals(listOf("Triste", "Voyage", "Belle"), order())
        press("Raison : toutes")
        waitFor("Hauts")
        press("Ajoutés par moi")
        waitGone("Triste")
        waitFor("Voyage")
        assertEquals(MemorableSort.WORST, SettingsStore(app).memorableSort.value)
    }

    @Test
    fun `reglages - categories, seuils et relance sont enregistres`() {
        launch()
        openTab("Mémorables")
        waitFor("Rien de mémorable")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Me demander ma journée")

        press("Me relancer si la note globale manque")
        compose.waitUntil(10_000) { !app.settings.settings.value.reminder.followUp }

        press("Ajouter une catégorie")
        compose.onNode(hasSetTextAction()).performTextInput("travail")
        waitFor("Cette catégorie existe déjà")
        compose.onNode(hasSetTextAction()).performTextReplacement("Loisirs")
        pressInDialog("Ajouter")
        waitFor("Loisirs")
        compose.onNodeWithContentDescription("Modifier Loisirs").performScrollTo().performClick()
        pressInDialog("Monter")
        waitFor("Position : 5 sur 6")
        pressInDialog("Archiver")
        waitFor("Catégories archivées")
        assertEquals(listOf("Travail", "Santé", "Relations", "Énergie", "Sommeil"), activeCriteria())
        press("Restaurer")
        waitGone("Catégories archivées")
        compose.waitUntil(10_000) { activeCriteria().last() == "Loisirs" }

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

    private fun openSettings() {
        openTab("Mémorables")
        waitFor("Périodes")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Me demander ma journée")
    }

    @Test
    fun `supprimer une categorie - annuler ne change rien, confirmer nettoie partout`() {
        val sleep = runBlocking { app.database.criterionDao().observeActive().first() }.last()
        runBlocking {
            journal.saveDay(yesterday, 60, null, mapOf(sleep.id to 30))
            journal.saveMoment(MomentEntity(date = yesterday, time = LocalTime.NOON), mapOf(sleep.id to 50))
            app.database.criterionDao().setReminder(sleep.id, LocalTime.of(9, 0))
        }
        launch()
        waitFor("Pas encore notée")
        // Une note en cours pour elle, et l'année qui ne montre qu'elle.
        slide("Sommeil", 80)
        waitFor("Estimée : très bonne")
        openTab("Année")
        waitFor("jours restants")
        press("Sommeil")
        waitFor("moyenne 3,0")
        openSettings()

        fun ask() {
            compose.onNodeWithContentDescription("Modifier Sommeil").performScrollTo().performClick()
            pressInDialog("Supprimer définitivement")
            waitFor("Supprimer « Sommeil » ?")
        }
        ask()
        waitFor("Notes effacées : 1 journée et 1 moment.")
        waitFor("Dont 1 moment qui n’a aucune autre note")
        waitFor("Son rappel de 09:00 sera retiré.")
        assertEquals(0, compose.onAllNodes(hasText("valeur estimée", substring = true)).fetchSemanticsNodes().size)
        pressInDialog("Annuler")
        waitGone("Supprimer « Sommeil » ?")
        assertEquals("Sommeil", activeCriteria().last())
        assertEquals(1, runBlocking { journal.observeRecord(yesterday).first() }!!.scores.size)

        ask()
        pressInDialog("Supprimer définitivement")
        waitUntilIdle { "Sommeil" !in activeCriteria() }
        assertEquals(DayEntity(yesterday, 60), stored(yesterday))
        assertEquals(0, runBlocking { journal.observeRecord(yesterday).first() }!!.moments.size)

        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Périodes")
        openTab("Année")
        waitFor("moyenne 6,0")
        openTab("Aujourd’hui")
        waitFor("Pas encore notée")
        waitGone("Sommeil")
        slide("Note globale du jour", 70)
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 70 }
    }

    @Test
    fun `supprimer une categorie archivee, puis noter sans aucune categorie`() {
        runBlocking {
            val dao = app.database.criterionDao()
            val all = dao.observeActive().first()
            all.drop(1).forEach { dao.deleteForever(it.id) }
            dao.archive(all.first().id)
        }
        launch()
        waitFor("Pas encore notée")
        openSettings()
        compose.onNodeWithContentDescription("Supprimer définitivement Travail").performScrollTo().performClick()
        waitFor("Elle n’est notée nulle part")
        pressInDialog("Supprimer définitivement")
        waitGone("Catégories archivées")
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Périodes")
        openTab("Année")
        waitFor("jours restants")
        openTab("Aujourd’hui")
        slide("Note globale du jour", 70)
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 70 }
    }

    private fun alarmTimes(): Set<LocalTime> =
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .map { Instant.ofEpochMilli(it.triggerAtMs).atZone(ZoneId.systemDefault()).toLocalTime() }.toSet()

    @Test
    fun `reglages - l'heure du soir et celle d'une categorie deplacent les alarmes`() {
        launch()
        openTab("Mémorables")
        waitFor("Rien de mémorable")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Me demander ma journée")
        waitUntilIdle { LocalTime.of(21, 30) in alarmTimes() }

        press("Me demander ma journée")
        setHour("22")
        waitUntilIdle { LocalTime.of(22, 30) in alarmTimes() && LocalTime.of(21, 30) !in alarmTimes() }

        compose.onAllNodes(hasText("Sommeil") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitFor("Rappel pour Sommeil")
        setHour("10")
        waitUntilIdle { alarmTimes() == setOf(LocalTime.of(22, 30), LocalTime.of(10, 0)) }
        waitFor("10:00")

        press("10:00")
        pressInDialog("Désactiver")
        waitUntilIdle { alarmTimes() == setOf(LocalTime.of(22, 30)) }
    }

    private fun setHour(hour: String) {
        compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog())).onFirst().performTextReplacement(hour)
        pressInDialog("Choisir")
    }

    @Test
    fun `un rappel ouvre la saisie meme si l'app etait restee sur un autre ecran`() {
        val sleep = runBlocking { app.database.criterionDao().observeActive().first() }.last()
        launch()
        waitFor("Pas encore notée")
        openTab("Mémorables")
        waitFor("Rien de mémorable")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Me demander ma journée")
        fun follow(destination: Destination) = scenario!!.onActivity {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, shadowOf(destination.pendingIntent(app)).savedIntent)
        }
        follow(Destination.RateCategory(today, sleep.id))
        waitFor("Mercredi 16 septembre")
        waitGone("Me demander ma journée")

        openTab("Année")
        waitFor("jours restants")
        follow(Destination.Memorable)
        waitFor("Rien de mémorable")
        follow(Destination.Rate(yesterday))
        waitFor("Mardi 15 septembre")
    }

    @Test
    fun `le rappel d'une categorie ouvre la saisie sur elle`() {
        val sleep = runBlocking { app.database.criterionDao().observeActive().first() }.last()
        launch(Destination.RateCategory(today, sleep.id))
        waitFor("Mercredi 16 septembre")
        // Hors de l'écran au départ sur ce petit écran : la saisie a défilé jusqu'à elle.
        compose.waitUntil(10_000) { compose.onNodeWithContentDescription("Sommeil").isDisplayed() }
        scenario?.close()
        launch(Destination.RateCategory(yesterday, sleep.id))
        waitFor("Mardi 15 septembre")
        compose.waitUntil(10_000) { compose.onNodeWithContentDescription("Sommeil").isDisplayed() }
    }

    /** L'écran vient de charger : un premier toucher peut se perdre. */
    private fun pressUntil(text: String, opened: String) = waitUntilIdle {
        fun isThere(what: String) = compose.onAllNodes(hasText(what)).fetchSemanticsNodes().isNotEmpty()
        if (!isThere(opened) && isThere(text)) press(text)
        isThere(opened)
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
        runBlocking { journal.saveDay(today, 74, "À garder") }
        launch()
        source.writeText("n'importe quoi")
        model.readImport(file)
        waitUntilIdle { model.step == BackupStep.Failed(BackupStep.Problem.INVALID) }

        model.export(file, photos = false, videos = false)
        waitUntilIdle { model.step == BackupStep.Exported(2) }
        runBlocking { journal.saveDay(today, 10, "Changé") }
        rateFromWidget(today, 74)
        model.readImport(file)
        waitUntilIdle { model.step is BackupStep.Confirm }
        assertEquals("rien avant la confirmation", 74, stored(today)!!.globalScore)
        model.confirmImport(model.step as BackupStep.Confirm)
        waitUntilIdle { model.step == BackupStep.Imported(2) }
        assertEquals(DayEntity(today, 74, "À garder"), stored(today))
        assertEquals("importée, la note est normale", 0, app.quickNotes.notes.value.size)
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
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Pas encore noté"))

        slide("Travail", 88)
        compose.onNodeWithContentDescription("Travail")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "8,8 sur 10, Très bonne"))
        compose.onNodeWithContentDescription("Pourquoi cette note ?").performScrollTo().performTextInput("Présentation")
        press("Enregistrer la journée")
        waitFor("Journée enregistrée")
        assertEquals(DayEntity(today, 74, "Présentation"), stored(today))
        assertEquals(listOf(88), runBlocking { journal.observeRecord(today).first() }!!.scores.map { it.score })

        compose.onNodeWithContentDescription("Travail : effacer la note").performScrollTo().performClick()
        slide("Note globale du jour", 30)
        waitFor("Changements non enregistrés")
        press("Enregistrer les changements")
        waitFor("Journée enregistrée")
        assertEquals(DayEntity(today, 30, "Présentation"), stored(today))
        assertEquals(0, runBlocking { journal.observeRecord(today).first() }!!.scores.size)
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
    fun `noter plusieurs categories dans un moment, le corriger, clore, le supprimer`() {
        launch()
        waitFor("Pas encore notée")
        compose.onNodeWithContentDescription("Pourquoi cette note ?").performScrollTo().performTextInput("Écrit avant")
        press("Noter un moment")
        waitFor("Nouveau moment")
        compose.onNodeWithText("Glisse le curseur pour noter").assertIsNotEnabled()
        slide("Relations", 40)
        slide("Travail", 80)
        waitFor("Estimée : correcte")
        compose.onNodeWithContentDescription("Pourquoi ?").performScrollTo().performTextInput("Désaccord")
        press("Noter ce moment")
        waitFor("Travail 8,0 · Relations 4,0")
        waitFor("Pas encore enregistrée")
        assertEquals(LocalTime.of(20, 0), moments().single().moment.time)
        assertNull("un moment ne clôt pas", stored(today)!!.globalScore)

        press("Désaccord")
        waitFor("Modifier le moment")
        compose.onNodeWithContentDescription("Travail : effacer la note").performScrollTo().performClick()
        slide("Note du moment", 50)
        press("Enregistrer le moment")
        waitFor("Global 5,0 · Relations 4,0")

        // La raison écrite avant le moment est encore là, sans note globale.
        press("Enregistrer sans note globale")
        waitForStored(today) { it.reason == "Écrit avant" && it.globalScore == null }
        waitFor("Clore la journée")
        waitFor("Estimée : mitigée")
        press("Clore la journée")
        waitFor("Proposition : 4,0")
        assertNull("une proposition n'est pas une note", stored(today)!!.globalScore)
        press("Valider la note globale")
        waitForStored(today) { it.globalScore == 40 && it.reason == "Écrit avant" }
        waitFor("Journée enregistrée")

        press("Désaccord")
        waitFor("Modifier le moment")
        press("Supprimer")
        waitFor("Supprimer ce moment ?")
        pressInDialog("Supprimer")
        waitGone("Désaccord")
        assertEquals(0, moments().size)
        assertEquals("supprimer un moment ne change pas la note", 40, stored(today)!!.globalScore)
    }

    @Test
    fun `un moment memorable l'est sans sa journee, se filtre, s'ouvre et cesse de l'etre`() {
        runBlocking {
            journal.saveDay(today, 50, "Journée banale")
            journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(6, 50), globalScore = 60, reason = "Lever du soleil"))
            journal.setManuallyMemorable(yesterday, true)
        }
        launch()
        waitFor("Lever du soleil")
        pressUntil("Lever du soleil", "Ta journée ne le devient pas pour autant.")
        press("Moment mémorable")
        assertFalse("rien avant d'enregistrer", moments().single().moment.memorable)
        press("Enregistrer le moment")
        waitUntilIdle { moments().single().moment.memorable }
        assertFalse("la journée ne change pas", stored(today)!!.manuallyMemorable)
        openTab("Mémorables")
        waitFor("Moment de 06:50, 16 septembre")
        waitFor("ajouté par toi")
        press("Moments")
        waitGone("ajouté par toi")
        press("Jours")
        waitGone("Lever du soleil")
        waitFor("ajouté par toi")
        press("Moments")
        press("Lever du soleil")
        waitFor("Modifier le moment")
        press("Moment mémorable")
        press("Enregistrer le moment")
        waitFor("Rien ne correspond à ce filtre.")
        assertEquals("et l'étoile d'hier est restée", true, stored(yesterday)!!.manuallyMemorable)
    }

    @Test
    fun `une journee sans note globale est estimee partout, et reste a noter`() {
        val categories = runBlocking { app.database.criterionDao().observeActive().first() }
        runBlocking { journal.saveDay(today, null, "Sport", mapOf(categories[1].id to 95)) }
        launch()
        waitFor("Estimée : exceptionnelle")
        openTab("Année")
        waitFor("Estimée, note globale à donner · Sport")
        waitFor("moyenne 7,8")
        openTab("Mémorables")
        waitFor("Record de l’année, estimée")
        press("Sport")
        waitFor("Estimée, note globale à donner")
        assertNull(stored(today)!!.globalScore)
    }

    @Test
    fun `creer une categorie depuis la saisie`() {
        launch()
        waitFor("Pas encore notée")
        press("Catégorie")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Loisirs")
        pressInDialog("Ajouter")
        waitFor("Loisirs")
        slide("Loisirs", 70)
        press("Enregistrer sans note globale")
        waitUntilIdle { runBlocking { journal.observeRecord(today).first() }?.scores?.size == 1 }
        assertEquals("Loisirs", activeCriteria().last())
    }

    private fun moments(): List<MomentRecord> = runBlocking { journal.observeRecord(today).first() }?.moments.orEmpty()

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
        waitFor("La journée a changé : tu notes encore le 16 septembre.")
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 74 }
        waitFor("Jeudi 17 septembre")
        assertNull(stored(today.plusDays(1)))
    }

    private fun endDayAt(hour: Int) = app.settings.save(app.settings.settings.value.copy(dayEnd = DayEnd(hour)))

    @Test
    fun `journee qui finit a 4 h - un moment a 1 h compte pour la veille, apres ceux du soir`() {
        endDayAt(4)
        runBlocking {
            journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(22, 0), globalScore = 60, reason = "Soir"))
            journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(3, 0), globalScore = 20, reason = "Insomnie"))
        }
        app.now = { today.plusDays(1).atTime(1, 0) }
        launch()
        waitFor("Mercredi 16 septembre")
        press("Noter un moment")
        waitFor("Après minuit, compte pour le 16 septembre")
        slide("Note du moment", 90)
        press("Noter ce moment")
        waitFor("3 moments notés")
        val moments = runBlocking { journal.observeRecord(today).first() }.let { StoredDay(it, emptyList()) }.moments.map { it.moment }
        assertEquals(listOf(3 to false, 22 to false, 1 to true), moments.map { it.time.hour to it.afterMidnight })
        app.now = { today.plusDays(1).atTime(3, 59) }
        compose.waitForIdle()
        waitFor("Mercredi 16 septembre")
        app.now = { today.plusDays(1).atTime(4, 0) }
        waitFor("Jeudi 17 septembre")
    }

    @Test
    fun `regler la fin de la journee change aujourd'hui tout de suite, sans perdre la saisie`() {
        app.now = { today.plusDays(1).atTime(2, 0) }
        launch()
        waitFor("Jeudi 17 septembre")
        slide("Note globale du jour", 74)
        openTab("Mémorables")
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Réglages")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Ce que tu notes après minuit compte pour le nouveau jour.")
        press("Fin de la journée")
        compose.onNode(hasText("4 h") and hasAnyAncestor(isDialog())).performClick()
        waitFor("Ce que tu notes avant 4 h compte pour la veille.")
        assertEquals(today, app.today())
        compose.onNodeWithContentDescription("Retour").performClick()
        openTab("Aujourd’hui")
        waitFor("tu notes encore le 17 septembre")
        press("Enregistrer la journée")
        waitForStored(today.plusDays(1)) { it.globalScore == 74 }
        waitFor("Mercredi 16 septembre")
        assertNull(stored(today))
    }

    @Test
    fun `nouvel an a 1 h, journee qui finit a 4 h - on est encore l'annee d'avant`() {
        endDayAt(4)
        app.now = { LocalDate.of(2027, 1, 1).atTime(1, 0) }
        launch()
        waitFor("Jeudi 31 décembre")
        openTab("Année")
        waitFor("2026")
        waitFor("Dernier jour")
    }

    @Test
    fun `la nuit notee au reveil s'ouvre meme si la journee n'a pas encore commence`() {
        endDayAt(6)
        val sleep = runBlocking { app.database.criterionDao().observeActive().first() }.last()
        app.now = { today.plusDays(1).atTime(5, 30) }
        launch(Destination.RateCategory(today.plusDays(1), sleep.id))
        waitFor("Jeudi 17 septembre")
    }

    @Test
    fun `anciennes photos - proposees une fois, puis dans les reglages tant qu'il en reste`() {
        val name = "00000000-0000-0000-0000-000000000001.jpg"
        runBlocking { app.database.photoDao().add(PhotoEntity(date = yesterday, file = name, toComplete = true)) }
        launch()
        waitFor("1 photo ou vidéo a été ajoutée sans ses informations")
        press("Plus tard")
        waitGone("sans ses informations")
        openTab("Mémorables")
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Réglages")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Compléter mes anciennes photos")
        press("Compléter mes anciennes photos")
        waitFor("1 photo ou vidéo à compléter")
        runBlocking { app.database.mediaSearchDao().put(MediaSearchEntity(name, SearchState.NOT_FOUND)) }
        waitFor("1 photo introuvable")
        press("Laisser comme ça")
        waitFor("Laissées comme ça")
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Tes données")
        waitFor("1 laissée sans ses informations")
        runBlocking { app.database.mediaSearchDao().completeDay(name) }
        waitGone("Compléter mes anciennes photos")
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
        runBlocking { journal.saveDay(today, 74, null) }
        launch()
        waitFor("Veux-tu un rappel")
        compose.onNodeWithText("Non merci").assertIsDisplayed()
        press("Non merci")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Veux-tu un rappel", substring = true)).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(false, app.reminders.shouldOffer())
    }

    @Test
    fun `la saisie de la petite fenetre continue dans l'app, sans etre enregistree`() {
        launch()
        waitFor("Mercredi 16 septembre")
        slide("Note globale du jour", 30)
        waitFor("Pas encore enregistrée")
        app.handedDraft = HandedDraft(today, EntryDraft(global = Edit(81), reason = "Écrit dans la fenêtre"))
        scenario!!.onActivity {
            val intent = shadowOf(Destination.Rate(today).pendingIntent(app)).savedIntent
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent)
        }
        waitFor("Écrit dans la fenêtre")
        waitFor("8,1")
        waitFor("Pas encore enregistrée")
        assertNull(stored(today))
        assertNull(app.handedDraft)
        press("Enregistrer la journée")
        waitForStored(today) { it.globalScore == 81 && it.reason == "Écrit dans la fenêtre" }
    }

    @Test
    fun `un moment commence dans la petite fenetre continue dans l'ecran Moment`() {
        runBlocking { app.widgets.quickRate(today, 30).join() }
        app.handedDraft = HandedDraft(today, EntryDraft(global = Edit(30), reason = "Midi"), HandedMoment(LocalTime.of(12, 30), memorable = true))
        launch(Destination.Rate(today))
        waitFor("Nouveau moment")
        waitFor("Midi")
        waitFor("12:30")
        press("Noter ce moment")
        waitForStored(today) { it.globalScore == null }
        assertEquals(listOf(30 to true), runBlocking { journal.observeRecord(today).first() }!!.moments.map { it.moment.globalScore to it.moment.memorable })
        waitFor("1 moment noté")
        assertNull(app.handedDraft)
    }

    @Test
    fun `la saisie d'hier continue dans l'ecran d'hier`() {
        app.handedDraft = HandedDraft(yesterday, EntryDraft(global = Edit(81)))
        launch(Destination.Rate(yesterday))
        waitFor("Mardi 15 septembre")
        waitFor("Changements non enregistrés")
        waitFor("8,1")
        assertEquals(60, stored(yesterday)!!.globalScore)
    }

    private fun rateFromWidget(date: LocalDate, vararg scores: Int) =
        runBlocking { scores.forEach { app.widgets.quickRate(date, it).join() } }

    @Test
    fun `note du widget - l'app le dit, et annuler rend la note d'avant sans perdre la saisie en cours`() {
        runBlocking { journal.saveDay(today, 74, "Écrit avant") }
        rateFromWidget(today, 20, 90)
        launch()
        waitFor("Note du widget")
        waitFor("Avant : 7,4")
        waitFor("9,0")
        assertEquals("ouvrir l'app ne valide pas", 1, app.quickNotes.notes.value.size)

        slide("Travail", 55)
        waitFor("Changements non enregistrés")
        press("Annuler")
        waitForStored(today) { it.globalScore == 74 && it.reason == "Écrit avant" }
        waitGone("Note du widget")
        waitFor("Changements non enregistrés")
        waitFor("5,5")
    }

    @Test
    fun `note du widget - enregistrer une categorie la laisse annulable, choisir une note la rend normale`() {
        rateFromWidget(today, 90)
        launch()
        waitFor("Note du widget")
        slide("Travail", 55)
        press("Enregistrer les changements")
        waitUntilIdle { runBlocking { journal.observeRecord(today).first() }?.scores?.size == 1 }
        waitGone("Changements non enregistrés")
        assertEquals(1, app.quickNotes.notes.value.size)

        slide("Note globale du jour", 60)
        press("Enregistrer les changements")
        waitForStored(today) { it.globalScore == 60 }
        waitGone("Note du widget")
        waitUntilIdle { app.quickNotes.notes.value.isEmpty() }
    }

    @Test
    fun `note du widget - annulable le lendemain en relisant la veille`() {
        runBlocking { journal.saveDay(yesterday, null, null, mapOf(1L to 40)) }
        app.quickNotes.record(QuickNote(yesterday, written = 60, previous = null, existed = true))
        launch(Destination.Read(yesterday))
        waitFor("Mardi 15 septembre")
        waitFor("Note du widget")
        press("Annuler")
        waitForStored(yesterday) { it.globalScore == null }
        waitGone("Note du widget")
        waitFor("4,0")
    }

    @Test
    fun `note du widget - valider la garde telle quelle`() {
        runBlocking { journal.saveDay(today, 74, null) }
        rateFromWidget(today, 90)
        launch()
        waitFor("Avant : 7,4")
        press("Valider")
        waitGone("Note du widget")
        assertEquals(90, stored(today)!!.globalScore)
    }

    @Test
    fun `la barre remplace une note en cours dans l'app, puis annuler se voit aussi`() {
        runBlocking { journal.saveDay(today, 74, "Écrit avant") }
        launch()
        waitFor("7,4")
        slide("Note globale du jour", 20)
        waitFor("2,0")
        rateFromWidget(today, 50)
        waitFor("5,0")
        waitFor("Avant : 7,4")
        waitGone("Changements non enregistrés")
        slide("Note globale du jour", 10)
        waitFor("1,0")
        runBlocking { app.widgets.undoQuickRate(today).join() }
        waitFor("7,4")
        waitGone("Note du widget")
        waitGone("Changements non enregistrés")
        assertEquals(74, stored(today)!!.globalScore)
    }
}
