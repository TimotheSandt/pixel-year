package fr.timothesandt.pixelyear.place

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Une toute petite carte au bon format. [change] l'abîme. */
fun mapFile(app: PixelYearApplication, name: String = "mayotte-shortbread-1.0.mbtiles", change: (SQLiteDatabase) -> Unit = {}): File {
    val file = File(app.cacheDir, name).apply { delete() }
    SQLiteDatabase.openOrCreateDatabase(file, null).use { base ->
        base.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
        base.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        mapOf(
            "format" to "pbf", "minzoom" to "0", "maxzoom" to "14", "bounds" to "44.6,-13.4,45.6,-12.1",
            "json" to """{"vector_layers":[{"id":"ocean"},{"id":"streets"},{"id":"place_labels"}]}""",
        ).forEach { (key, value) -> base.execSQL("INSERT INTO metadata VALUES (?, ?)", arrayOf(key, value)) }
        base.execSQL("INSERT INTO tiles VALUES (10, 640, 475, x'1f8b')")
        change(base)
    }
    return file
}

@RunWith(AndroidJUnit4::class)
class RegionsTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val folder = File(app.filesDir, "regions")
    private val regions = Regions(app)

    @Before
    fun setUp() = ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)

    @After
    fun close() = app.database.close()

    private fun add(file: File) = add(Uri.fromFile(file))
    private fun add(from: Uri): RegionFailure? = runBlocking {
        regions.add(from).join()
        assertNull("plus de progression une fois fini", regions.copying.value)
        regions.failure.value
    }

    private fun serve(input: () -> InputStream): Uri = Uri.parse("content://essai/carte").also { shadowOf(app.contentResolver).registerInputStreamSupplier(it, input) }
    private fun nothingKept() {
        assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
        assertEquals(emptyList<Region>(), regions.all.value)
    }

    @Test
    fun `une carte ajoutee est copiee, relue au lancement suivant, puis supprimee`() {
        val file = mapFile(app)
        assertNull(add(file))
        val region = regions.all.value!!.single()
        assertEquals(file.length(), region.bytes)
        assertEquals(1, region.land.size)
        assertTrue("l'original reste à la personne", file.exists())
        assertEquals(listOf(region.file.name), folder.list()!!.toList())
        val again = Regions(app)
        runBlocking { again.load().join() }
        assertEquals(listOf(region), again.all.value)
        runBlocking { again.delete(region).join() }
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        assertEquals(emptyList<Region>(), again.all.value)
    }

    @Test
    fun `une deuxieme carte s'ajoute aux premieres, meme juste apres le lancement`() {
        assertNull(add(mapFile(app)))
        val again = Regions(app)
        runBlocking { again.add(Uri.fromFile(mapFile(app, "corse-shortbread-1.0.mbtiles"))).join() }
        assertEquals(listOf("Corse", "Mayotte"), again.all.value!!.map { it.name })
        runBlocking { again.add(Uri.fromFile(mapFile(app))).join() }
        assertEquals("la même région remplace l'ancienne", listOf("Corse", "Mayotte"), again.all.value!!.map { it.name })
        assertEquals(2, folder.list()!!.size)
    }

    @Test
    fun `une page d'erreur enregistree a la place de la carte est refusee`() {
        assertEquals(RegionFailure.NOT_A_MAP, add(serve { ByteArrayInputStream("<html>403 Forbidden".toByteArray()) }))
        assertEquals(RegionFailure.NOT_A_MAP, add(serve { ByteArrayInputStream(ByteArray(0)) }))
        nothingKept()
    }

    @Test
    fun `une autre base, une carte coupee ou vide sont refusees`() {
        val broken = listOf<(SQLiteDatabase) -> Unit>(
            { it.execSQL("DROP TABLE tiles") },
            { it.execSQL("DELETE FROM tiles") },
            { it.execSQL("DROP TABLE metadata") },
            { it.execSQL("INSERT INTO metadata VALUES ('description', NULL)") },
            { it.execSQL("UPDATE metadata SET value = 'png' WHERE name = 'format'") },
        )
        broken.forEachIndexed { i, change -> assertEquals("cas $i", RegionFailure.NOT_A_MAP, add(mapFile(app, change = change))) }
        val cut = mapFile(app).readBytes().let { it.copyOf(it.size / 3) }
        assertEquals(RegionFailure.NOT_A_MAP, add(serve { ByteArrayInputStream(cut) }))
        nothingKept()
    }

    @Test
    fun `sans place libre, rien n'est copie`() {
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 1, 1)
        val bytes = mapFile(app).readBytes()
        assertEquals("taille inconnue d'avance", RegionFailure.NO_ROOM, add(serve { ByteArrayInputStream(bytes) }))
        nothingKept()
    }

    @Test
    fun `une lecture coupee ou un fichier disparu le disent`() {
        val bytes = mapFile(app).readBytes()
        val cut = {
            object : InputStream() {
                private var at = 0
                override fun read(): Int = if (at < 5000) bytes[at++].toInt() and 0xFF else throw IOException("coupé")
            }
        }
        assertEquals(RegionFailure.UNREADABLE, add(serve(cut)))
        assertEquals(RegionFailure.UNREADABLE, add(File(app.cacheDir, "absent.mbtiles")))
        nothingKept()
    }

    @Test
    fun `annuler ne garde rien`() = runBlocking {
        val bytes = mapFile(app).readBytes()
        val endless = object : InputStream() {
            private var at = 0
            override fun read(): Int = if (at < 16) bytes[at++].toInt() else 0
            override fun read(target: ByteArray, from: Int, count: Int): Int {
                if (at >= 16) return count
                target[from] = read().toByte()
                return 1
            }
        }
        val copy = regions.add(serve { endless })
        regions.copying.first { it != null }
        regions.cancel()
        copy.join()
        assertNull(regions.failure.value)
        nothingKept()
        assertNull("et on peut recommencer", add(mapFile(app)))
    }

    @Test
    fun `les restes d'une copie interrompue sont effaces au lancement`() {
        folder.mkdirs()
        File(folder, "reste.part").writeText("x")
        File(folder, "abimee.mbtiles").writeText("SQLite format 3\u0000abîmé")
        runBlocking { regions.load().join() }
        assertEquals(emptyList<Region>(), regions.all.value)
        assertFalse(File(folder, "reste.part").exists())
        assertTrue("ce qu'on ne comprend pas n'est pas effacé", File(folder, "abimee.mbtiles").exists())
    }
}
