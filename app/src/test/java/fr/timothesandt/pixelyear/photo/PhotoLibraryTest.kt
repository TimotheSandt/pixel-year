package fr.timothesandt.pixelyear.photo

import android.database.MatrixCursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class PhotoLibraryTest {
    private fun read(sdk: Int, vararg rows: Array<Any?>, video: Boolean = false) =
        MediaStoreLibrary.read(MatrixCursor(MediaStoreLibrary.columns(sdk, video)).apply { rows.forEach(::addRow) }) { "photo/$it" }

    @Test
    fun `favori ou non, d'apres la galerie`() {
        val photos = read(30, arrayOf(1L, 5_000L, 9L, 50L, 4000, 3000, 1), arrayOf(2L, 6_000L, 9L, 50L, 4000, 3000, 0), arrayOf(3L, 7_000L, 9L, 50L, 4000, 3000, null))
        assertEquals(listOf(true, false, false), photos.map { it.favorite })
        assertEquals("l'ordre ne change pas", listOf("photo/1", "photo/2", "photo/3"), photos.map { it.address })
    }

    @Test
    fun `avant Android 11, la colonne n'est pas demandee et rien n'est favori`() {
        assertEquals(false, "is_favorite" in MediaStoreLibrary.columns(29, video = false))
        val photo = read(29, arrayOf(1L, null, 9L, 50L, 4000, 3000)).single()
        assertEquals(false, photo.favorite)
        assertEquals("sans prise de vue, l'arrivée", Instant.ofEpochSecond(9), photo.moment)
    }

    @Test
    fun `une video garde sa taille entiere et sa duree, une photo est reduite`() {
        val large = 3L * 1024 * 1024 * 1024
        val video = read(30, arrayOf(1L, 5_000L, 9L, large, 0, null, 12_000L, 1), video = true).single()
        assertEquals(12_000L, video.duration)
        assertEquals(large, video.copySize)
        assertEquals(true, video.favorite)
        val photo = read(30, arrayOf(1L, 5_000L, 9L, 8_000_000L, 4000, 3000, 0)).single()
        assertEquals(null, photo.duration)
        assertEquals(1024L * 1024, photo.copySize)
        assertEquals("inconnues pour la vidéo", listOf(null, 4000 to 3000), listOf(video, photo).map { it.dimensions })
    }
}
