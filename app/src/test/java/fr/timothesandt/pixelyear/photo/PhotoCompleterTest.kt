package fr.timothesandt.pixelyear.photo

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.SearchReason
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.PhotoMatch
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoCompleterTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val day = LocalDate.of(2026, 9, 16)
    private val completer get() = app.photoCompleter

    private val library = object : PhotoLibrary {
        val photos = mutableListOf<LibraryPhoto>()
        var searches = 0
        var access = PhotoAccess.FULL
        override fun access() = access
        override fun videoAccess() = PhotoAccess.FULL
        override fun showsPlaces() = true
        override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> {
            searches++
            return photos.filter { it.moment >= from && it.moment < to }
        }
        var thumbnail: ((String) -> Bitmap)? = null
        override suspend fun thumbnail(address: String, side: Int): Bitmap = thumbnail?.invoke(address) ?: PhotoFiles.read(app, address.toUri(), side)
    }

    @Before
    fun setUp() {
        app.photoLibrary = library
        app.videoReader = FakeVideos
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun close() = app.database.close()

    /** La même [scene] avec une autre [grain] : deux images d'une rafale. */
    private fun photo(name: String, scene: Int, grain: Int = 0, model: String = "Pixel 8", at: LocalDateTime = day.atTime(14, 0)): LibraryPhoto {
        val (shapes, noise) = Random(scene) to Random(grain)
        val (width, height) = 480 to 360
        val colors = List(12) { Color.rgb(shapes.nextInt(256), shapes.nextInt(256), shapes.nextInt(256)) }
        val image = createBitmap(width, height)
        for (y in 0 until height) for (x in 0 until width) {
            val base = colors[x / 120 + y / 120 * 4]
            val by = noise.nextInt(-3, 4)
            image.setPixel(x, y, Color.rgb((Color.red(base) + by).coerceIn(0, 255), (Color.green(base) + by).coerceIn(0, 255), (Color.blue(base) + by).coerceIn(0, 255)))
        }
        val file = File(app.cacheDir, name)
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).run {
            setAttribute(ExifInterface.TAG_MODEL, model)
            setLatLong(48.85, 2.35)
            saveAttributes()
        }
        val moment = at.atZone(ZoneId.systemDefault()).toInstant()
        return LibraryPhoto("file://${file.path}", moment, moment, dimensions = width to height)
    }

    /** Ajoute [photo] comme le faisait la v1 : sans rien garder de l'original. */
    private fun addAsBefore(vararg photos: LibraryPhoto, date: LocalDate = day) {
        runBlocking { app.photos.add(date, photos.map { it.address }) }
        app.database.openHelper.writableDatabase.run {
            execSQL("DELETE FROM media_info")
            execSQL("UPDATE photos SET to_complete = 1")
        }
    }

    private fun search(again: Boolean = false) = runBlocking { completer.start(again).join() }
    private fun remaining() = runBlocking { completer.remaining.first() }
    private fun photos() = runBlocking { app.database.photoDao().all() }
    private fun modelOf(index: Int) = runBlocking { app.database.mediaInfoDao().find(photos()[index].file) }?.camera

    @Test
    fun `l'original est retrouve dans une rafale, et l'image gardee ne change pas`() {
        val burst = List(4) { photo("r$it.jpg", scene = 1, grain = it, model = "Image $it") }
        addAsBefore(burst[2])
        library.photos += burst
        val before = app.photos.file(photos().single()).readBytes()
        search()
        assertEquals("Image 2", modelOf(0))
        assertEquals(emptyList<Any>(), remaining())
        assertEquals(listOf(false), photos().map { it.toComplete })
        assertTrue(before.contentEquals(app.photos.file(photos().single()).readBytes()))
        assertNull(completer.progress.value)
    }

    @Test
    fun `sans l'original, une image presque identique est seulement proposee`() {
        addAsBefore(photo("a.jpg", scene = 1, grain = 1))
        val near = photo("b.jpg", scene = 1, grain = 2, model = "Voisine")
        library.photos += listOf(near, photo("c.jpg", scene = 9))
        search()
        val media = remaining().single()
        assertEquals(SearchState.TO_CHOOSE to near.address, media.state to media.candidates)
        assertNull("rien n'est repris", modelOf(0))
        runBlocking { completer.reject(media) }
        assertEquals(SearchState.NOT_FOUND, remaining().single().state)
        runBlocking { completer.ignoreNotFound() }
        search(again = true)
        assertEquals("plus jamais cherchée", SearchState.IGNORED, remaining().single().state)
    }

    @Test
    fun `la personne choisit entre deux copies de la meme image`() {
        val own = photo("a.jpg", scene = 3, model = "Un")
        addAsBefore(own)
        val other = File(app.cacheDir, "b.jpg").also { File(app.cacheDir, "a.jpg").copyTo(it, overwrite = true) }
        ExifInterface(other).run { setAttribute(ExifInterface.TAG_MODEL, "Deux"); saveAttributes() }
        library.photos += listOf(own, own.copy(address = "file://${other.path}"))
        search()
        val media = remaining().single()
        assertEquals(2, media.candidates!!.lines().size)
        runBlocking { completer.choose(media.file, "file://${other.path}") }
        assertEquals("Deux", modelOf(0))
        assertEquals(0, remaining().size)
    }

    @Test
    fun `une photo d'une autre annee est retrouvee aussi`() {
        val old = photo("vieille.jpg", scene = 5, at = day.minusYears(3).atTime(9, 0))
        addAsBefore(old)
        library.photos += old
        search()
        assertEquals("Pixel 8", modelOf(0))
    }

    @Test
    fun `une vignette trompeuse n'ecarte pas l'original`() {
        val own = photo("a.jpg", scene = 3)
        addAsBefore(own)
        library.photos += own
        // Celle d'avant une retouche : mêmes proportions, autre image.
        library.thumbnail = { createBitmap(128, 96).apply { eraseColor(Color.BLACK) } }
        search()
        assertEquals("Pixel 8", modelOf(0))
    }

    @Test
    fun `loin dans le temps, seule une vignette aux mauvaises proportions est verifiee`() {
        val old = photo("vieille.jpg", scene = 5, at = day.minusYears(3).atTime(9, 0))
        addAsBefore(old)
        library.photos += old
        library.thumbnail = { createBitmap(160, 160).apply { eraseColor(Color.BLACK) } }
        search()
        assertEquals("Pixel 8", modelOf(0))
    }

    @Test
    fun `chaque introuvable dit pourquoi`() {
        fun reasonWith(vararg photos: LibraryPhoto): SearchReason? {
            library.photos.clear()
            library.photos += photos
            search(again = true)
            return remaining().single().also { assertEquals(SearchState.NOT_FOUND, it.state) }.reason
        }
        addAsBefore(photo("a.jpg", scene = 1))
        assertEquals(SearchReason.NO_PHOTO, reasonWith())
        assertEquals(SearchReason.NO_SAME_SHAPE, reasonWith(photo("b.jpg", scene = 2).copy(dimensions = 480 to 480)))
        assertEquals(SearchReason.NO_LOOKALIKE, reasonWith(photo("b.jpg", scene = 2)))
        library.access = PhotoAccess.PARTIAL
        assertEquals(SearchReason.PARTIAL_ACCESS, reasonWith(photo("b.jpg", scene = 2)))
        library.access = PhotoAccess.FULL
        app.photos.file(photos().single()).writeText("abîmée")
        assertEquals(SearchReason.UNREADABLE, reasonWith(photo("b.jpg", scene = 2)))
    }

    @Test
    fun `une ressemblante refusee n'est plus jamais reproposee`() {
        addAsBefore(photo("a.jpg", scene = 1, grain = 1))
        library.photos += photo("b.jpg", scene = 1, grain = 2)
        search()
        runBlocking { completer.reject(remaining().single()) }
        search(again = true)
        assertEquals(SearchState.NOT_FOUND to SearchReason.REJECTED, remaining().single().let { it.state to it.reason })
    }

    @Test
    fun `choisie a la main, l'image gardee ne change pas, et cela s'annule`() {
        addAsBefore(photo("a.jpg", scene = 1))
        search()
        val stored = photos().single()
        val before = app.photos.file(stored).readBytes()
        val other = photo("autre.jpg", scene = 2, model = "Choisi")
        runBlocking {
            assertEquals(PhotoMatch.Verdict.OTHER, completer.compare(stored.file, other.address))
            assertEquals(PhotoMatch.Verdict.SAME, completer.compare(stored.file, photo("a.jpg", scene = 1).address))
            completer.choose(stored.file, other.address)
        }
        assertEquals("Choisi", modelOf(0))
        assertEquals(1, runBlocking { app.database.placeDao().observeMedia(day).first() }.size)
        assertEquals(0, remaining().size)
        assertTrue(before.contentEquals(app.photos.file(photos().single()).readBytes()))
        runBlocking { completer.undo(checkNotNull(completer.lastChoice.value)) }
        assertNull(modelOf(0))
        assertNull(completer.lastChoice.value)
        assertEquals(SearchState.NOT_FOUND to SearchReason.NO_PHOTO, remaining().single().let { it.state to it.reason })
    }

    @Test
    fun `avec l'image aussi, l'ancienne copie reste tant qu'on peut annuler`() {
        addAsBefore(photo("a.jpg", scene = 1), photo("b.jpg", scene = 2))
        val (first, second) = photos()
        val before = app.photos.file(first).readBytes()
        val other = photo("autre.jpg", scene = 3, model = "Choisi")
        runBlocking { completer.choose(first.file, other.address, withImage = true) }
        val replaced = photos().first()
        assertEquals("même place", first.id, replaced.id)
        assertEquals("Choisi", modelOf(0))
        assertTrue(app.photos.file(first).isFile)
        runBlocking { completer.undo(checkNotNull(completer.lastChoice.value)) }
        assertEquals(first, photos().first())
        assertTrue(before.contentEquals(app.photos.file(first).readBytes()))
        assertFalse(app.photos.file(replaced).exists())
        runBlocking {
            completer.choose(first.file, other.address, withImage = true)
            completer.choose(second.file, other.address)
        }
        assertFalse("plus d'annulation : elle part", app.photos.file(first).exists())
        assertEquals(listOf("Choisi", "Choisi"), List(2, ::modelOf))
    }

    @Test
    fun `un original illisible ne change rien`() {
        addAsBefore(photo("a.jpg", scene = 1))
        val stored = photos().single()
        val broken = File(app.cacheDir, "casse.jpg").apply { writeText("rien") }
        runBlocking {
            assertTrue(runCatching { completer.choose(stored.file, "file://${broken.path}", withImage = true) }.isFailure)
            assertTrue(runCatching { completer.choose(stored.file, "file://${app.cacheDir}/absente.jpg") }.isFailure)
        }
        assertEquals(listOf(stored), photos())
        assertEquals(1, remaining().size)
    }

    @Test
    fun `annuler apres avoir retire la photo ne la fait pas revenir`() {
        addAsBefore(photo("a.jpg", scene = 1))
        search()
        runBlocking {
            completer.choose(photos().single().file, photo("b.jpg", scene = 2).address)
            app.photos.remove(photos())
            completer.undo(checkNotNull(completer.lastChoice.value))
        }
        assertEquals(0, remaining().size)
        assertEquals(0, photos().size)
    }

    @Test
    fun `seulement les anciennes - une nouvelle n'est jamais cherchee, meme sans lieu`() {
        val recent = photo("n.jpg", scene = 6)
        library.photos += recent
        runBlocking { app.photos.add(day, listOf(recent.address)) }
        app.database.openHelper.writableDatabase.execSQL("DELETE FROM media_info")
        search(again = true)
        assertEquals(0, library.searches)
        assertEquals(0, remaining().size)
    }

    @Test
    fun `interrompue, la recherche reprend ou elle en etait`() {
        val all = List(3) { photo("s$it.jpg", scene = 20 + it, model = "Scene $it") }
        addAsBefore(*all.toTypedArray())
        app.photoLibrary = object : PhotoLibrary by library {
            override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> {
                // Arrêtée pendant la deuxième.
                if (library.searches == 1) completer.cancel()
                return library.between(from, to)
            }
        }
        library.photos += all
        search()
        assertEquals(2, remaining().size)
        assertEquals("aucune n'est classée à tort", listOf(null, null), remaining().map { it.state })
        app.photoLibrary = library
        search()
        assertEquals(listOf("Scene 0", "Scene 1", "Scene 2"), List(3, ::modelOf))
    }

    @Test
    fun `periode et video - la video dit tout elle-meme`() {
        val file = File(app.cacheDir, "v.mp4").apply { writeBytes(FakeVideos.mp4()) }
        runBlocking { app.photos.savePeriod(PeriodEntity(start = day, end = day.plusDays(3), text = "Mer"), emptyMap(), listOf("file://${file.path}", photo("p.jpg", scene = 7).also { library.photos += it }.address)) }
        app.database.openHelper.writableDatabase.run {
            execSQL("DELETE FROM media_info")
            execSQL("UPDATE period_photos SET to_complete = 1")
        }
        search()
        val (video, picture) = runBlocking { app.database.periodDao().all() }.single().photos
        assertEquals(listOf(false, false), listOf(video, picture).map { it.toComplete })
        runBlocking {
            assertEquals(1080 to 1920, app.database.mediaInfoDao().find(video.file)?.dimensions)
            assertEquals("Pixel 8", app.database.mediaInfoDao().find(picture.file)?.camera)
        }
    }

    @Test
    fun `une video copiee sans son lieu le retrouve dans l'original, a quelques octets pres`() {
        app.videoReader = object : VideoReader by FakeVideos {
            override fun fields(file: File) = FakeVideos.fields(file) - setOf("Latitude", "Longitude")
        }
        val original = File(app.cacheDir, "o.mp4").apply { writeBytes(FakeVideos.mp4()) }
        val hidden = File(app.cacheDir, "h.mp4").apply {
            writeBytes(original.readBytes().toString(Charsets.ISO_8859_1).replace(FakeVideos.PLACE, "0".repeat(FakeVideos.PLACE.length)).toByteArray(Charsets.ISO_8859_1))
        }
        fun entry(file: File) = photo("x.jpg", scene = 1).copy(address = "file://${file.path}", duration = 12_000, size = file.length())
        addAsBefore(entry(hidden))
        library.photos += entry(original)
        search()
        assertEquals(48.8584, runBlocking { app.database.mediaInfoDao().find(photos().single().file) }!!.place!!.latitude, 0.0)
    }

    @Test
    fun `une copie disparue ou abimee ne bloque pas les autres`() {
        val good = photo("bonne.jpg", scene = 8)
        addAsBefore(photo("perdue.jpg", scene = 9), good)
        app.photos.file(photos().first()).writeText("abîmée")
        library.photos += good
        search()
        assertEquals("Pixel 8", modelOf(1))
        assertEquals(SearchState.NOT_FOUND, remaining().single().state)
    }
}
