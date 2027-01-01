package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TagRankingTest {
    private val ranking = File("src/main/assets/tag_vectors.bin").inputStream().use(TagRanking::read)

    @Test
    fun `memes cinq premiers que pendant les mesures, pour chaque texte et chaque photo`() {
        val data = ByteBuffer.wrap(checkNotNull(javaClass.getResource("/tag_ranking.bin")).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val (texts, photos) = data.int to data.int
        fun vectors(count: Int) = List(count) { FloatArray(768) { data.float } }
        val all = vectors(texts).map { vector -> { ranking.forText(vector) } } + vectors(photos).map { vector -> { ranking.forPhoto(vector) } }
        assertEquals(40, ranking.names.size)
        all.forEach { ranked -> assertEquals(List(5) { ranking.names[data.int] }, ranked().take(5)) }
    }

    @Test
    fun `un tag de la personne se classe avec les autres`() {
        val own = TagVector("Jardinage", FloatArray(768) { if (it == 3) 1f else 0f }, FloatArray(768) { if (it == 5) 1f else 0f })
        assertEquals("Jardinage", ranking.forText(own.text, listOf(own)).first())
        assertEquals("Jardinage", ranking.forPhoto(own.photo, listOf(own)).first())
        assertEquals(41, ranking.forText(own.text, listOf(own)).size)
    }

    @Test
    fun `plusieurs classements se melangent a tour de role`() {
        assertEquals(listOf("a", "x", "b", "c"), TagRanking.merge(listOf(listOf("a", "b", "c"), listOf("x", "a")), 4))
        assertEquals(emptyList<String>(), TagRanking.merge(emptyList()))
        assertEquals(5, TagRanking.merge(listOf(List(9) { "$it" })).size)
    }

    @Test
    fun `vecteurs de longueur un, et tailles differentes refusees`() {
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), TagRanking.normalize(floatArrayOf(3f, 4f)), 1e-6f)
        assertArrayEquals(floatArrayOf(0f, 0f), TagRanking.normalize(floatArrayOf(0f, 0f)), 0f)
        assertThrows(IllegalArgumentException::class.java) { ranking.forText(floatArrayOf(1f)) }
    }
}
