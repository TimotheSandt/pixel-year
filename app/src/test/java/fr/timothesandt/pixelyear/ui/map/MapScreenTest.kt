package fr.timothesandt.pixelyear.ui.map

import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MediaPlaceEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.download.FakeFetcher
import fr.timothesandt.pixelyear.download.Fetched
import fr.timothesandt.pixelyear.download.Waiting
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.place.mapFile
import fr.timothesandt.pixelyear.ui.Destination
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
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class MapScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    /** La carte sans code natif : retient ce qu'on lui demande de dessiner, et se laisse toucher. */
    private class FakeSurface : MapSurface {
        lateinit var camera: MapCamera
        var picture = MapPicture()
        val spots get() = picture.spots
        var towns = emptyList<Town>()
        var regions = emptyList<Region>()
        var touch = MapTouch()

        @Composable
        override fun Show(camera: MapCamera, picture: MapPicture, towns: List<Town>, regions: List<Region>, touch: MapTouch, modifier: Modifier) {
            this.camera = camera
            this.picture = picture
            this.towns = towns
            this.regions = regions
            this.touch = touch
            Box(modifier)
        }
    }

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val surface = FakeSurface()
    private val today = LocalDate.of(2026, 9, 16)
    private val lyon = Place(45.764, 4.8357)
    private val paris = Place(48.853, 2.3499)
    private val file = "00000000-0000-0000-0000-000000000001.jpg"
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.reminders.markOfferAnswered()
        app.places.setEnabled(false)
        app.mapSurface = surface
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun noted(date: LocalDate, score: Int, place: Place, reason: String? = null) = runBlocking {
        app.database.journalDao().saveDay(date, score, reason)
        app.database.placeDao().set(PlaceTarget(date), place, PlaceSource.AUTOMATIC, 10.0)
    }

    private fun launch(destination: Destination) {
        scenario = ActivityScenario.launch(shadowOf(destination.pendingIntent(app)).savedIntent)
    }

    private fun openMap() {
        launch(Destination.Year)
        press("Voir la carte")
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { compose.onAllNodes(matcher and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun press(text: String) = press(hasText(text))
    private fun enlarge() {
        val actions = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnUiThread { actions.first { it.label == "Agrandir la liste" }.action() }
        compose.waitForIdle()
    }

    private fun back() = scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    private fun tap(key: String?) = compose.runOnUiThread { surface.touch.onSpot(key) }
    private fun move(to: MapView) = compose.runOnUiThread {
        surface.camera.onMoved(to)
        // Hors d'un vrai geste, rien d'autre ne prévient l'écran : le déplacement se perdrait parfois.
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `les ronds ont la couleur de la moyenne, et le retour rend la carte telle quelle`() {
        noted(today, 80, lyon, "Soirée au bord du Rhône")
        noted(today.minusDays(1), 60, lyon)
        noted(today.minusDays(2), 30, paris)
        openMap()
        waitUntilIdle { surface.spots.size == 2 }
        val circle = surface.spots.single { it.days == 2 }
        assertEquals(70, circle.score)
        waitUntilIdle { surface.spots.map { it.name }.toSet() == setOf("Lyon", "Paris") }
        waitFor("Dans cette zone")
        assertEquals(30, surface.spots.single { it.days == 1 }.score)
        val view = MapView(Place(46.0, 4.5), 7.5)
        move(view)
        tap(surface.spots.single { it.days == 2 }.key)
        waitFor("Moyenne 7,0, sur 2 jours notés")
        waitFor("Près de Lyon")
        // Le panneau l'aurait caché : la carte a glissé, sans changer de zoom.
        val seen = surface.camera.view
        assertEquals(view.zoom, seen.zoom, 0.0)
        press("Soirée au bord du Rhône")
        waitUntilIdle { !isShown("Voir la liste") }
        back()
        waitFor("Moyenne 7,0, sur 2 jours notés")
        assertEquals(seen, surface.camera.view)
        back()
        waitUntilIdle { !isShown("Moyenne 7,0") }
        assertTrue("le retour ferme d'abord le panneau", isShown("Voir la liste"))
    }

    @Test
    fun `un seul lieu - sans carte detaillee, on reste assez loin pour voir des villes`() {
        noted(today, 80, lyon)
        openMap()
        waitUntilIdle { surface.spots.size == 1 }
        assertEquals(10.0, surface.camera.view.zoom, 0.0)
        val around = Region(File("x"), "Rhône", 1, MapBounds(45.0, 4.0, 46.0, 5.0), emptyList())
        assertEquals(13.0, closest(13.0, listOf(lyon), listOf(around)), 0.0)
        assertEquals(10.0, closest(13.0, listOf(paris), listOf(around)), 0.0)
        assertEquals(4.0, closest(4.0, listOf(paris), emptyList()), 0.0)
    }

    @Test
    fun `un telephone sans code natif le dit, et garde la liste`() {
        app.mapSurface = NoMapSurface
        noted(today, 80, lyon, "Soirée au bord du Rhône")
        openMap()
        waitFor("Ce téléphone ne peut pas dessiner la carte")
        press("Voir la liste")
        press(hasText("Près de Lyon", substring = true))
        waitFor("Soirée au bord du Rhône")
    }

    @Test
    fun `rotation - la carte garde son cadrage et son panneau`() {
        noted(today, 80, lyon)
        openMap()
        waitUntilIdle { surface.spots.isNotEmpty() }
        val view = MapView(Place(45.9, 4.9), 9.0)
        move(view)
        tap(surface.spots.single().key)
        waitFor("Moyenne 8,0")
        val seen = surface.camera.view
        scenario!!.recreate()
        waitFor("Moyenne 8,0")
        assertEquals(seen, surface.camera.view)
    }

    @Test
    fun `toucher un autre rond apres avoir zoome l'ouvre, a cote ferme`() {
        noted(today, 80, lyon)
        noted(today.minusDays(1), 20, paris)
        openMap()
        waitUntilIdle { surface.spots.size == 2 }
        tap(surface.spots.single { it.score == 80 }.key)
        waitFor("Moyenne 8,0")
        move(MapView(Place(47.0, 3.5), 8.2))
        waitUntilIdle { surface.spots.size == 2 }
        tap(surface.spots.single { it.score == 20 }.key)
        waitFor("Moyenne 2,0")
        tap(null)
        waitUntilIdle { !isShown("Moyenne 2,0") }
    }

    @Test
    fun `l'annee filtre, et tout voir recadre`() {
        noted(today, 80, lyon)
        noted(today.minusYears(1), 40, paris)
        openMap()
        waitUntilIdle { surface.spots.size == 2 }
        press("Toutes")
        press("2025")
        waitUntilIdle { surface.spots.singleOrNull()?.score == 40 }
        press(hasContentDescription("Voir tous mes lieux"))
        waitUntilIdle { surface.camera.view.center.latitude > 48.8 }
        press("2025")
        press("Toutes")
        waitUntilIdle { surface.spots.isNotEmpty() && !isShown("2025") }
        press(hasContentDescription("Voir tous mes lieux"))
        waitUntilIdle { surface.spots.size == 2 }
    }

    @Test
    fun `une photo prise ailleurs, sans note, donne un rond neutre qui s'ouvre`() {
        runBlocking {
            app.database.photoDao().add(PhotoEntity(date = today, file = file))
            app.database.mediaInfoDao().putPlace(MediaPlaceEntity(file, paris.latitude, paris.longitude))
        }
        openMap()
        waitUntilIdle { surface.spots.size == 1 }
        assertNull(surface.spots.single().score)
        tap(surface.spots.single().key)
        waitFor("Pas encore de note ici")
        waitFor("1 jour · 1 photo")
        press(hasContentDescription("Photo 1 sur 1"))
        waitFor("Mercredi 16 septembre")
    }

    @Test
    fun `la liste dit la meme chose que la carte, et ouvre les memes journees`() {
        noted(today, 80, lyon, "Soirée au bord du Rhône")
        noted(today.minusDays(1), 60, lyon)
        openMap()
        press("Voir la liste")
        press(hasText("2 jours", substring = true))
        waitFor("Moyenne 7,0, sur 2 jours notés")
        press("Donner un nom")
        waitFor("Nom de cet endroit")
        press("Annuler")
        press("Soirée au bord du Rhône")
        waitUntilIdle { !isShown("Moyenne 7,0") }
        back()
        waitFor("Moyenne 7,0, sur 2 jours notés")
        back()
        waitFor("Dernière fois : 16 septembre")
    }

    @Test
    fun `sans aucun lieu, l'app explique d'ou ils viennent`() {
        runBlocking { app.database.journalDao().saveDay(today, 70, null) }
        openMap()
        waitFor("Aucun lieu pour l’instant")
    }

    @Test
    fun `poser le lieu d'un jour passe jamais note, en cherchant une ville`() {
        val past = today.minusDays(40)
        launch(Destination.Rate(past))
        press("Choisir un lieu sur la carte")
        waitFor("Choisir ce lieu")
        compose.onNode(hasSetTextAction()).performTextReplacement("saint etienne")
        press(hasText("Saint-Étienne"))
        waitFor("Près de Saint-Étienne")
        press("Choisir ce lieu")
        waitFor("Choisi par toi")
        val stored = runBlocking { app.database.placeDao().findDay(past) }!!
        assertEquals(PlaceSource.MANUAL, stored.source)
        assertEquals(45.43, stored.latitude!!, 0.05)
        press(hasContentDescription("Retirer le lieu"))
        waitFor("Choisir un lieu sur la carte")
        waitUntilIdle { runBlocking { !app.database.placeDao().dayExists(past) } }
    }

    @Test
    fun `deplacer le lieu d'un moment ne touche ni la journee ni la photo`() {
        noted(today, 80, lyon)
        val info = """{"GPSLatitude":"x"}"""
        val id = runBlocking {
            app.database.photoDao().add(PhotoEntity(date = today, file = file))
            app.database.mediaInfoDao().put(fr.timothesandt.pixelyear.data.MediaInfoEntity(file, info))
            app.database.mediaInfoDao().putPlace(MediaPlaceEntity(file, lyon.latitude, lyon.longitude))
            app.database.journalDao().saveMoment(MomentEntity(date = today, time = LocalTime.NOON, globalScore = 50, reason = "Pause au parc"), emptyMap())
        }
        launch(Destination.Rate(today))
        press(hasText("Pause au parc", substring = true))
        press("Choisir un lieu sur la carte")
        waitFor("Choisir ce lieu")
        assertEquals("part du lieu de la journée", lyon.latitude, surface.camera.view.center.latitude, 1e-9)
        move(MapView(paris, 15.0))
        waitFor("Près de Paris")
        press("Choisir ce lieu")
        waitFor("Changer le lieu sur la carte")
        runBlocking {
            assertEquals(paris, app.database.placeDao().findMoment(id)?.place)
            assertEquals(lyon, app.database.placeDao().findDay(today)?.place)
            assertEquals(info, app.database.mediaInfoDao().fieldsOf(file))
            assertEquals(listOf(file), app.database.mediaInfoDao().run { listOf(file) - withoutPlace().toSet() })
        }
    }

    @Test
    fun `survoler une adresse la montre sans la garder, la choisir la garde`() {
        noted(today, 80, paris)
        val csv = java.io.File(app.cacheDir, "a.csv").apply {
            writeText("numero;rep;nom_voie;code_postal;code_insee;nom_commune;lon;lat\n18;;Rue de la République;69002;69382;Lyon;4.8357;45.7640\n")
        }
        runBlocking { app.addressFiles.import(Uri.fromFile(csv)).join() }
        launch(Destination.Rate(today))
        press("Changer le lieu sur la carte")
        waitFor("Choisir ce lieu")
        move(MapView(lyon, 15.0))
        waitFor("18 Rue de la République, 69002 Lyon")
        val spot = fr.timothesandt.pixelyear.domain.PlaceRules.spot(lyon)
        assertNull(runBlocking { app.database.placeDao().findAddress(spot) })
        press("Choisir ce lieu")
        waitUntilIdle { runBlocking { app.database.placeDao().findAddress(spot) } != null }
    }

    @Test
    fun `chaque endroit a sa tache a tous les zooms, nommee par la ville de loin et par la personne de pres`() {
        noted(today, 80, lyon)
        noted(today.minusDays(1), 60, Place(45.764, 4.8360))
        noted(today.minusDays(2), 95, Place(45.90, 4.90))
        runBlocking { app.database.placeDao().rename(lyon, null, "Chez moi") }
        openMap()
        waitUntilIdle { surface.spots.size == 2 }
        move(MapView(lyon, 3.0))
        waitUntilIdle { surface.spots.single { it.days == 2 }.name == "Lyon" }
        move(MapView(lyon, 15.0))
        waitUntilIdle { surface.spots.single { it.days == 2 }.name == "Chez moi" }
        assertEquals(2, surface.spots.size)
        assertTrue("un jour très bien noté prend plus de place", surface.spots.single { it.days == 1 }.usual > 10.5 * 1.5)
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Chez moi, moyenne 7,0, 2 jours")).fetchSemanticsNodes().isNotEmpty() }
        tap(surface.spots.single { it.days == 2 }.key)
        waitFor("Moyenne 7,0")
        waitFor("Chez moi")
    }

    @Test
    fun `la liste suit la zone visible, se filtre, et ouvre ce qu'elle montre`() {
        noted(today, 80, lyon, "Soirée au bord du Rhône")
        noted(today.minusDays(1), 30, paris, "Grève")
        runBlocking {
            val id = app.database.journalDao().saveMoment(MomentEntity(date = today, time = LocalTime.NOON, globalScore = 50, reason = "Pause au parc"), emptyMap())
            app.database.placeDao().set(PlaceTarget(today, id), lyon, PlaceSource.MANUAL)
        }
        openMap()
        waitFor("2 jours")
        // Au plus haut : la liste entière est à l'écran, et la zone reste celle de mi-hauteur.
        repeat(2) { enlarge() }
        // Au-dessus du panneau, qui cache le milieu de l'écran.
        move(MapRules.shift(MapView(lyon, 12.0), 120.0))
        waitUntilIdle { isShown("Pause au parc") && !isShown("Grève") }
        waitFor("16 septembre, 12:00")
        press("Moments")
        waitUntilIdle { isShown("Pause au parc") && !isShown("Soirée au bord du Rhône") }
        press("Périodes")
        waitFor("Rien de ce genre ici")
        press("Tout")
        press("Soirée au bord du Rhône")
        waitUntilIdle { !isShown("Dans cette zone") }
        back()
        waitUntilIdle { isShown("Pause au parc") && !isShown("Grève") }
        move(MapView(oslo, 12.0))
        waitFor("Rien de noté ici")
        press("Voir tous mes lieux")
        // Le panneau redescend : sur ce petit écran ses lignes sont cachées, mais son total se lit.
        waitFor("2 jours")
    }

    @Test
    fun `les mots de la personne sur la carte, les memorables d'abord, et les toucher ouvre le jour`() {
        noted(today, 50, lyon, "Journée calme")
        noted(today.minusDays(9), 95, paris, "Concert")
        noted(today.minusDays(3), 50, oslo)
        openMap()
        waitUntilIdle { surface.picture.quotes.size == 2 }
        assertEquals("DAY/${today.minusDays(9)}", surface.picture.quotes.first().key)
        val kept = surface.picture.quotes.associate { it.key to it.label.image }
        move(surface.camera.view.let { it.copy(center = Place(it.center.latitude + 0.2, it.center.longitude)) })
        waitUntilIdle { surface.picture.quotes.isNotEmpty() }
        surface.picture.quotes.forEach { assertTrue("la même image : rien ne clignote", kept[it.key] === it.label.image) }
        compose.runOnUiThread { surface.touch.onQuote("DAY/$today") }
        waitUntilIdle { !isShown("Dans cette zone") }
        waitFor("Journée calme")
        back()
        move(MapView(oslo, 12.0))
        waitUntilIdle { surface.picture.quotes.isEmpty() }
    }

    @Test
    fun `quitter le choix sans valider ne change rien`() {
        noted(today, 80, lyon)
        launch(Destination.Rate(today))
        press("Changer le lieu sur la carte")
        waitFor("Choisir ce lieu")
        move(MapView(paris, 15.0))
        back()
        waitFor("Près de Lyon")
        assertEquals(lyon, runBlocking { app.database.placeDao().findDay(today) }?.place)
    }

    @Test
    fun `ajouter une carte detaillee, la voir mentionnee, puis la supprimer`() {
        noted(today, 80, lyon)
        openMap()
        waitUntilIdle { surface.spots.isNotEmpty() }
        assertTrue(!isShown("OpenStreetMap"))
        press(hasContentDescription("Fond de carte"))
        waitFor("Pays ou région")
        waitFor("Natural Earth")
        runBlocking { app.regions.add(Uri.fromFile(mapFile(app))).join() }
        waitFor("J’ai déjà le fichier")
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Supprimer", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        back()
        waitFor("© les contributeurs d’OpenStreetMap")
        waitUntilIdle { compose.onAllNodes(hasContentDescription("Carte de tes lieux", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, surface.regions.size)
        press(hasContentDescription("Fond de carte"))
        press(hasContentDescription("Supprimer", substring = true))
        waitFor("Tes lieux et tes notes ne changent pas")
        press("Supprimer")
        waitUntilIdle { app.regions.all.value!!.isEmpty() }
        back()
        waitUntilIdle { surface.regions.isEmpty() && !isShown("OpenStreetMap") }
    }

    @Test
    fun `un fichier refuse le dit`() {
        openMap()
        press("Fond de carte")
        waitFor("J’ai déjà le fichier")
        runBlocking { app.regions.add(Uri.fromFile(java.io.File(app.cacheDir, "page.html").apply { writeText("<html>403 Forbidden") })).join() }
        waitFor("n’est pas une carte utilisable")
        assertNull(surface.regions.firstOrNull())
    }

    private val oslo = Place(59.9139, 10.7522)

    private fun search(text: String) {
        waitFor("Choisir ce lieu")
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
    }

    @Test
    fun `choisir un lieu - coordonnees collees, mon lieu, appui long`() {
        noted(today.minusDays(3), 60, oslo)
        runBlocking { app.database.placeDao().rename(oslo, null, "Chalet") }
        launch(Destination.Rate(today))
        press("Choisir un lieu sur la carte")
        search("48.853, 2.3499")
        press(hasText("Près de Paris"))
        waitFor("Choisir ce lieu")
        assertEquals(paris, surface.camera.view.center)
        search("chal")
        press(hasText("Chalet"))
        waitFor("Choisir ce lieu")
        assertEquals(oslo, surface.camera.view.center)
        compose.runOnUiThread { surface.touch.onHold(lyon) }
        waitFor("Près de Lyon")
        press("Choisir ce lieu")
        waitFor("Choisi par toi")
        assertEquals(lyon, runBlocking { app.database.placeDao().findDay(today) }?.place)
    }

    @Test
    fun `avant toute frappe, les photos du jour, mes lieux puis les recents`() {
        noted(today.minusDays(3), 60, oslo)
        noted(today.minusDays(4), 60, lyon)
        runBlocking {
            app.database.placeDao().rename(oslo, null, "Chalet")
            app.database.photoDao().add(PhotoEntity(date = today, file = file))
            app.database.mediaInfoDao().putPlace(MediaPlaceEntity(file, paris.latitude, paris.longitude))
        }
        launch(Destination.Rate(today))
        press("Choisir un lieu sur la carte")
        waitFor("Choisir ce lieu")
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor("Mes lieux")
        listOf("Chalet", "Récents", "Comme mes photos de ce jour", "Là où je suis", "Placer sur la carte", "Près de Paris").forEach {
            waitUntilIdle { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(it)) }.isSuccess }
        }
        press(hasText("Près de Paris"))
        waitFor("Choisir ce lieu")
        assertEquals(paris, surface.camera.view.center)
    }

    @Test
    fun `appui long sur la carte, mettre des journees ici, puis annuler`() {
        noted(today, 80, lyon)
        runBlocking { (1L..3L).forEach { app.database.journalDao().saveDay(today.minusDays(it), 50, "Jour $it") } }
        openMap()
        waitUntilIdle { surface.spots.size == 1 }
        compose.runOnUiThread { surface.touch.onHold(oslo) }
        waitFor("Près d’Oslo")
        assertEquals(oslo, surface.picture.held)
        press("Mettre des journées ici")
        waitFor("Jour 1")
        assertTrue("déjà un lieu", !isShown("Remplacera"))
        press("Tout cocher")
        press("Jour 2")
        press("Mettre 2 journées ici")
        waitFor("2 notes ont changé de lieu")
        val dao = app.database.placeDao()
        assertEquals(listOf(oslo, null, oslo), runBlocking { (1L..3L).map { dao.findDay(today.minusDays(it))?.place } })
        press("Annuler")
        waitUntilIdle { runBlocking { dao.findDay(today.minusDays(1)) } == null }
        assertEquals(lyon, runBlocking { dao.findDay(today) }?.place)
    }

    @Test
    fun `reunir deux endroits, et corriger un point`() {
        noted(today, 80, lyon)
        noted(today.minusDays(1), 60, paris)
        val dao = app.database.placeDao()
        openMap()
        press("Voir la liste")
        press(hasText("Près de Lyon", substring = true))
        press("Réunir avec…")
        waitFor("Tu pourras annuler")
        press(hasText("Près de Paris", substring = true))
        waitUntilIdle { runBlocking { dao.findDay(today) }?.place == paris }
        waitFor("1 note a changé de lieu")
        press(hasText("2 jours", substring = true))
        press("Corriger le point")
        waitFor("Corriger cet endroit")
        move(MapView(oslo, 15.0))
        waitFor("Près d’Oslo")
        press("Choisir ce lieu")
        waitFor("2 notes ont changé de lieu")
        assertEquals(oslo to oslo, runBlocking { dao.findDay(today)?.place to dao.findDay(today.minusDays(1))?.place })
    }

    @Test
    fun `chercher depuis la carte y montre le lieu, avec ses jours notes`() {
        noted(today, 80, lyon)
        openMap()
        press("Chercher un lieu")
        waitFor("Là où je suis")
        compose.onNode(hasSetTextAction()).performTextReplacement("lyon")
        waitFor("1 jour noté là")
        compose.onNode(hasSetTextAction()).performTextReplacement("oslo")
        press(hasText("Norvège", substring = true))
        waitFor("Mettre des journées ici")
        assertEquals(oslo.latitude, surface.camera.view.center.latitude, 0.05)
        back()
        waitFor("Dans cette zone")
    }

    @Test
    fun `la ou je suis - une mesure a la demande, et rien sans reponse`() {
        var answer: fr.timothesandt.pixelyear.place.Fix? = null
        app.locator = object : fr.timothesandt.pixelyear.place.Locator {
            override fun isAllowed() = true
            override suspend fun current() = answer
        }
        launch(Destination.Rate(today))
        press("Choisir un lieu sur la carte")
        waitFor("Choisir ce lieu")
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        press("Là où je suis")
        waitFor("n’a pas trouvé sa position")
        answer = fr.timothesandt.pixelyear.place.Fix(oslo, 15.0)
        press(hasText("Là où je suis"))
        waitFor("Choisir ce lieu")
        assertEquals(oslo, surface.camera.view.center)
    }

    @Test
    fun `chercher une carte, la telecharger sans quitter l'app, puis la voir`() {
        val fetcher = FakeFetcher()
        app.downloads.fetcher = fetcher
        app.downloads.pause = 5
        app.downloads.free = { 10_000_000_000 }
        openMap()
        press("Fond de carte")
        waitFor("Pays ou région")
        assertTrue("aucune carte n'est proposée d'elle-même", !isShown("Mayotte"))
        compose.onNode(hasSetTextAction()).performTextReplacement("mayotte")
        press("Mayotte")
        waitFor("download.geofabrik.de")
        assertEquals("rien avant le toucher", 0, fetcher.asked.size)
        press("Télécharger")
        waitFor("Tu peux quitter cet écran")
        fetcher.now[1] = Fetched.Running(1_000, 4_000, Waiting.WIFI)
        waitFor("25 %")
        waitFor("En attente du Wi-Fi")
        fetcher.finish(1, mapFile(app))
        waitUntilIdle { app.regions.all.value!!.singleOrNull()?.name == "Mayotte" }
    }
}
