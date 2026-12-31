package fr.timothesandt.pixelyear.photo

import android.database.MatrixCursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class PhotoLibraryTest {
    private fun read(sdk: Int, vararg rows: Array<Any?>) =
        MediaStoreLibrary.read(MatrixCursor(MediaStoreLibrary.columns(sdk)).apply { rows.forEach(::addRow) }) { "photo/$it" }

    @Test
    fun `favori ou non, d'apres la galerie`() {
        val photos = read(30, arrayOf(1L, 5_000L, 9L, 1), arrayOf(2L, 6_000L, 9L, 0), arrayOf(3L, 7_000L, 9L, null))
        assertEquals(listOf(true, false, false), photos.map { it.favorite })
        assertEquals("l'ordre ne change pas", listOf("photo/1", "photo/2", "photo/3"), photos.map { it.address })
    }

    @Test
    fun `avant Android 11, la colonne n'est pas demandee et rien n'est favori`() {
        assertEquals(false, "is_favorite" in MediaStoreLibrary.columns(29))
        val photo = read(29, arrayOf(1L, null, 9L)).single()
        assertEquals(false, photo.favorite)
        assertEquals("sans prise de vue, l'arrivée", Instant.ofEpochSecond(9), photo.moment)
    }
}
