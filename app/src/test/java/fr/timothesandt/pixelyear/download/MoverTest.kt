package fr.timothesandt.pixelyear.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class MoverTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val bytes = ByteArray(1_003) { (it % 251).toByte() }
    private val source by lazy { folder.newFile("source").apply { writeBytes(bytes) } }

    /** Un dossier existant refuse le renommage, comme entre deux stockages. */
    private fun target(content: ByteArray = ByteArray(0)) = File(folder.root, "cible").apply { writeBytes(content) }

    @Test
    fun `une coupure a n'importe quel moment se reprend sans rien perdre`() {
        for (kept in listOf(1_003, 900, 300, 100, 0)) {
            val from = folder.newFile().apply { writeBytes(bytes.copyOf(kept)) }
            // La cible a sa taille entière et la fin déjà passée ; le reste est à zéro.
            val to = target(ByteArray(bytes.size) { if (it >= kept) bytes[it] else 0 })
            val steps = mutableListOf<Long>()
            Mover.move(from, to, piece = 100, onProgress = steps::add)
            assertArrayEquals("coupé à $kept", bytes, to.readBytes())
            assertFalse(from.exists())
            assertEquals(steps.sorted(), steps)
        }
    }

    @Test
    fun `jamais deux exemplaires entiers`() {
        var most = 0L
        val to = target(ByteArray(bytes.size))
        RandomAccessFile(source, "r").close()
        Mover.move(source, to, piece = 100) { done -> most = maxOf(most, source.length() + done) }
        assertEquals("rien de plus que le fichier", bytes.size.toLong(), most)
    }

    @Test
    fun `renomme quand c'est possible, et refuse une source vide ou absente`() {
        val to = File(folder.root, "ailleurs")
        Mover.move(source, to, piece = 100)
        assertArrayEquals(bytes, to.readBytes())
        assertFalse(source.exists())
        val other = File(folder.root, "autre")
        assertThrows(IOException::class.java) { Mover.move(File(folder.root, "absent"), other, 100) }
        assertThrows(IOException::class.java) { Mover.move(folder.newFile("vide"), other, 100) }
        assertTrue("fini avant la coupure", to.exists())
        Mover.move(File(folder.root, "absent"), to, 100)
        assertArrayEquals(bytes, to.readBytes())
    }
}
