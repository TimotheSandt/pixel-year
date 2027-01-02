package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.photo.FakeVideos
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
import org.robolectric.shadows.ShadowStatFs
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
        var videos: PhotoAccess? = null
        override fun access() = access
        var places = true
        override fun showsPlaces() = places
        override fun videoAccess() = videos ?: access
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
        app.videoReader = FakeVideos
        // Robolectric annonce sinon un téléphone plein.
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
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
        // L'écran vient de charger : un premier toucher peut se perdre.
        waitUntilIdle {
            fun isOpen() = compose.onAllNodes(hasText("Ajouter des photos ou des vidéos", substring = true)).fetchSemanticsNodes().isNotEmpty()
            val add = compose.onAllNodes(hasText("Ajouter") and hasClickAction())
            if (!isOpen() && add.fetchSemanticsNodes().size == 1) add[0].performScrollTo().performClick()
            isOpen()
        }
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
        waitFor("Choisir autre chose")
        assertEquals("rien n'est lu", null, library.asked)
        compose.onNode(hasText("Ce jour-là")).assertDoesNotExist()
    }

    @Test
    fun `acces partiel - dit, et modifiable`() {
        library.access = PhotoAccess.PARTIAL
        openPick()
        waitFor("Tu ne montres que certaines photos et vidéos")
        waitFor("Changer")
        waitFor("Aucune photo ni vidéo de ce jour.")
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
        waitFor("Donne une note, un texte ou un tag")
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
        waitFor("1 photo ou vidéo choisie ne se lit pas")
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
        waitFor("Photos et vidéos de la période")
        compose.onNodeWithContentDescription("Photo 1 sur 6").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("14 au 16 septembre")
        waitForDescription("Retirer la photo")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Photos et vidéos de la période")
        compose.onNode(hasText("Année") and hasClickAction()).performClick()
        waitForDescription("6 photos")
        waitFor("Modifier")
        compose.onNode(hasText("Modifier") and hasClickAction()).performScrollTo().performClick()
        waitForDescription("Supprimer la période")
        waitForDescription("Photo 1 sur 6")
        compose.onNodeWithContentDescription("Supprimer la période").performClick()
        waitFor("6 photos ou vidéos ajoutées seront effacées")
        compose.onNode(hasText("Supprimer la période") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { periods().isEmpty() && copies() == 0 }
    }

    @Test
    fun `une longue periode se cherche en plusieurs fois`() {
        library.photos = listOf(photo("a.jpg", day(10).atTime(9, 0)))
        runBlocking { app.photos.savePeriod(PeriodEntity(start = day(10).minusYears(1), end = day(16), text = "Études"), emptyMap(), emptyList()) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Études")
        // Tags et photos se chargent juste au-dessus et déplacent la carte : un vrai toucher pourrait tomber à côté.
        compose.onNode(hasText("Études") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitForDescription("Supprimer la période")
        pressAdd()
        choose("Photo du 10 septembre, 09:00")
        waitFor("Les 7 jours suivants")
        assertTrue(library.searches.size >= 12)
        compose.onNode(hasText("Ajouter 1 photo") and hasClickAction()).performClick()
        waitUntilIdle { periods().single().photos.size == 1 }
        assertEquals("enregistrée tout de suite", 1, copies())
    }

    private fun video(name: String, time: LocalDateTime, bytes: ByteArray = FakeVideos.mp4(), size: Long = bytes.size.toLong()): LibraryPhoto {
        val file = File(app.cacheDir, name).apply { writeBytes(bytes) }
        return LibraryPhoto("file://${file.path}", at(time), at(time), duration = 12_000, size = size)
    }

    private fun waitGone(text: String) = waitUntilIdle {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()
    }

    @Test
    fun `une video se propose avec sa duree et sa taille, puis s'ouvre dans l'app`() {
        library.photos = listOf(photo("a.jpg", today.atTime(9, 0)), video("v.mp4", today.atTime(14, 5)))
        openPick()
        choose("Vidéo du 16 septembre, 14:05, 0:12")
        choose("Photo du 16 septembre, 09:00")
        waitFor("Ajouter 1 photo et 1 vidéo (")
        compose.onNode(hasText("Ajouter 1 photo et 1 vidéo", substring = true) and hasClickAction()).performClick()
        waitUntilIdle { stored().size == 2 }
        waitForDescription("Vidéo 1 sur 2")
        compose.onNodeWithContentDescription("Vidéo 1 sur 2").performSemanticsAction(SemanticsActions.OnClick)
        waitForDescription("Lire")
        waitForDescription("Position dans la vidéo")
        compose.onNodeWithContentDescription("Retirer la vidéo").performClick()
        waitFor("Retirer cette vidéo ?")
        compose.onNode(hasText("Retirer la vidéo") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { stored().size == 1 }
    }

    @Test
    fun `une video plus lourde que la place libre ne s'ajoute pas, c'est la somme qui compte`() {
        val half = 300L * 1024 * 1024
        ShadowStatFs.registerStats(app.filesDir.path, 200_000, 128_000, 128_000) // 500 Mo libres, 400 utilisables
        library.photos = listOf(video("1.mp4", today.atTime(9, 0), size = half), video("2.mp4", today.atTime(10, 0), size = half))
        openPick()
        choose("Vidéo du 16 septembre, 09:00, 0:12")
        waitFor("Ajouter 1 vidéo (")
        compose.onNode(hasText("Ajouter 1 vidéo", substring = true)).assertIsEnabled()
        choose("Vidéo du 16 septembre, 10:00, 0:12")
        waitFor("Pas assez de place")
        compose.onNode(hasText("Ajouter 2 vidéos", substring = true)).assertIsNotEnabled()
        ShadowStatFs.reset()
    }

    @Test
    fun `lieu cache par Android - c'est dit, sans bloquer l'ajout, et cela disparait une fois permis`() {
        library.places = false
        library.photos = listOf(photo("a.jpg", today.atTime(9, 0)))
        openPick()
        waitFor("il ne sera pas gardé")
        compose.onNode(hasText("Garder le lieu") and hasClickAction()).assertIsEnabled()
        library.places = true
        scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED)
        waitGone("il ne sera pas gardé")
        library.places = false
        scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED)
        waitFor("il ne sera pas gardé")
        choose("Photo du 16 septembre, 09:00")
        compose.onNode(hasText("Ajouter 1 photo") and hasClickAction()).performClick()
        waitUntilIdle { stored().size == 1 }
    }

    @Test
    fun `videos pas encore permises - elles se proposent en plus, les photos restent`() {
        library.videos = PhotoAccess.DENIED
        library.photos = listOf(photo("a.jpg", today.atTime(9, 0)))
        openPick()
        waitFor("Proposer aussi les vidéos")
        waitForDescription("Photo du 16 septembre, 09:00")
    }

    private fun cell(hour: Int, day: Int = 16) = compose.onNodeWithContentDescription("Photo du $day septembre, ${"%02d".format(hour)}:00")

    /** Centre d'une vignette, dans la grille. */
    private fun SemanticsNodeInteraction.center() = fetchSemanticsNode().boundsInRoot.center

    private val grid get() = compose.onNode(hasScrollToIndexAction())

    /** Maintient [from], puis passe par chaque point sans lâcher. */
    private fun drag(from: Offset, path: List<Offset>, release: Boolean = true) {
        val origin = grid.fetchSemanticsNode().boundsInRoot.topLeft
        grid.performTouchInput {
            down(from - origin)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            path.forEach { moveTo(it - origin) }
            if (release) up()
        }
        compose.waitForIdle()
    }

    private fun chosen() = compose.onAllNodes(isOn()).fetchSemanticsNodes().size

    @Test
    fun `maintenir et glisser choisit tout le passage, d'une section a l'autre, et revenir le rend`() {
        library.photos = (8..12).map { photo("$it.jpg", today.atTime(it, 0)) } + (8..9).map { photo("s$it.jpg", today.plusDays(2).atTime(it, 0)) }
        openPick()
        waitForDescription("Photo du 18 septembre, 09:00")
        cell(12).performClick()
        cell(12).assertIsOn()
        // Du jour aux jours suivants, puis retour : la photo déjà choisie reste.
        drag(cell(9).center(), listOf(cell(11).center(), cell(8, day = 18).center()))
        assertEquals("9, 10, 11, 12 et la première du 18", 5, chosen())
        waitFor("Ajouter 5 photos")
        cell(9).performClick(); cell(10).performClick(); cell(11).performClick(); cell(8, day = 18).performClick()
        assertEquals("le toucher simple marche toujours", 1, chosen())
        drag(cell(9).center(), listOf(cell(8, day = 18).center(), cell(10).center()))
        cell(10).assertIsOn()
        cell(11).assertIsOff()
        cell(12).assertIsOn()
        // Parti d'une photo choisie, le geste retire.
        drag(cell(9).center(), listOf(cell(12).center()))
        assertEquals(0, chosen())
    }

    @Test
    fun `glisser sans maintenir fait defiler, tenir pres du bord aussi en choisissant`() {
        library.photos = (0..23).map { photo("$it.jpg", today.atTime(it, 0)) } + (0..23).map { photo("s$it.jpg", today.plusDays(1).atTime(it, 0)) }
        openPick()
        waitForDescription("Photo du 16 septembre, 01:00")
        grid.performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(0, chosen())
        cell(1).assertDoesNotExist()
        grid.performTouchInput { swipeDown() }
        compose.waitForIdle()
        val box = grid.fetchSemanticsNode().boundsInRoot
        drag(cell(1).center(), listOf(Offset(box.center.x, box.bottom - 6f)), release = false)
        compose.mainClock.advanceTimeBy(6_000)
        grid.performTouchInput { up() }
        compose.waitForIdle()
        // La première a disparu en haut, et tout ce qui a défilé est choisi.
        cell(1).assertDoesNotExist()
        val count = compose.onAllNodes(hasText("Ajouter", substring = true) and hasClickAction()).fetchSemanticsNodes()
            .firstNotNullOf { node -> Regex("Ajouter (\\d+) photos").find(node.config[SemanticsProperties.Text].joinToString())?.groupValues?.get(1)?.toInt() }
        assertTrue("$count", count > 24)
    }

    /** [count] photos déjà gardées pour aujourd'hui. */
    private fun keep(count: Int) {
        val files = List(count) { photo("k$it.jpg", today.atTime(9, it)).address }
        runBlocking { assertEquals(0, app.photos.add(today, files).size) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForDescription("Photo 1 sur $count")
    }

    private fun kept(index: Int, count: Int) = compose.onNodeWithContentDescription("Photo $index sur $count")
    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    @Test
    fun `maintenir dans la rangee ouvre la selection, glisser en prend plusieurs, une seule confirmation`() {
        keep(8)
        kept(2, 8).performScrollTo().performSemanticsAction(SemanticsActions.OnLongClick)
        waitFor("1 photo")
        waitForDescription("Quitter la sélection")
        kept(2, 8).assertIsOn()
        // De la quatrième à la sixième, d'une ligne à l'autre.
        val from = kept(4, 8).fetchSemanticsNode().boundsInRoot.center
        val to = kept(6, 8).fetchSemanticsNode().boundsInRoot.center
        compose.onNode(hasScrollToIndexAction()).performTouchInput {
            down(from - Offset(left, top) - compose.onNode(hasScrollToIndexAction()).fetchSemanticsNode().boundsInRoot.topLeft)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(to - compose.onNode(hasScrollToIndexAction()).fetchSemanticsNode().boundsInRoot.topLeft)
            up()
        }
        waitFor("4 photos")
        scenario.recreate()
        waitFor("4 photos")
        kept(5, 8).performClick()
        waitFor("3 photos")
        waitFor("à libérer")
        button("Retirer").performClick()
        waitFor("Retirer 3 photos ?")
        waitFor("Ta galerie n’est pas touchée")
        compose.onNode(hasText("elle disparaîtra", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Annuler")).performClick()
        assertEquals(8, stored().size)
        button("Retirer").performClick()
        compose.onNode(hasText("Retirer") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { stored().size == 5 && copies() == 5 }
        waitForDescription("Photo 5 sur 5")
        waitFor("Mercredi 16 septembre")
    }

    @Test
    fun `tout voir - un toucher ouvre, le retour quitte d'abord la selection, tout retirer le dit`() {
        keep(3)
        button("Tout voir").performScrollTo().performClick()
        waitFor("Maintiens une image")
        kept(1, 3).performClick()
        waitForDescription("Retirer la photo")
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Maintiens une image")
        kept(1, 3).performSemanticsAction(SemanticsActions.OnLongClick)
        waitFor("Tout sélectionner")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Maintiens une image")
        assertEquals(3, stored().size)
        kept(1, 3).performSemanticsAction(SemanticsActions.OnLongClick)
        waitFor("Tout sélectionner")
        button("Tout sélectionner").performClick()
        waitFor("3 photos")
        button("Retirer").performClick()
        waitFor("Cette journée n’a rien d’autre : elle disparaîtra aussi.")
        compose.onNode(hasText("Retirer") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitUntilIdle { stored().isEmpty() && copies() == 0 }
        waitFor("Pas encore notée")
        assertEquals(null, runBlocking { app.database.journalDao().findDay(today) })
    }

    @Test
    fun `nouvelle periode - retirer de la saisie, sans question`() {
        prepare()
        button("Tout voir").performScrollTo().performClick()
        waitFor("Maintiens une image")
        kept(1, 2).performSemanticsAction(SemanticsActions.OnLongClick)
        waitFor("1 photo")
        button("Retirer").performClick()
        waitGone("Tout sélectionner")
        waitForDescription("Photo 1 sur 1")
        compose.onNodeWithContentDescription("Retour").performClick()
        waitFor("Changer les jours sur les pixels")
        waitForDescription("Photo 1 sur 1")
    }

    @Test
    fun `glisser vers le haut montre l'essentiel, puis tout, et une photo d'avant le dit`() {
        val file = File(app.cacheDir, "infos.jpg")
        file.outputStream().use { createBitmap(400, 300).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).run {
            setAttribute(ExifInterface.TAG_MODEL, "Pixel 8")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:09:16 14:30:00")
            setAttribute(ExifInterface.TAG_F_NUMBER, "1.8")
            setLatLong(48.85, 2.35)
            saveAttributes()
        }
        runBlocking { app.photos.add(today, listOf("file://${file.path}", "file://${file.path}")) }
        app.database.openHelper.writableDatabase.execSQL("DELETE FROM media_info WHERE file IN (SELECT file FROM photos WHERE id = 2)")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForDescription("Photo 1 sur 2")
        compose.onNodeWithContentDescription("Photo 1 sur 2").performSemanticsAction(SemanticsActions.OnClick)
        waitForDescription("Infos")
        compose.onNode(hasContentDescription("Photo 1 sur 2")).performTouchInput { swipeUp() }
        waitFor("Mercredi 16 septembre 2026, 14:30")
        waitFor("400 × 300 (0,1 Mpx)")
        waitFor("Pixel 8")
        waitFor("f/1,8")
        waitFor("48,85000° N, 2,35000° E")
        compose.onNode(hasText("Toutes les informations") and hasClickAction()).performScrollTo().performClick()
        waitFor("Ouverture (FNumber)")
        waitFor("Revenir à l’essentiel")
        // La fenêtre a son propre retour : on la ferme comme un lecteur d'écran.
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        waitGone("Revenir à l’essentiel")
        compose.onNode(hasContentDescription("Photo 1 sur 2")).performTouchInput { swipeLeft() }
        waitForDescription("Photo 2 sur 2")
        compose.onNodeWithContentDescription("Infos").performClick()
        waitFor("Non conservée")
        waitFor("seulement ce qu’il reste dans la copie")
    }
}
