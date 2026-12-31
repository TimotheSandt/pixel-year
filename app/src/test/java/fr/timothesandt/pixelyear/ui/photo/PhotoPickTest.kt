package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.photo.PhotoLibrary
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class PhotoPickTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<MainActivity>

    private val library = object : PhotoLibrary {
        var access = PhotoAccess.FULL
        var photos = listOf<LibraryPhoto>()
        var asked: Pair<Instant, Instant>? = null
        val searches = mutableListOf<Pair<Instant, Instant>>()
        override fun access() = access
        override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> {
            asked = from to to
            searches += from to to
            return photos.filter { it.moment >= from && it.moment < to }
        }
        override suspend fun thumbnail(address: String, side: Int): Bitmap = createBitmap(20, 20)
    }

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.photoLibrary = library
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun at(time: LocalDateTime) = time.atZone(ZoneId.systemDefault()).toInstant()

    private fun photo(name: String, time: LocalDateTime): LibraryPhoto {
        val file = File(app.cacheDir, name)
        file.outputStream().use { createBitmap(40, 30).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return LibraryPhoto("file://${file.path}", at(time), at(time))
    }

    private fun stored() = runBlocking { app.database.photoDao().all() }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForDescription(text: String) = waitUntilIdle {
        compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun openPick() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Mercredi 16 septembre")
        waitUntilIdle { compose.onAllNodes(hasText("Ajouter") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Ajouter") and hasClickAction()).performScrollTo().performClick()
        waitFor("Ajouter des photos")
    }

    @Test
    fun `celles du jour et des jours suivants, rien n'est ajoute sans choix`() {
        library.photos = listOf(photo("a.jpg", today.atTime(14, 5)), photo("b.jpg", today.plusDays(2).atTime(9, 0)))
        openPick()
        waitFor("Ce jour-là")
        waitFor("Les 7 jours suivants")
        assertEquals(at(today.atStartOfDay()) to at(today.plusDays(8).atStartOfDay()), library.asked)
        val first = compose.onNodeWithContentDescription("Photo du 16 septembre, 14:05")
        val second = compose.onNodeWithContentDescription("Photo du 18 septembre, 09:00")
        first.assertIsOff()
        compose.onNode(hasText("Ajouter 1 photo")).assertDoesNotExist()
        first.performClick()
        second.performClick()
        first.assertIsOn()
        assertTrue("rien avant de valider", stored().isEmpty())
        second.performClick()
        compose.onNode(hasText("Ajouter 1 photo") and hasClickAction()).performClick()
        waitUntilIdle { stored().size == 1 }
        waitForDescription("Photo 1 sur 1")
        assertEquals(today, stored().single().date)
    }

    @Test
    fun `une photo s'ouvre en grand et se retire apres confirmation`() {
        runBlocking { app.photos.add(today, listOf(photo("a.jpg", today.atTime(14, 5)).address)) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForDescription("Photo 1 sur 1")
        // La rangée défile à l'horizontale : performScrollTo ne la ferait pas venir à l'écran.
        compose.onNodeWithContentDescription("Photo 1 sur 1").performSemanticsAction(SemanticsActions.OnClick)
        waitForDescription("Retirer la photo")
        compose.onNodeWithContentDescription("Retirer la photo").performClick()
        waitFor("Retirer cette photo ?")
        assertEquals(1, stored().size)
        compose.onNode(hasText("Retirer la photo") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { stored().isEmpty() }
        waitFor("Pas encore notée")
    }

    @Test
    fun `acces refuse - l'explication et le selecteur d'Android restent`() {
        library.access = PhotoAccess.DENIED
        openPick()
        waitFor("Proposer mes photos")
        waitFor("Choisir une autre photo")
        assertEquals("rien n'est lu", null, library.asked)
        compose.onNode(hasText("Ce jour-là")).assertDoesNotExist()
    }

    @Test
    fun `acces partiel - dit, et modifiable`() {
        library.access = PhotoAccess.PARTIAL
        openPick()
        waitFor("Tu ne montres que certaines photos")
        waitFor("Changer")
        waitFor("Aucune photo de ce jour.")
    }

    @Test
    fun `un coeur sur les favoris, sans changer l'ordre ni gener le choix`() {
        library.photos = listOf(
            photo("a.jpg", today.atTime(9, 0)),
            photo("b.jpg", today.atTime(14, 5)).copy(favorite = true),
        )
        openPick()
        waitForDescription("Photo du 16 septembre, 14:05, favori")
        val plain = compose.onNodeWithContentDescription("Photo du 16 septembre, 09:00")
        val favorite = compose.onNodeWithContentDescription("Photo du 16 septembre, 14:05, favori")
        assertTrue(plain.fetchSemanticsNode().positionInRoot.x < favorite.fetchSemanticsNode().positionInRoot.x)
        favorite.performClick()
        favorite.assertIsOn()
        waitFor("Ajouter 1 photo")
    }

    private fun day(day: Int) = today.withDayOfMonth(day)
    private fun periods() = runBlocking { app.database.periodDao().all() }
    private fun copies() = File(app.filesDir, "photos").list().orEmpty().size

    /** Une période du 10 au 12 septembre, choisie sans le geste, déjà essayé ailleurs. */
    private fun openNewPeriod() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Mercredi 16 septembre")
        compose.onNode(hasText("Année") and hasClickAction()).performClick()
        waitForDescription("Année 2026 en pixels")
        listOf(
            "Noter plusieurs jours", "Commencer une semaine plus tôt", "Commencer un jour plus tard",
            "Finir un jour plus tôt", "Finir un jour plus tôt", "Finir un jour plus tôt", "Finir un jour plus tôt",
        ).forEach { name ->
            val actions = compose.onNodeWithContentDescription("Année 2026 en pixels", substring = true)
                .fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnUiThread { actions.single { it.label == name }.action() }
            compose.waitForIdle()
        }
        waitFor("10 au 12 septembre, 3 jours")
        compose.onNode(hasText("Noter ces jours") and hasClickAction()).performClick()
        waitFor("Photos")
    }

    private fun pressAdd() {
        waitUntilIdle { compose.onAllNodes(hasText("Ajouter") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Ajouter") and hasClickAction()).performScrollTo().performClick()
    }

    private fun choose(description: String) {
        waitForDescription(description)
        compose.onNodeWithContentDescription(description).performClick()
    }

    private fun prepare() {
        library.photos = listOf(
            photo("a.jpg", day(10).atTime(9, 0)), photo("b.jpg", day(12).atTime(10, 0)),
            photo("c.jpg", day(14).atTime(11, 0)), photo("d.jpg", day(9).atTime(12, 0)),
        )
        openNewPeriod()
        pressAdd()
        waitFor("Pendant ces jours")
        waitFor("Jeudi 10 septembre")
        waitFor("Samedi 12 septembre")
        waitFor("Les 7 jours suivants")
        compose.onNodeWithContentDescription("Photo du 9 septembre, 12:00").assertDoesNotExist()
        choose("Photo du 10 septembre, 09:00")
        choose("Photo du 14 septembre, 11:00")
        compose.onNode(hasText("Ajouter 2 photos") and hasClickAction()).performClick()
        waitForDescription("Photo 2 sur 2")
        assertEquals("rien n'est copié avant l'enregistrement", 0, copies())
    }

    @Test
    fun `les photos d'une nouvelle periode attendent l'enregistrement`() {
        prepare()
        waitFor("Donne une note ou un texte")
        compose.onNodeWithContentDescription("Que s’est-il passé ces jours-là ?").performScrollTo().performTextInput("Voyage")
        scenario.recreate()
        waitForDescription("Photo 1 sur 2")
        // En retirer une avant d'enregistrer.
        compose.onNodeWithContentDescription("Photo 1 sur 2").performSemanticsAction(SemanticsActions.OnClick)
        waitForDescription("Retirer la photo")
        compose.onNodeWithContentDescription("Retirer la photo").performClick()
        waitFor("Elle disparaît de cette période.")
        compose.onNode(hasText("Retirer la photo") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForDescription("Photo 1 sur 1")
        waitFor("Enregistrer la période")
        compose.onNode(hasText("Enregistrer la période") and hasClickAction()).performClick()
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(1, periods().single().photos.size)
        assertEquals(1, copies())
        assertTrue("pas sur les jours", stored().isEmpty())
    }

    @Test
    fun `abandonner une nouvelle periode n'ajoute rien`() {
        prepare()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForDescription("Année 2026 en pixels")
        assertEquals(0, copies())
        assertTrue(periods().isEmpty())
    }

    @Test
    fun `une photo choisie puis effacee du telephone est annoncee, sans rien enregistrer`() {
        prepare()
        compose.onNodeWithContentDescription("Que s’est-il passé ces jours-là ?").performScrollTo().performTextInput("Voyage")
        File(app.cacheDir, "a.jpg").delete()
        waitFor("Enregistrer la période")
        compose.onNode(hasText("Enregistrer la période") and hasClickAction()).performClick()
        waitFor("1 photo choisie ne se lit plus")
        assertTrue(periods().isEmpty() && copies() == 0)
        compose.onNode(hasText("Enregistrer la période") and hasClickAction()).performClick()
        waitUntilIdle { periods().isNotEmpty() }
        assertEquals(1, periods().single().photos.size)
    }

    @Test
    fun `les photos d'une periode se voient sur sa carte et a part dans un jour, et partent avec elle`() {
        val period = PeriodEntity(start = day(14), end = day(16), score = 60, text = "Voyage")
        runBlocking {
            val files = (1..6).map { photo("$it.jpg", day(14).atTime(it, 0)).address }
            app.photos.savePeriod(period, emptyMap(), files)
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Photos de la période")
        compose.onNodeWithContentDescription("Photo 1 sur 6").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("14 au 16 septembre")
        waitForDescription("Retirer la photo")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Photos de la période")
        compose.onNode(hasText("Année") and hasClickAction()).performClick()
        waitForDescription("6 photos")
        waitFor("Modifier")
        compose.onNode(hasText("Modifier") and hasClickAction()).performScrollTo().performClick()
        waitForDescription("Supprimer la période")
        waitForDescription("Photo 1 sur 6")
        compose.onNodeWithContentDescription("Supprimer la période").performClick()
        waitFor("6 photos ajoutées seront effacées")
        compose.onNode(hasText("Supprimer la période") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { periods().isEmpty() && copies() == 0 }
    }

    @Test
    fun `une longue periode se cherche en plusieurs fois`() {
        library.photos = listOf(photo("a.jpg", day(10).atTime(9, 0)))
        runBlocking { app.photos.savePeriod(PeriodEntity(start = day(10).minusYears(1), end = day(16), text = "Études"), emptyMap(), emptyList()) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Études")
        compose.onNode(hasText("Études") and hasClickAction()).performScrollTo().performClick()
        waitForDescription("Supprimer la période")
        pressAdd()
        choose("Photo du 10 septembre, 09:00")
        waitFor("Les 7 jours suivants")
        assertTrue(library.searches.size >= 12)
        compose.onNode(hasText("Ajouter 1 photo") and hasClickAction()).performClick()
        waitUntilIdle { periods().single().photos.size == 1 }
        assertEquals("enregistrée tout de suite", 1, copies())
    }
}
