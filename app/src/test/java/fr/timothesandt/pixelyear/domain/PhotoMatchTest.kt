package fr.timothesandt.pixelyear.domain

import fr.timothesandt.pixelyear.domain.PhotoMatch.Verdict
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoMatchTest {
    private val grey = IntArray(10_000) { 0x808080 }
    private fun changed(every: Int, by: Int) = IntArray(grey.size) { if (it % every == 0) grey[it] + by * 0x010101 else grey[it] }
    private fun verdict(other: IntArray) = PhotoMatch.verdict(PhotoMatch.difference(grey, other))

    @Test
    fun `seul un ecart de compression passe pour la meme image`() {
        assertEquals(Verdict.SAME, verdict(grey))
        assertEquals("un niveau sur trois pixels", Verdict.SAME, verdict(changed(3, 1)))
        assertEquals("le bruit d'une autre prise de vue", Verdict.CLOSE, verdict(changed(1, 2)))
        assertEquals("un seul détail différent, comme sur deux captures d'écran", Verdict.CLOSE, verdict(changed(5_000, 90)))
        assertEquals(Verdict.OTHER, verdict(changed(1, 40)))
        assertEquals("autres dimensions", Verdict.OTHER, PhotoMatch.verdict(PhotoMatch.difference(grey, IntArray(5))))
    }

    @Test
    fun `dimensions possibles, tournees ou non`() {
        assertTrue(PhotoMatch.fits(4000, 3000, 2048 to 1536, 2048))
        assertTrue(PhotoMatch.fits(4000, 3000, 1536 to 2048, 2048))
        assertFalse("recadrée", PhotoMatch.fits(4000, 2900, 2048 to 1536, 2048))
        assertTrue("plus petite, jamais agrandie", PhotoMatch.fits(900, 1200, 900 to 1200, 2048))
        assertFalse(PhotoMatch.fits(1800, 2400, 900 to 1200, 2048))
    }

    private fun segment(marker: Int, vararg content: Int): ByteArray =
        intArrayOf(0xFF, marker, 0, content.size + 2, *content).map { it.toByte() }.toByteArray()

    @Test
    fun `les informations ajoutees a un JPEG ne changent pas l'image`() {
        val start = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
        val table = segment(0xDB, 1, 2, 3)
        val scan = segment(0xDA, 9) + byteArrayOf(5, 6, 7)
        val bare = start + segment(0xE0, 1) + table + scan
        val dated = start + segment(0xE1, 4, 4, 4) + table + segment(0xFE, 8) + scan
        assertArrayEquals(table + scan, PhotoMatch.imageBytes(bare))
        assertArrayEquals(PhotoMatch.imageBytes(bare), PhotoMatch.imageBytes(dated))
        assertNull(PhotoMatch.imageBytes("pas une image".toByteArray()))
        assertNull("coupé", PhotoMatch.imageBytes(start + byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0x7F, 0x7F)))
        assertNull(PhotoMatch.imageBytes(ByteArray(0)))
    }
}
