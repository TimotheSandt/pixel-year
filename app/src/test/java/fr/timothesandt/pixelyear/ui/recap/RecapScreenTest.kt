package fr.timothesandt.pixelyear.ui.recap

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.fullLabel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class RecapScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val journal get() = app.database.journalDao()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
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
    private fun isNamed(name: String) = compose.onAllNodes(hasContentDescription(name, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun waitNamed(name: String) = waitUntilIdle { isNamed(name) }

    /** L'écran vient de charger : un vrai toucher pourrait tomber à côté. */
    private fun press(text: String) = compose.onNode(hasText(text, substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    private fun pressNamed(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)

    private fun openRecap() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir le récap")
        press("Voir le récap")
        waitFor("Récap 2026")
    }

    private fun isTab(label: String) = compose.onAllNodes(hasText(label) and isTab).fetchSemanticsNodes().isNotEmpty()

    /** Ouvre la partie [label] par son onglet, et attend son titre. */
    private fun goTo(label: String, title: String) {
        compose.onNode(hasText(label) and isTab).performSemanticsAction(SemanticsActions.OnClick)
        waitUntilIdle { compose.onAllNodes(hasText(label) and isTab and isSelected()).fetchSemanticsNodes().isNotEmpty() && isShown(title) }
    }

    /** Une ligne du récap se lit d'un seul bloc : elle se trouve par ce qu'elle dit. */
    private fun pressRow(says: String) = compose.onAllNodes(hasContentDescription(says, substring = true) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)

    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Une ligne et son fichier, comme après un vrai ajout. */
    private fun file(number: Int, extension: String = "jpg"): String {
        val name = "00000000-0000-0000-0000-%012d.$extension".format(number)
        val file = File(app.filesDir, "photos/$name")
        file.parentFile?.mkdirs()
        file.outputStream().use { createBitmap(20, 20).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return name
    }

    /** De quoi remplir toutes les parties, sauf les lieux. */
    private fun fullYear() = runBlocking {
        val work = app.database.criterionDao().add("Projet")
        for (day in 0L..19L) {
            journal.saveDay(today.minusDays(60 + day), if (day % 3 == 0L) 80 else 40, null, mapOf(work to 50))
            if (day % 3 == 0L) app.database.tagDao().addToDay(today.minusDays(60 + day), "Sport")
            journal.saveDay(today.minusDays(20 + day), 60, null)
        }
        journal.saveDay(today.minusDays(1), 97, "Le grand jour")
        app.database.photoDao().add(PhotoEntity(date = today.minusDays(1), file = file(1)))
        // Cette journée n'a que sa vidéo.
        app.database.photoDao().add(PhotoEntity(date = today.minusDays(2), file = file(2, "mp4"), duration = 65_000))
        val stage = app.database.periodDao().save(
            PeriodEntity(start = LocalDate.of(2025, 12, 29), end = LocalDate.of(2026, 1, 2), text = "Stage à la montagne", manuallyMemorable = true),
        )
        app.database.periodDao().insertPhotos(listOf(PeriodPhotoEntity(periodId = stage, file = file(3))))
    }

    @Test
    fun `rien d'enregistre - pas de recap`() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir les tags")
        assertEquals(false, isShown("Voir le récap"))
    }

    @Test
    fun `un texte sans note - le recap dit ce qui manque`() {
        runBlocking { journal.saveDay(today, null, "Rien à dire") }
        openRecap()
        waitFor("Il faut au moins une journée notée.")
        assertEquals(false, isTab("L’année"))
    }

    @Test
    fun `un seul jour - une page, sans rien comparer`() {
        runBlocking { journal.saveDay(today, 62, null) }
        openRecap()
        waitFor("1 jour compté sur 259.")
        waitFor("Année en cours, comptée jusqu’au 16 septembre.")
        assertEquals(false, isTab("L’année"))
        assertEquals(false, isNamed("La meilleure journée"))
        pressNamed("Retour")
        waitFor("Voir le récap")
    }

    @Test
    fun `chaque partie a son onglet, et se parcourt aussi au doigt`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés sur 259.")
        assertEquals(listOf("L’année", "Tags", "Rythme", "Catégories", "Marquants", "Images"), compose.onAllNodes(isTab).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text })
        compose.onRoot().performTouchInput { swipeLeft() }
        waitFor("Les plus présents")
        waitNamed("Sport, 7 jours. juin")
        waitNamed("8,0 sur 7 jours avec, 5,3 sur 34 jours sans")
        waitFor("Ce sont des coïncidences")
        goTo("Rythme", "Mois par mois")
        waitNamed("Septembre, ")
        goTo("Catégories", "Tes catégories")
        waitNamed("Stable, de 5,0 à 5,0")
        goTo("Marquants", "Ce qui t’a marqué")
        waitFor("29 décembre 2025 au 2 janvier 2026")
        goTo("Images", "En images")
        waitNamed("Photo, 1er janvier")
    }

    @Test
    fun `un tag s'ouvre sur son portrait, puis une journee, et on revient au meme endroit`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        goTo("Tags", "Les plus présents")
        pressRow("Sport, 7 jours")
        waitFor("Dans ton année")
        waitNamed("Note de la journée, + 2,7 points")
        waitFor("7 jours · 8,0 de moyenne")
        val day = today.minusDays(60)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(day.fullLabel()))
        press(day.fullLabel())
        waitNamed("Modifier cette journée")
        pressNamed("Retour")
        waitFor(day.fullLabel())
        pressNamed("Retour")
        waitFor("Les plus présents")
        compose.onNode(hasText("Tags") and isTab).assertIsSelected()
        pressNamed("Retour")
        waitFor("Voir le récap")
    }

    @Test
    fun `le portrait mene au tag de toutes les annees, et s'efface si le tag disparait`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        goTo("Tags", "Les plus présents")
        pressRow("Sport, 7 jours")
        waitFor("Toutes années confondues")
        press("Toutes années confondues")
        waitNamed("Renommer le tag")
        runBlocking { app.database.tagDao().run { deleteForever(observeAll().first().single().id) } }
        // Ni le tag ni sa partie n'existent plus : le récap revient à une partie qui existe.
        waitFor("Récap 2026")
        waitUntilIdle { !isTab("Tags") && isTab("Rythme") }
    }

    @Test
    fun `un mois et un niveau ouvrent leurs journees`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        pressRow("Exceptionnelle, 9,0 à 10,0, 1 jour")
        waitFor("« Le grand jour »")
        waitFor("1 jour · 9,7 de moyenne")
        pressNamed("Retour")
        waitFor("41 jours comptés")
        goTo("Rythme", "Mois par mois")
        pressRow("Août, ")
        waitFor("20 jours · 6,0 de moyenne")
    }

    @Test
    fun `une journee ouverte ramene a la meme partie, meme si une autre a disparu`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        goTo("Marquants", "Ce qui t’a marqué")
        waitFor("Le grand jour")
        press("Le grand jour")
        waitNamed("Modifier cette journée")
        // La partie des tags n'a plus de quoi exister.
        runBlocking { app.database.tagDao().run { deleteForever(observeAll().first().single().id) } }
        pressNamed("Retour")
        waitFor("Ce qui t’a marqué")
        waitUntilIdle { !isTab("Tags") }
        compose.onNode(hasText("Marquants") and isTab).assertIsSelected()
        press("Stage à la montagne")
        waitFor("Modifier la période")
    }

    @Test
    fun `une photo ouvre sa journee, a noter si elle ne l'est pas, ou sa periode`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        goTo("Images", "En images")
        waitNamed("Vidéo, 14 septembre")
        pressNamed("Vidéo, 14 septembre")
        waitNamed("Pourquoi cette note ?")
        pressNamed("Retour")
        waitNamed("Photo, 15 septembre")
        pressNamed("Photo, 15 septembre")
        waitNamed("Modifier cette journée")
        pressNamed("Retour")
        waitNamed("Photo, 1er janvier")
        pressNamed("Photo, 1er janvier")
        waitFor("Stage à la montagne")
    }

    @Test
    fun `les images d'un tag se montrent seules`() {
        fullYear()
        runBlocking {
            app.database.photoDao().add(List(3) { PhotoEntity(date = today.minusDays(60), file = file(10 + it)) })
        }
        openRecap()
        waitFor("41 jours comptés")
        goTo("Images", "En images")
        waitNamed("Photo, 15 septembre")
        press("Sport, 3")
        waitUntilIdle { !isNamed("Photo, 15 septembre") }
        assertEquals(3, compose.onAllNodes(hasContentDescription("Photo, 18 juillet")).fetchSemanticsNodes().size)
        press("Voir ce tag")
        waitFor("Ses images")
    }

    @Test
    fun `deux villes ont leur partie`() {
        runBlocking {
            for (day in 1L..12L) {
                journal.saveDay(today.minusDays(day), 60, null)
                // Lisbonne, puis Tokyo.
                app.database.placeDao().set(PlaceTarget(today.minusDays(day), null), if (day < 6) Place(38.7223, -9.1393) else Place(35.6895, 139.6917), PlaceSource.MANUAL)
            }
        }
        openRecap()
        waitUntilIdle { isTab("Lieux") }
        goTo("Lieux", "Tes endroits")
        waitNamed("Lisbonne, 5 jours notés, 6,0 de moyenne")
        pressRow("Lisbonne")
        waitFor("Près de Lisbonne")
    }

    @Test
    fun `le 1er janvier avant la fin de la journee, c'est encore l'annee d'avant`() {
        app.settings.save(app.settings.settings.value.copy(dayEnd = DayEnd(4)))
        app.now = { LocalDateTime.of(2027, 1, 1, 1, 0) }
        runBlocking { journal.saveDay(LocalDate.of(2026, 12, 31), 70, null) }
        openRecap()
        waitFor("Année en cours, comptée jusqu’au 31 décembre.")
        waitFor("1 jour compté sur 365.")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night")
    fun `texte a 180 pour cent, petit ecran sombre - toutes les parties se parcourent`() {
        RuntimeEnvironment.setFontScale(1.8f)
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        listOf("Tags" to "Les plus présents", "Rythme" to "Mois par mois", "Catégories" to "Tes catégories", "Marquants" to "Ce qui t’a marqué", "Images" to "En images").forEach { (label, title) -> goTo(label, title) }
        goTo("Tags", "Les plus présents")
        pressRow("Sport, 7 jours")
        waitFor("Dans ton année")
    }
}
