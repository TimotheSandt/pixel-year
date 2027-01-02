package fr.timothesandt.pixelyear.download

import android.app.DownloadManager
import android.content.Context
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.LocalAi
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.domain.DepartmentFile
import fr.timothesandt.pixelyear.domain.DetailedMap
import fr.timothesandt.pixelyear.domain.DownloadRules
import fr.timothesandt.pixelyear.place.mapFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class DownloadsTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val fetcher = FakeFetcher()
    private val downloads = ready(app.downloads)
    private val model = File(app.cacheDir, "bon").apply { writeBytes(ByteArray(1_000) { 7 }) }
    private val tags get() = app.localAi.model.expected.downloadable

    private fun ready(one: Downloads) = one.apply {
        fetcher = this@DownloadsTest.fetcher
        pause = 5
        free = { 10_000_000_000 }
    }

    @Before
    fun setUp() {
        app.localAi.model.expect(model)
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun close() = app.database.close()

    private fun waitFor(id: String, from: Downloads = downloads, wanted: (Downloads.State?) -> Boolean) = runBlocking { withTimeout(10_000) { from.states.first { wanted(it[id]) }[id] } }
    private fun done(id: String, from: Downloads = downloads) = waitFor(id, from) { it == null }
    private fun failure(id: String) = (waitFor(id) { it is Downloads.State.Failed } as Downloads.State.Failed).why
    private fun copy(of: File = model) = File(app.cacheDir, "recu-${System.nanoTime()}").also { of.copyTo(it) }

    @Test
    fun `avance, se coupe, reprend, puis installe l'IA sans laisser de copie`() {
        downloads.start(tags, mobileData = false)
        assertEquals(FakeFetcher.Asked(tags.address, "IA des tags", false), fetcher.asked.single())
        fetcher.now[1] = Fetched.Running(400, 1_000)
        waitFor(tags.id) { it == Downloads.State.Running(400, 1_000) }
        fetcher.now[1] = Fetched.Running(400, 1_000, Waiting.NETWORK)
        waitFor(tags.id) { it == Downloads.State.Running(400, 1_000, Waiting.NETWORK) }
        downloads.start(tags, mobileData = true)
        assertEquals("un second toucher ne double rien", 1, fetcher.asked.size)
        val received = copy()
        fetcher.finish(1, received)
        done(tags.id)
        assertEquals(ModelFile.State.Ready(1_000), app.localAi.model.state.value)
        assertFalse(received.exists())
        assertEquals(listOf(1L), fetcher.removed)
    }

    @Test
    fun `un fichier a la mauvaise empreinte est efface, et on peut recommencer`() {
        val wrong = File(app.cacheDir, "faux").apply { writeBytes(ByteArray(1_000) { 8 }) }
        fetcher.first = { Fetched.Done(copy(if (it == 0) wrong else model)) }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.WRONG_FILE, failure(tags.id))
        assertEquals(ModelFile.State.Absent(), app.localAi.model.state.value)
        assertEquals("rien ne reste", emptyList<File>(), app.filesDir.walkTopDown().filter { it.isFile && it.length() == 1_000L }.toList())
        downloads.start(tags, mobileData = false)
        done(tags.id)
        assertEquals(ModelFile.State.Ready(1_000), app.localAi.model.state.value)
    }

    @Test
    fun `sans la place, rien n'est demande`() {
        downloads.free = { tags.room - 1 }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.NO_ROOM, failure(tags.id))
        assertEquals(emptyList<FakeFetcher.Asked>(), fetcher.asked)
        assertTrue(tags.room > tags.bytes + DownloadRules.MARGIN)
    }

    @Test
    fun `annuler efface ce qui etait arrive`() {
        downloads.start(tags, mobileData = true)
        assertTrue(fetcher.asked.single().mobileData)
        waitFor(tags.id) { it is Downloads.State.Running }
        downloads.cancel(tags.id)
        done(tags.id)
        assertEquals(listOf(1L), fetcher.removed)
        ready(Downloads(app)).resume()
        assertEquals("rien à reprendre au lancement suivant", emptyMap<String, Downloads.State>(), downloads.states.value)
    }

    @Test
    fun `l'app fermee puis rouverte finit l'installation`() {
        // Parti d'une app qui s'est arrêtée : il ne reste que son numéro.
        app.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().putLong(tags.id, 7).commit()
        fetcher.finish(7, copy())
        val again = ready(Downloads(app))
        again.resume()
        runBlocking { withTimeout(10_000) { app.localAi.model.state.first { it is ModelFile.State.Ready } } }
        done(tags.id, again)
        assertTrue(fetcher.asked.isEmpty())
        assertTrue(app.getSharedPreferences("downloads", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test
    fun `un refus du site se retente deux fois, pas plus`() {
        fetcher.first = { Fetched.Failed(DownloadFailure.SITE) }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.SITE, failure(tags.id))
        assertEquals(3, fetcher.asked.size)
        fetcher.first = { Fetched.Failed(DownloadFailure.INTERRUPTED) }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.INTERRUPTED, failure(tags.id))
        assertEquals(4, fetcher.asked.size)
        fetcher.first = { null }
        downloads.start(tags, mobileData = false)
        waitFor(tags.id) { it == Downloads.State.Failed(DownloadFailure.UNAVAILABLE) }
    }

    @Test
    fun `arrive mais pas range, le fichier reste, et reessayer ne telecharge rien`() {
        val full = object : Installer {
            var blocked = true
            var discarded = 0
            override fun owns(id: String) = true
            override suspend fun install(id: String, file: File): DownloadFailure? = if (blocked) throw java.io.IOException("plein") else null.also { file.delete() }
            override suspend fun discard(id: String) { discarded++ }
        }
        downloads.installers = { listOf(full) }
        val received = copy()
        fetcher.first = { Fetched.Done(received) }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.NOT_STORED, failure(tags.id))
        assertTrue(received.exists() && downloads.isArrived(tags.id))
        // Même sans la place d'un nouveau téléchargement.
        downloads.free = { 0 }
        full.blocked = false
        downloads.start(tags, mobileData = false)
        done(tags.id)
        assertEquals(1, fetcher.asked.size)

        full.blocked = true
        downloads.free = { 10_000_000_000 }
        val second = copy()
        fetcher.first = { Fetched.Done(second) }
        downloads.start(tags, mobileData = false)
        assertEquals(DownloadFailure.NOT_STORED, failure(tags.id))
        downloads.cancel(tags.id)
        done(tags.id)
        assertEquals(false to 1, second.exists() to full.discarded)
    }

    @Test
    fun `reprendre un fichier a l'instant ou il finit n'est jamais ignore`() {
        fetcher.first = { Fetched.Done(copy()) }
        repeat(40) { round ->
            downloads.start(tags, mobileData = false)
            done(tags.id)
            assertEquals(round + 1, fetcher.asked.size)
        }
    }

    @Test
    fun `arrete juste apres le rangement, c'est fini et non interrompu`() {
        val mayotte = app.downloadLists.maps.single { it.matches("mayotte") }.asDownload()
        fetcher.first = { Fetched.Done(copy(mapFile(app))) }
        downloads.start(mayotte, mobileData = false)
        done(mayotte.id)
        fetcher.first = { Fetched.Done(copy()) }
        downloads.start(tags, mobileData = false)
        done(tags.id)
        // Android dit encore « terminé », mais le fichier n'est plus là : il est déjà rangé.
        listOf(mayotte.id, tags.id).forEachIndexed { index, id ->
            app.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().putLong(id, 90L + index).commit()
            fetcher.finish(90L + index, File(app.cacheDir, "parti"))
        }
        val again = ready(Downloads(app))
        again.resume()
        listOf(mayotte.id, tags.id).forEach { id -> runBlocking { withTimeout(10_000) { while (id in app.getSharedPreferences("downloads", Context.MODE_PRIVATE).all) kotlinx.coroutines.delay(5) } } }
        assertEquals(emptyMap<String, Downloads.State>(), again.states.value.filterValues { it is Downloads.State.Failed })
        assertEquals(1, app.regions.all.value!!.size)
    }

    @Test
    fun `deux cartes n'ont jamais le meme nom, car l'une remplacerait l'autre`() {
        val maps = app.downloadLists.maps
        assertEquals(emptyList<String>(), maps.groupBy { it.name }.filterValues { it.size > 1 }.values.flatten().map { it.id })
    }

    @Test
    fun `une carte et un departement se rangent, un mauvais contenu est refuse`() {
        val maps = app.downloadLists.maps
        val mayotte = maps.single { it.matches("mayotte") }.asDownload()
        fetcher.first = { Fetched.Done(copy(mapFile(app))) }
        downloads.start(mayotte, mobileData = false)
        done(mayotte.id)
        assertEquals(listOf("Mayotte"), app.regions.all.value!!.map { it.name })

        val page = File(app.cacheDir, "page").apply { writeText("<html>403 Forbidden") }
        fetcher.first = { Fetched.Done(copy(page)) }
        downloads.start(mayotte, mobileData = false)
        assertEquals(DownloadFailure.WRONG_FILE, failure(mayotte.id))
        assertEquals("l'ancienne reste", 1, app.regions.all.value!!.size)
        assertEquals(1, File(app.filesDir, "regions").list()!!.size)

        val rhone = app.downloadLists.addresses.single { it.code == "69" }.asDownload()
        val csv = "numero;rep;nom_voie;code_postal;code_insee;nom_commune;lon;lat\n18;;Rue Neuve;69002;69382;Lyon;4.8357;45.7640\n"
        val zipped = File(app.cacheDir, "69").also { file -> GZIPOutputStream(file.outputStream()).use { it.write(csv.toByteArray()) } }
        fetcher.first = { Fetched.Done(copy(zipped)) }
        downloads.start(rhone, mobileData = false)
        done(rhone.id)
        assertEquals(listOf("69"), app.addressFiles.state.value.departments.map { it.code })
        // Le bon format, mais pas le département demandé ; puis un fichier coupé.
        val ain = app.downloadLists.addresses.single { it.code == "01" }.asDownload()
        downloads.start(ain, mobileData = false)
        assertEquals(DownloadFailure.WRONG_FILE, failure(ain.id))
        zipped.writeBytes(zipped.readBytes().let { it.copyOf(it.size - 6) })
        downloads.start(rhone, mobileData = false)
        assertEquals(DownloadFailure.WRONG_FILE, failure(rhone.id))
        assertEquals(listOf("69"), app.addressFiles.state.value.departments.map { it.code })
    }

    @Test
    fun `les listes se cherchent en francais, sans accents`() {
        val maps = app.downloadLists.maps
        assertTrue(maps.size > 300)
        assertEquals(maps.size, maps.map { it.id }.toSet().size)
        assertEquals("Albanie", maps.single { it.id == DetailedMap.PREFIX + "europe/albania/albania" }.name)
        assertTrue("un pays découpé montre ses régions", maps.count { it.matches("allemagne") } > 10)
        assertEquals(listOf("France"), maps.filter { it.matches("bretagne") }.map { it.parent })
        assertTrue(maps.any { it.matches("reunion") } && maps.any { it.matches("Albanie") } && maps.any { it.matches("albania") })
        assertNull(DetailedMap.of("../secret\t12\t\tA\tB"))
        assertEquals(listOf("2A", "2B"), app.downloadLists.addresses.filter { it.matches("corse") }.map { it.code })
        assertNull(DepartmentFile.of("69\tx\tRhône"))
    }

    @Test
    fun `Android recoit l'adresse, le Wi-Fi seul, et rien sur le telephone`() {
        val id = PhoneFetcher(app).start(LocalAi.MODEL.download, "IA des tags", mobileData = false)!!
        val request = shadowOf(shadowOf(app.getSystemService<DownloadManager>()).getRequest(id))
        assertEquals(LocalAi.MODEL.download, request.uri.toString())
        assertEquals(false, request.allowedOverMetered)
        assertEquals(false, request.allowedOverRoaming)
        assertEquals(listOf("User-Agent" to "PixelYear"), request.requestHeaders.map { it.first to it.second })
        assertEquals(DownloadManager.Request.VISIBILITY_VISIBLE, request.notificationVisibility)
    }
}
