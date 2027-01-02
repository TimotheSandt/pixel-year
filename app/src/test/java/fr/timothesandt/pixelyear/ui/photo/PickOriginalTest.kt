package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MediaSearchEntity
import fr.timothesandt.pixelyear.data.SearchReason
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.photo.FakeVideos
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.photo.PhotoLibrary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class PickOriginalTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<MainActivity>

    private val library = object : PhotoLibrary {
        var access = PhotoAccess.FULL
        val photos = mutableListOf<LibraryPhoto>()
        override fun access() = access
        override fun videoAccess() = access
        override fun showsPlaces() = true
        override suspend fun between(from: Instant, to: Instant) = photos.filter { it.moment >= from && it.moment < to }
        override suspend fun thumbnail(address: String, side: Int): Bitmap = createBitmap(20, 20)
    }

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.photoLibrary = library
        app.videoReader = FakeVideos
        app.photoCompleter.markOffered()
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun photo(name: String, time: LocalDateTime, color: Int, model: String): LibraryPhoto {
        val file = File(app.cacheDir, name)
        val image = createBitmap(40, 30).apply { eraseColor(color) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).run {
            setAttribute(ExifInterface.TAG_MODEL, model)
            saveAttributes()
        }
        val moment = time.atZone(ZoneId.systemDefault()).toInstant()
        return LibraryPhoto("file://${file.path}", moment, moment)
    }

    /** Deux anciennes photos, sur deux jours, déjà cherchées en vain. */
    private fun twoNotFound(reason: SearchReason? = SearchReason.NO_SAME_SHAPE) = runBlocking {
        app.photos.add(today, listOf(photo("x.jpg", today.atTime(9, 0), Color.RED, "Perdu").address))
        app.photos.add(today.minusDays(3), listOf(photo("y.jpg", today.atTime(9, 0), Color.BLUE, "Perdu").address))
        app.database.openHelper.writableDatabase.run {
            execSQL("DELETE FROM media_info")
            execSQL("UPDATE photos SET to_complete = 1")
        }
        stored().forEach { app.database.mediaSearchDao().put(MediaSearchEntity(it.file, SearchState.NOT_FOUND, reason = reason)) }
    }

    private fun stored() = runBlocking { app.database.photoDao().all() }.reversed()
    /** Celle d'aujourd'hui d'abord, comme dans la liste. */
    private fun cameras() = runBlocking { stored().map { app.database.mediaInfoDao().find(it.file)?.camera } }
    private fun states() = runBlocking { app.photoCompleter.remaining.first() }.map { it.state }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitFor(text: String) = waitFor(hasText(text, substring = true))

    /** Le premier, même hors de l'écran : les images qui arrivent peuvent déplacer la page sous un vrai toucher. */
    private fun press(matcher: SemanticsMatcher) {
        waitFor(matcher and hasClickAction())
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun press(text: String) = press(hasText(text))

    private fun openList() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        press(hasText("Compléter mes anciennes photos", substring = true))
    }

    @Test
    fun `l'une apres l'autre, depuis la liste, puis annuler`() {
        twoNotFound()
        library.photos += photo("vrai.jpg", today.atTime(14, 5), Color.RED, "Original")
        library.photos += photo("loin.jpg", today.minusYears(2).atTime(8, 0), Color.BLUE, "Ancien")
        openList()
        waitFor("2 photos introuvables")
        waitFor("Aucune photo n’a la même forme")
        press("Choisir l’original")
        press(hasContentDescription("Photo du 16 septembre", substring = true))
        press("C’est l’original")
        // La suivante s'ouvre d'elle-même.
        waitFor("Informations reprises.")
        waitFor("Dans l’app, 13 septembre 2026")
        assertEquals(listOf("Original", null), cameras())
        press(hasContentDescription("Photo du 16 septembre 2024", substring = true) or hasContentDescription("14:05", substring = true) or hasContentDescription("08:00", substring = true))
        waitFor("Comparer")
        press("En choisir une autre")
        press("Annuler")
        compose.waitUntil(10_000) { cameras() == listOf(null, null) }
        assertEquals(listOf(SearchState.NOT_FOUND, SearchState.NOT_FOUND), states())
    }

    @Test
    fun `apres le dernier choix, avec ou sans l'image, l'ecran se ferme`() {
        twoNotFound()
        library.photos += photo("vrai.jpg", today.atTime(14, 5), Color.RED, "Original")
        openList()
        press("Choisir l’original")
        press(hasContentDescription("Photo du 16 septembre", substring = true))
        press("C’est l’original")
        waitFor("Dans l’app, 13 septembre 2026")
        press(hasContentDescription("Photo du 16 septembre", substring = true))
        waitFor("Comparer")
        compose.onNode(isToggleable()).performSemanticsAction(SemanticsActions.OnClick)
        press("C’est l’original")
        waitFor("Tout est complété.")
        assertEquals(listOf("Original", "Original"), cameras())
    }

    @Test
    fun `une image differente previent, mais se choisit, image comprise`() {
        twoNotFound()
        library.photos += photo("autre.jpg", today.atTime(14, 5), Color.GREEN, "Autre")
        openList()
        press("Choisir l’original")
        press(hasContentDescription("Photo du 16 septembre", substring = true))
        waitFor("Ces deux images semblent différentes")
        compose.onNode(isToggleable()).performSemanticsAction(SemanticsActions.OnClick)
        val before = stored().first().file
        press("C’est l’original")
        compose.waitUntil(10_000) { cameras().first() == "Autre" }
        assertNotEquals(before, stored().first().file)
    }

    @Test
    fun `laisser comme ca, l'entree reste dans les reglages`() {
        twoNotFound()
        openList()
        press("Laisser comme ça")
        compose.waitUntil(10_000) { states().count { it == SearchState.IGNORED } == 1 }
        waitFor("1 photo introuvable")
        press("Laisser comme ça")
        waitFor("Laissées comme ça")
        press(hasContentDescription("Retour"))
        waitFor("2 laissées sans leurs informations")
    }

    @Test
    fun `celles de la version precedente sont recherchees des l'ouverture`() {
        twoNotFound(reason = null)
        library.photos += photo("vrai.jpg", today.atTime(14, 5), Color.RED, "Original")
        openList()
        compose.waitUntil(10_000) { runBlocking { app.photoCompleter.remaining.first() }.none { it.state == SearchState.NOT_FOUND && it.reason == null } }
        waitFor("introuvable")
    }

    @Test
    fun `depuis la photo ouverte`() {
        twoNotFound()
        library.photos += photo("vrai.jpg", today.atTime(14, 5), Color.RED, "Original")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        press(hasContentDescription("Photo 1 sur 1", substring = true))
        waitFor("Infos non conservées")
        press("Choisir l’original")
        press(hasContentDescription("Photo du 16 septembre", substring = true))
        press("C’est l’original")
        waitFor("Informations reprises.")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Infos non conservées")).fetchSemanticsNodes().isEmpty() }
        assertEquals("Original", cameras().first())
    }

    @Test
    fun `sans acces, le selecteur d'Android reste possible`() {
        twoNotFound()
        library.access = PhotoAccess.DENIED
        openList()
        press("Choisir l’original")
        waitFor("qui cache toujours le lieu")
        waitFor("Ouvrir le sélecteur d’Android")
        waitFor(hasText("Autoriser") and hasClickAction())
    }

    @Test
    fun `la grille s'ouvre sur le jour, ou sur le plus proche avant lui`() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        val one = photo("x.jpg", today.atTime(9, 0), Color.RED, "")
        val days = listOf(today to listOf(one, one), today.minusDays(5) to listOf(one))
        assertEquals(0, positionOf(days, today))
        assertEquals(3, positionOf(days, today.minusDays(2)))
        assertEquals("plus ancien que tout : la fin", 4, positionOf(days, today.minusDays(9)))
    }
}
