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
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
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
        override fun access() = access
        override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> {
            asked = from to to
            return photos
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
        compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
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
}
