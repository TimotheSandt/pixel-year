package fr.timothesandt.pixelyear.ui.recap

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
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
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.ui.Destination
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

    /** Avance jusqu'à la page [title], par le bouton. */
    private fun goTo(title: String) {
        repeat(6) {
            if (isNamed(": $title")) return
            val before = position()
            pressNamed("Page suivante")
            waitUntilIdle { position() != before }
        }
        waitNamed(": $title")
    }

    private fun position() = compose.onNode(hasContentDescription("Page ", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** Une ligne et son fichier, comme après un vrai ajout. */
    private fun file(number: Int, extension: String = "jpg"): String {
        val name = "00000000-0000-0000-0000-%012d.$extension".format(number)
        val file = File(app.filesDir, "photos/$name")
        file.parentFile?.mkdirs()
        file.outputStream().use { createBitmap(20, 20).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return name
    }

    /** De quoi remplir les six pages. */
    private fun fullYear() = runBlocking {
        val work = app.database.criterionDao().add("Projet")
        for (day in 0L..19L) {
            journal.saveDay(today.minusDays(60 + day), if (day < 6) 80 else 40, null, mapOf(work to 50))
            if (day < 6) app.database.tagDao().addToDay(today.minusDays(60 + day), "Sport")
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
        assertEquals(false, isNamed("Page suivante"))
    }

    @Test
    fun `un seul jour - une page, sans rien comparer`() {
        runBlocking { journal.saveDay(today, 62, null) }
        openRecap()
        waitFor("1 jour compté sur 259.")
        waitFor("Année en cours, comptée jusqu’au 16 septembre.")
        assertEquals(false, isNamed("Page suivante"))
        assertEquals(false, isShown("La meilleure journée"))
        pressNamed("Retour")
        waitFor("Voir le récap")
    }

    @Test
    fun `les six pages, au bouton et au doigt`() {
        fullYear()
        openRecap()
        waitNamed("Page 1 sur 6 : Ta moyenne")
        waitFor("41 jours comptés sur 259.")
        compose.onNodeWithContentDescription("Page précédente").assertIsNotEnabled()
        compose.onRoot().performTouchInput { swipeLeft() }
        waitNamed("Page 2 sur 6 : Mois par mois")
        waitFor("41 jours comptés.")
        waitNamed("janvier, pas noté")
        goTo("Tes catégories")
        waitFor("Stable : 5,0, puis 5,0")
        goTo("Tes tags et tes notes")
        waitFor("6 jours : 8,0 en moyenne")
        waitFor("C’est une coïncidence")
        goTo("Ce qui t’a marqué")
        waitFor("29 décembre 2025 au 2 janvier 2026")
        goTo("En images")
        waitNamed("Photo, 1er janvier")
        compose.onNodeWithContentDescription("Page suivante").assertIsNotEnabled()
        pressNamed("Page précédente")
        waitNamed("Page 5 sur 6")
    }

    @Test
    fun `une journee ouverte ramene a la meme page, meme si une autre a disparu`() {
        fullYear()
        openRecap()
        waitNamed("Page 1 sur 6")
        goTo("Ce qui t’a marqué")
        waitFor("Le grand jour")
        press("Le grand jour")
        waitNamed("Modifier cette journée")
        // La page des tags n'a plus de quoi exister.
        runBlocking { app.database.tagDao().run { deleteForever(observeAll().first().single().id) } }
        pressNamed("Retour")
        waitNamed("Page 4 sur 5 : Ce qui t’a marqué")
        press("Stage à la montagne")
        waitFor("Modifier la période")
    }

    @Test
    fun `une photo ouvre sa journee, a noter si elle ne l'est pas, ou sa periode`() {
        fullYear()
        openRecap()
        waitNamed("Page 1 sur 6")
        goTo("En images")
        waitNamed("Vidéo, 14 septembre")
        pressNamed("Vidéo, 14 septembre")
        waitNamed("Pourquoi cette note ?")
        pressNamed("Retour")
        waitNamed("Page 6 sur 6")
        pressNamed("Photo, 15 septembre")
        waitNamed("Modifier cette journée")
        pressNamed("Retour")
        waitNamed("Page 6 sur 6")
        pressNamed("Photo, 1er janvier")
        waitFor("Stage à la montagne")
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
    fun `texte a 180 pour cent, petit ecran sombre - toutes les pages se parcourent`() {
        RuntimeEnvironment.setFontScale(1.8f)
        fullYear()
        openRecap()
        waitNamed("Page 1 sur 6")
        listOf("Mois par mois", "Tes catégories", "Tes tags et tes notes", "Ce qui t’a marqué", "En images").forEach(::goTo)
        waitNamed("Page 6 sur 6")
    }
}
