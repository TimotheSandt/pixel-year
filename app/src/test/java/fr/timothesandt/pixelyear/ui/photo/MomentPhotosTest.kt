package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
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
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.photo.FakeVideos
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.photo.PhotoLibrary
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.day.Edit
import fr.timothesandt.pixelyear.ui.day.EntryDraft
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.day.HandedMoment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import java.time.LocalTime
import java.time.ZoneId

/** Photos et vidéos rangées dans un moment : visibles dans le moment et dans sa journée. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class MomentPhotosTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<MainActivity>

    private val library = object : PhotoLibrary {
        var photos = listOf<LibraryPhoto>()
        override fun access() = PhotoAccess.FULL
        override fun videoAccess() = PhotoAccess.FULL
        override fun showsPlaces() = true
        override suspend fun between(from: Instant, to: Instant) = photos.filter { it.moment >= from && it.moment < to }
        override suspend fun thumbnail(address: String, side: Int): Bitmap = createBitmap(20, 20)
    }

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.photoLibrary = library
        app.videoReader = FakeVideos
        // Robolectric annonce sinon un téléphone plein.
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        library.photos = listOf(photo("a.jpg", 9), photo("b.jpg", 14))
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun photo(name: String, hour: Int): LibraryPhoto {
        val file = File(app.cacheDir, name)
        file.outputStream().use { createBitmap(40, 30).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val taken = today.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()
        return LibraryPhoto("file://${file.path}", taken, taken)
    }

    private fun stored() = runBlocking { app.database.photoDao().all() }
    private fun moments() = runBlocking { app.database.journalDao().observeRecord(today).first() }?.moments.orEmpty().map { it.moment }
    private fun saveMoment(hour: Int, reason: String) =
        runBlocking { app.database.journalDao().saveMoment(MomentEntity(date = today, time = LocalTime.of(hour, 30), globalScore = 60, reason = reason)) }

    private fun add(moment: Long?, vararg names: String) = runBlocking {
        app.photos.add(today, names.map { photo(it, 9).address }, moment)
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun waitFor(text: String) = waitUntilIdle { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitForDescription(text: String) = waitUntilIdle { compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun launch(destination: Destination? = null) {
        scenario = if (destination == null) ActivityScenario.launch(MainActivity::class.java) else ActivityScenario.launch(shadowOf(destination.pendingIntent(app)).savedIntent)
    }

    /** Sans geste : un bouton peut être sous la barre du bas, ou dans une rangée qui défile. */
    private fun press(text: String) {
        waitUntilIdle { compose.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().size == 1 }
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun pressDescribed(description: String) {
        waitForDescription(description)
        compose.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun pressInDialog(text: String) {
        waitUntilIdle { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(text, substring = true) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
    }

    private fun back() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private fun choosePhoto(time: String) {
        pressDescribed("Photo du 16 septembre, $time")
        press("Ajouter 1 photo")
    }

    @Test
    fun `ajouter depuis un moment enregistre - la photo est dans le moment et dans la journee`() {
        val moment = saveMoment(14, "Parc")
        launch()
        waitFor("Parc")
        press("Parc")
        waitFor("Modifier le moment")
        press("Ajouter")
        choosePhoto("14:00")
        waitForDescription("Photo 1 sur 1")
        waitFor("Modifier le moment")
        assertEquals(listOf(today to moment), stored().map { it.date to it.momentId })
        back()
        // Dans la journée, la photo dit à quel moment elle appartient.
        waitForDescription("Photo 1 sur 1, moment de 14:30, noté 6,0")
        waitForDescription("1 photo")
    }

    @Test
    fun `ajouter depuis un moment nouveau - il s'enregistre une fois, et Retour y revient`() {
        launch()
        press("Noter un moment")
        waitFor("Note d’abord le moment")
        compose.onNode(hasText("Ajouter des photos ou des vidéos") and hasClickAction()).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Note du moment").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(70f) }
        waitFor("Le moment s’enregistre d’abord.")
        compose.onNode(hasText("Ajouter des photos ou des vidéos") and hasClickAction()).assertIsEnabled()
        press("Ajouter des photos ou des vidéos")
        waitFor("Ce jour-là")
        assertEquals(listOf(70), moments().map { it.globalScore })
        // Retour sans rien choisir : le moment enregistré, puis la journée.
        back()
        waitFor("Modifier le moment")
        press("Ajouter")
        choosePhoto("09:00")
        waitForDescription("Photo 1 sur 1")
        back()
        waitFor("1 moment noté")
        waitForDescription("Photo 1 sur 1, moment de 20:00, noté 7,0")
        assertEquals(1, moments().size)
        assertEquals(listOf<Long?>(moments().single().id), stored().map { it.momentId })
    }

    @Test
    fun `un moment commence dans la petite fenetre du widget recoit des photos dans l'app`() {
        runBlocking { app.widgets.quickRate(today, 30).join() }
        app.handedDraft = HandedDraft(today, EntryDraft(global = Edit(30), reason = "Midi"), HandedMoment(LocalTime.of(12, 30)))
        launch(Destination.Rate(today))
        waitFor("Nouveau moment")
        waitFor("Midi")
        press("Ajouter des photos ou des vidéos")
        choosePhoto("09:00")
        waitFor("Modifier le moment")
        waitForDescription("Photo 1 sur 1")
        val moment = moments().single()
        assertEquals(LocalTime.of(12, 30) to 30, moment.time to moment.globalScore)
        assertNull("la note des cases est passée au moment", runBlocking { app.database.journalDao().findDay(today) }!!.globalScore)
        assertEquals(listOf<Long?>(moment.id), stored().map { it.momentId })
        back()
        waitFor("1 moment noté")
    }

    @Test
    fun `ranger une photo dans un moment, puis la rendre a la journee`() {
        val moment = saveMoment(14, "Parc")
        add(null, "a.jpg")
        launch()
        pressDescribed("Photo 1 sur 1")
        waitFor("Dans la journée")
        press("Ranger")
        compose.onNode(hasText("La journée seulement")).assertIsSelected()
        pressInDialog("14:30 · Parc")
        waitFor("Dans le moment de 14:30, et dans la journée")
        assertEquals(listOf<Long?>(moment), stored().map { it.momentId })
        press("Ranger")
        pressInDialog("La journée seulement")
        waitUntilIdle { stored().single().momentId == null }
        waitFor("Dans la journée")
        back()
        waitForDescription("Photo 1 sur 1")
    }

    @Test
    fun `ranger plusieurs photos d'un coup, dans un sens et dans l'autre`() {
        val moment = saveMoment(14, "Parc")
        add(null, "a.jpg", "b.jpg", "c.jpg")
        launch()
        press("Tout voir")
        waitForDescription("Photo 3 sur 3")
        compose.onNodeWithContentDescription("Photo 1 sur 3").performSemanticsAction(SemanticsActions.OnLongClick)
        press("Tout sélectionner")
        press("Ranger")
        pressInDialog("14:30 · Parc")
        waitForDescription("Photo 3 sur 3, moment de 14:30, noté 6,0")
        assertEquals(List(3) { moment }, stored().map { it.momentId })
        back()
        waitFor("Parc")
        // Depuis le moment : tout en sortir ferme la grille, devenue vide.
        press("Parc")
        waitFor("Modifier le moment")
        press("Tout voir")
        waitForDescription("Photo 1 sur 3")
        compose.onNodeWithContentDescription("Photo 1 sur 3").performSemanticsAction(SemanticsActions.OnLongClick)
        press("Tout sélectionner")
        press("Ranger")
        pressInDialog("La journée seulement")
        waitUntilIdle { stored().all { it.momentId == null } }
        waitFor("Modifier le moment")
        assertEquals(3, stored().size)
    }

    @Test
    fun `supprimer le moment garde ses photos dans la journee, et le dit`() {
        add(saveMoment(14, "Parc"), "a.jpg")
        launch()
        waitFor("Parc")
        press("Parc")
        waitForDescription("Photo 1 sur 1")
        press("Supprimer")
        waitFor("Ses photos et vidéos restent dans la journée.")
        pressInDialog("Supprimer")
        waitForDescription("Photo 1 sur 1")
        waitUntilIdle { moments().isEmpty() }
        assertEquals(listOf<Long?>(null), stored().map { it.momentId })
    }

    @Test
    fun `supprimer la photo depuis le moment previent qu'elle quitte aussi la journee`() {
        add(saveMoment(14, "Parc"), "a.jpg")
        launch()
        waitFor("Parc")
        press("Parc")
        pressDescribed("Photo 1 sur 1")
        pressDescribed("Retirer la photo")
        waitFor("La copie de l’app quitte aussi la journée.")
        pressInDialog("Retirer la photo")
        waitUntilIdle { stored().isEmpty() }
        waitFor("Modifier le moment")
        assertEquals(1, moments().size)
        assertTrue(File(app.filesDir, "photos").list().orEmpty().isEmpty())
    }

    private fun choose(filter: String) {
        press(filter)
        waitUntilIdle { compose.onAllNodes(hasText(filter) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun isShown(description: String) = compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `filtrer les photos de la journee par moment - la selection ne garde que ce qui se voit`() {
        val criterion = runBlocking { app.database.criterionDao().observeActive().first() }.first().id
        // Sans note globale : sa valeur est estimée d'après ses catégories.
        val estimated = runBlocking { app.database.journalDao().saveMoment(MomentEntity(date = today, time = LocalTime.of(9, 15)), mapOf(criterion to 40)) }
        val noted = saveMoment(14, "Parc")
        add(estimated, "a.jpg")
        add(noted, "b.jpg")
        launch()
        press("Tout voir")
        val first = "Photo 1 sur 2, moment de 09:15, estimé à 4,0"
        val second = "Photo 2 sur 2, moment de 14:30, noté 6,0"
        waitForDescription(first)
        waitForDescription(second)
        compose.onNodeWithContentDescription(first).performSemanticsAction(SemanticsActions.OnLongClick)
        press("Tout sélectionner")
        waitFor("2 photos")

        choose("14:30")
        waitFor("1 photo")
        assertTrue(!isShown(first) && isShown(second))
        choose("Tout")
        waitForDescription(first)
        waitFor("1 photo")

        choose("Journée")
        waitFor("Aucune photo ni vidéo ici.")
        waitFor("Maintiens une image")
        choose("09:15")
        // Vidé en rangeant sa photo ailleurs, puis ouvert à la bonne place.
        compose.onNodeWithContentDescription(first).performSemanticsAction(SemanticsActions.OnLongClick)
        press("Ranger")
        pressInDialog("La journée seulement")
        waitFor("Aucune photo ni vidéo ici.")
        assertEquals(listOf(null, noted), stored().map { it.momentId })
        choose("14:30")
        pressDescribed(second)
        waitFor("Dans le moment de 14:30, et dans la journée")
    }

    @Test
    fun `sans photo de moment, aucun filtre`() {
        saveMoment(14, "Parc")
        add(null, "a.jpg", "b.jpg")
        launch()
        press("Tout voir")
        waitFor("Maintiens une image")
        waitForDescription("Photo 2 sur 2")
        compose.onNode(hasText("Journée") and hasClickAction()).assertDoesNotExist()
    }
}
