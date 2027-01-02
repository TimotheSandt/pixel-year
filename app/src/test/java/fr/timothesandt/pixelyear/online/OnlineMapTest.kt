package fr.timothesandt.pixelyear.online

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AppSettings
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupFile
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class OnlineMapTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val cache = FakeMapCache()
    private val internet = FakeMapService(FOUND)
    private val online = OnlineMap(app) { cache }.also { it.gate.answer = internet }
    private val lyon = Place(45.764, 4.8357)
    private val street = "https://tiles.openfreemap.org/planet/20261227_080001_pt/14/8299/5635.pbf"
    private val image = MapServices.SATELLITE.replace("{z}", "13").replace("{y}", "2817").replace("{x}", "4149")

    @After
    fun tearDown() = app.database.close()

    private fun ask(address: String, change: Request.Builder.() -> Unit = {}) = online.gate.client.newCall(Request.Builder().url(address).apply(change).build()).execute()
    private fun refused(address: String, change: Request.Builder.() -> Unit = {}) {
        val sent = internet.requests.size
        val error = assertThrows(address, MapGateException::class.java) { ask(address, change) }
        assertNull("refusé par l'app, pas par le réseau", error.failure)
        assertEquals("rien n'est parti", sent, internet.requests.size)
    }

    @Test
    fun `coupee au depart, aucune demande ne part, meme vers un service connu`() {
        assertEquals(OnlineMapState(allowed = false), online.state.value)
        assertFalse(online.state.value.isLive)
        listOf(MapServices.STREETS, street, image).forEach(::refused)
        assertEquals(OnlineSearch.Failed(MapFailure.DOWN), runBlocking { online.search("gare", lyon) })
        assertTrue(internet.requests.isEmpty())
    }

    @Test
    fun `acceptee, chaque fond ne joint que son service, et la carte hors ligne aucun`() {
        online.accept()
        ask(MapServices.STREETS).close()
        ask(street).close()
        refused(image)
        online.choose(MapKind.SATELLITE)
        ask(image).close()
        refused(street)
        online.choose(MapKind.OFFLINE)
        refused(street)
        refused(image)
        assertEquals(3, internet.requests.size)
        assertTrue("la recherche reste possible", runBlocking { online.search("gare", null) } is OnlineSearch.Found)
    }

    @Test
    fun `une adresse inconnue est refusee avant la connexion`() {
        online.accept()
        listOf(
            "https://example.org/planet", "https://tiles.openfreemap.org.example.org/planet", "https://openfreemap.org/planet", "https://127.0.0.1/planet",
            "https://demotiles.maplibre.org/style.json", "https://photon.komoot.io.example.org/api/?q=a",
        ).forEach(::refused)
        assertNull("un style étranger n'arrête pas la carte", online.state.value.failure)
        // Le bon service, mais pas ce que la carte a le droit d'y demander.
        listOf(
            "http://tiles.openfreemap.org/planet", "https://tiles.openfreemap.org:8443/planet", "https://tiles.openfreemap.org/styles/liberty",
            "https://tiles.openfreemap.org/planet?note=8", "https://tiles.openfreemap.org/planet/../fonts/a.pbf",
        ).forEach {
            refused(it)
            assertEquals("la personne le voit", MapFailure.DOWN, online.state.value.failure)
            online.retry()
        }
        refused(MapServices.STREETS) { post("x".toRequestBody()) }
    }

    @Test
    fun `l'image satellite - seulement 2016, et pas de trop pres`() {
        online.accept()
        online.choose(MapKind.SATELLITE)
        refused(image.replace("s2cloudless_3857", "s2cloudless-2024_3857"))
        online.retry()
        refused(image.replace("/13/", "/14/"))
    }

    @Test
    fun `rien dans une demande ne decrit le telephone ni la personne`() {
        online.accept()
        ask(street) {
            header("User-Agent", "MapLibre Android/35 (arm64-v8a)")
            header("If-None-Match", "abc")
            header("Cookie", "a=b")
        }.close()
        assertEquals(mapOf("User-Agent" to "PixelYear", "If-None-Match" to "abc"), internet.requests.single().headers.toMap())
    }

    @Test
    fun `une panne arrete tout, sans nouvel essai avant que la personne le demande`() {
        online.accept()
        val large = ByteArray(4_000_001)
        listOf(
            FakeMapService(error = UnknownHostException()) to MapFailure.NO_NETWORK,
            FakeMapService(429) to MapFailure.TOO_MANY,
            FakeMapService(503) to MapFailure.DOWN,
            FakeMapService(302) to MapFailure.DOWN,
            FakeMapService(200, large) to MapFailure.UNREADABLE,
        ).forEach { (broken, failure) ->
            online.gate.answer = broken
            val error = assertThrows(IOException::class.java) { ask(street) }
            assertEquals("MapLibre réessaie sans fin après une erreur de réseau : il n'en voit jamais", MapGateException::class.java, error.javaClass)
            assertEquals(failure, online.state.value.failure)
            assertNull(assertThrows(MapGateException::class.java) { ask(street) }.failure)
            assertEquals("plus rien ne part", 1, broken.requests.size)
            online.retry()
        }
        online.gate.answer = internet
        internet.status = 404
        ask(street).close()
        assertNull("un carré absent n'est pas une panne", online.state.value.failure)
    }

    @Test
    fun `un reseau qui ne repond jamais est une panne, une demande abandonnee non`() {
        online.accept()
        online.gate.answer = Interceptor { chain ->
            while (!chain.call().isCanceled()) Thread.sleep(5)
            throw IOException("Canceled")
        }
        val abandoned = online.gate.client.newCall(Request.Builder().url(street).build())
        thread { Thread.sleep(100); abandoned.cancel() }
        assertThrows(IOException::class.java) { abandoned.execute() }
        assertNull("la carte a seulement bougé", online.state.value.failure)
        val patient = online.gate.client.newBuilder().callTimeout(200, TimeUnit.MILLISECONDS).build()
        assertThrows(IOException::class.java) { patient.newCall(Request.Builder().url(street).build()).execute() }
        assertEquals(MapFailure.NO_NETWORK, online.state.value.failure)
    }

    @Test
    fun `un carre quitte apres 28 secondes d'attente n'arrete pas la carte, un delai depasse si`() {
        online.accept()
        fun leaveAfter(seconds: Long, client: OkHttpClient = online.gate.client) {
            var now = 0L
            online.gate.clock = { now }
            online.gate.answer = Interceptor { chain ->
                now = TimeUnit.SECONDS.toNanos(seconds)
                chain.call().cancel()
                throw IOException("Canceled")
            }
            assertThrows(IOException::class.java) { client.newCall(Request.Builder().url(street).build()).execute() }
        }
        leaveAfter(28)
        assertNull("la carte a seulement bougé", online.state.value.failure)
        leaveAfter(3_600, online.gate.client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build())
        assertNull("sans délai, rien ne peut le dépasser", online.state.value.failure)
        leaveAfter(30)
        assertEquals(MapFailure.NO_NETWORK, online.state.value.failure)
    }

    @Test
    fun `chercher - une demande, avec les mots, la langue et un coin de carte arrondi`() {
        online.accept()
        val found = runBlocking { online.search("  café de la gare ", lyon) } as OnlineSearch.Found
        val url = internet.requests.single().url
        assertEquals("photon.komoot.io", url.host)
        assertEquals(mapOf("q" to "café de la gare", "lang" to "fr", "limit" to "10", "lat" to "45.875", "lon" to "4.875"), url.queryParameterNames.associateWith { url.queryParameter(it) })
        assertEquals("le même coin pour tout le voisinage", PlaceFinder.coarse(lyon), PlaceFinder.coarse(Place(45.99, 4.76)))
        assertEquals(
            listOf(
                OnlinePlace("Café de la Gare", "3 Place Exemple, 1000 Ville, Pays", Place(50.5, 4.25), 17.0),
                OnlinePlace("Rue Haute", "1000 Ville, Pays", Place(50.6, 4.5), 16.0),
            ),
            found.places,
        )
        runBlocking { online.search("gare", null) }
        assertEquals(setOf("q", "lang", "limit"), internet.requests.last().url.queryParameterNames)
    }

    @Test
    fun `une reponse illisible, enorme ou absente se dit, et n'arrete pas la carte`() {
        online.accept()
        fun failure(change: FakeMapService.() -> Unit): MapFailure {
            internet.change()
            return (runBlocking { online.search("gare", null) } as OnlineSearch.Failed).failure
        }
        assertEquals(MapFailure.UNREADABLE, failure { body = "<html>".toByteArray() })
        assertEquals(MapFailure.UNREADABLE, failure { body = """{"features":[{"geometry":{}}]}""".toByteArray() })
        assertEquals(MapFailure.UNREADABLE, failure { body = ByteArray(4_000_001) { ' '.code.toByte() } })
        assertEquals(MapFailure.TOO_MANY, failure { status = 429 })
        assertEquals(MapFailure.DOWN, failure { status = 403 })
        assertEquals(MapFailure.NO_NETWORK, failure { error = IOException() })
        assertNull(online.state.value.failure)
    }

    @Test
    fun `les textes du service sont bornes, et un lieu impossible est ecarte`() {
        fun place(properties: String, at: String = "[4.0,50.0]") = """{"geometry":{"coordinates":$at},"properties":$properties}"""
        val body = """{"features":[${place("""{"name":"${"a".repeat(500)}\u202e\n","type":"autre"}""")},${place("{}")},${place("""{"name":"x"}""", "[4.0,95.0]")},${place("""{"name":5,"street":"Quai"}""")}]}"""
        val read = MapServices.FINDER.read(body)
        assertEquals(listOf("a".repeat(120), "Quai"), read.map { it.title })
        assertEquals(15.0, read.first().zoom, 0.0)
        assertThrows(JSONException::class.java) { MapServices.FINDER.read("[]") }
    }

    @Test
    fun `couper efface ce qui etait garde, et l'accord ne revient pas tout seul`() {
        online.accept()
        online.choose(MapKind.SATELLITE)
        assertTrue(OnlineMap(app) { cache }.state.value.isLive)
        cache.works = false
        online.refuse()
        assertEquals(1, cache.erased)
        refused(image)
        val later = OnlineMap(app) { cache }
        assertFalse(later.state.value.allowed)
        cache.works = true
        later.finishErasing()
        assertEquals("l'effacement interrompu se termine à la carte suivante", 0, later.cacheSize())
        later.finishErasing()
        assertEquals(2, cache.erased)
    }

    @Test
    fun `l'accord et le fond choisi ne sont pas dans l'export`() {
        fun export() = runBlocking { BackupFile.write(Backup(app.database.backupDao().readAll(), AppSettings())) }
        val before = export()
        online.accept()
        online.choose(MapKind.SATELLITE)
        assertEquals(before, export())
    }

    private companion object {
        const val FOUND = """{"type":"FeatureCollection","features":[
            {"geometry":{"coordinates":[4.25,50.5]},"properties":{"name":"Café de la Gare","housenumber":"3","street":"Place Exemple","postcode":"1000","city":"Ville","country":"Pays","type":"house"}},
            {"geometry":{"coordinates":[4.5,50.6]},"properties":{"name":"Rue Haute","postcode":"1000","city":"Ville","country":"Pays","type":"street"}},
            {"geometry":{"coordinates":[4.6,50.6]},"properties":{"name":"Rue Haute","postcode":"1000","city":"Ville","country":"Pays","type":"street"}}]}"""
    }
}
