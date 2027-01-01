package fr.timothesandt.pixelyear.ui.map

import android.content.Intent
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.LinkAnnotation
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.online.FakeMapCache
import fr.timothesandt.pixelyear.online.FakeMapService
import fr.timothesandt.pixelyear.online.MapGateException
import fr.timothesandt.pixelyear.online.MapKind
import fr.timothesandt.pixelyear.online.MapServices
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.ui.Destination
import java.net.UnknownHostException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowStatFs

@RunWith(AndroidJUnit4::class)
class OnlineMapScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private object Blank : MapSurface {
        var camera: MapCamera? = null

        @Composable
        override fun Show(camera: MapCamera, picture: MapPicture, towns: List<Town>, regions: List<Region>, touch: MapTouch, modifier: Modifier) {
            this.camera = camera
            Box(modifier)
        }
    }

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val internet = FakeMapService("""{"features":[{"geometry":{"coordinates":[2.35,48.86]},"properties":{"name":"Librairie du Pont","street":"Quai Neuf","city":"Paris","country":"France","type":"house"}}]}""")
    private val cache = FakeMapCache()
    private val today = LocalDate.of(2026, 9, 16)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.reminders.markOfferAnswered()
        app.places.setEnabled(false)
        app.mapSurface = Blank
        app.mapCache = cache
        app.onlineMap.gate.answer = internet
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        runBlocking {
            app.database.journalDao().saveDay(today, 80, null)
            app.database.placeDao().set(PlaceTarget(today), Place(48.853, 2.3499), PlaceSource.AUTOMATIC, 10.0)
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun openMap() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        press("Voir la carte")
        waitFor("Dans cette zone")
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

    private fun press(text: String) = press(hasText(text, substring = true))
    private fun back() = scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `l'accord dit tout ce qui sort avant d'allumer, et couper efface`() {
        openMap()
        press(hasContentDescription("Fond de carte"))
        press("Coupée : la carte n’utilise pas Internet.")
        listOf("zones que tu regardes", "mots que tu cherches", "adresse IP", "OpenFreeMap", "Cloudflare", "EOX", "Photon", "Komoot", "28 km", "Jamais tes notes, tes textes, tes photos ni la liste de tes lieux").forEach(::waitFor)
        press("Annuler")
        assertFalse(app.onlineMap.state.value.allowed)
        press("Coupée : la carte n’utilise pas Internet.")
        press("Accepter")
        waitFor("Une image de 2016. Elle montre un quartier, pas une maison")
        waitFor("et 30 M")
        press("Image satellite")
        assertEquals(MapKind.SATELLITE, app.onlineMap.state.value.shown)
        press("Effacer")
        waitFor("C’est effacé")
        press("Les zones que tu regardes et les mots que tu cherches en ligne sortent du téléphone.")
        waitFor("Coupée")
        assertEquals(2, cache.erased)
        assertFalse(app.onlineMap.state.value.allowed)
        assertTrue("régler n'envoie rien", internet.requests.isEmpty())
    }

    @Test
    fun `les mentions exigees sont sur la carte, et s'ouvrent dans le navigateur`() {
        openMap()
        assertFalse("rien à citer hors ligne", isShown("OpenMapTiles"))
        app.onlineMap.accept()
        waitFor("OpenFreeMap © OpenMapTiles Data from OpenStreetMap")
        val text = compose.onAllNodes(hasText("OpenMapTiles", substring = true)).onFirst().fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val links = text.getLinkAnnotations(0, text.length).map { it.item as LinkAnnotation.Clickable }
        assertEquals(setOf("https://openfreemap.org", "https://www.openmaptiles.org/", "https://www.openstreetmap.org/copyright"), links.map { it.tag }.toSet())
        compose.runOnUiThread { links.first().let { it.linkInteractionListener!!.onClick(it) } }
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to "https://openfreemap.org", opened.action to opened.dataString)
        app.onlineMap.choose(MapKind.SATELLITE)
        waitFor("EOxCloudless https://cloudless.eox.at by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2016 & 2017)")
        app.onlineMap.refuse()
        waitUntilIdle { !isShown("EOxCloudless") }
    }

    @Test
    fun `une panne se dit, et Reessayer n'essaie qu'une fois`() {
        app.onlineMap.accept()
        openMap()
        internet.error = UnknownHostException()
        assertThrows(MapGateException::class.java) { app.onlineMap.gate.client.newCall(Request.Builder().url(MapServices.STREETS).build()).execute() }
        waitFor("Pas de réseau. La carte hors ligne prend le relais.")
        press("Réessayer")
        waitUntilIdle { !isShown("Pas de réseau") }
        assertEquals(1, internet.requests.size)
    }

    @Test
    fun `chercher en ligne - rien a la frappe, une demande au toucher, apres ce que le telephone sait`() {
        openMap()
        press("Chercher un lieu")
        compose.onNode(hasSetTextAction()).performTextReplacement("librairie")
        waitFor("Là où je suis")
        assertFalse("rien sans accord", isShown("en ligne"))
        app.onlineMap.accept()
        waitFor("Chercher « librairie » en ligne")
        compose.onNode(hasSetTextAction()).performTextReplacement("librairie pont")
        waitFor("Chercher « librairie pont » en ligne")
        assertTrue(internet.requests.isEmpty())
        press("Chercher « librairie pont » en ligne")
        waitFor("Quai Neuf, Paris, France")
        waitFor("les contributeurs d’OpenStreetMap")
        assertEquals(1, internet.requests.size)
        compose.onNode(hasSetTextAction()).performTextReplacement("librairie")
        waitFor("Chercher « librairie » en ligne")
        assertFalse("changer un mot oublie la réponse", isShown("Quai Neuf"))
        assertEquals(1, internet.requests.size)
        internet.status = 429
        press("Chercher « librairie » en ligne")
        waitFor("reçoit trop de demandes")
        internet.status = 200
        press("Réessayer")
        press("Librairie du Pont")
        waitUntilIdle { Blank.camera?.view?.center == Place(48.86, 2.35) }
        assertEquals(3, internet.requests.size)
        back()
    }
}
