package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodTest {
    @Test
    fun `chaque mot commence a sa borne`() {
        val expected = mapOf(
            0 to MoodLevel.BLACK, 14 to MoodLevel.BLACK,
            15 to MoodLevel.HARD, 34 to MoodLevel.HARD,
            35 to MoodLevel.MIXED, 49 to MoodLevel.MIXED,
            50 to MoodLevel.FAIR, 64 to MoodLevel.FAIR,
            65 to MoodLevel.GOOD, 79 to MoodLevel.GOOD,
            80 to MoodLevel.VERY_GOOD, 89 to MoodLevel.VERY_GOOD,
            90 to MoodLevel.EXCEPTIONAL, 100 to MoodLevel.EXCEPTIONAL,
        )
        expected.forEach { (score, level) -> assertEquals("note $score", level, MoodLevel.of(score)) }
        assertThrows(IllegalArgumentException::class.java) { MoodLevel.of(-1) }
    }

    @Test
    fun `les plages des mots couvrent toutes les notes, sans trou ni chevauchement`() {
        assertEquals((Score.MIN..Score.MAX).toList(), MoodLevel.entries.flatMap { it.scores })
        MoodLevel.entries.forEach { level -> level.scores.forEach { assertEquals("note $it", level, MoodLevel.of(it)) } }
    }

    @Test
    fun `le gradient passe exactement par les couleurs de la charte`() {
        val charte = listOf(
            "C8324F", "DD5247", "EE7540", "F59547", "F8B554", "F9D25C",
            "B9C968", "6FBE75", "45B97F", "42ADA0", "4A90FF",
        )
        assertEquals(charte, (0..100 step 10).map { hex(MoodGradient.colorOf(it)) })
    }

    @Test
    fun `entre deux points la couleur est interpolee`() {
        // Valeurs de la maquette.
        assertEquals("CC384D", hex(MoodGradient.colorOf(2)))
        assertEquals("5EBC79", hex(MoodGradient.colorOf(74)))
        assertEquals("4896EC", hex(MoodGradient.colorOf(98)))
        assertThrows(IllegalArgumentException::class.java) { MoodGradient.colorOf(101) }
    }

    @Test
    fun `l'encre est la plus contrastee et reste lisible sur toutes les notes`() {
        assertEquals(MoodGradient.WHITE_INK, MoodGradient.inkOn(MoodGradient.colorOf(0)))
        assertEquals(MoodGradient.DARK_INK, MoodGradient.inkOn(MoodGradient.colorOf(50)))
        assertEquals(MoodGradient.DARK_INK, MoodGradient.inkOn(MoodGradient.colorOf(100)))
        for (score in Score.MIN..Score.MAX) {
            val background = MoodGradient.colorOf(score)
            val contrast = MoodGradient.contrast(MoodGradient.inkOn(background), background)
            // 4,48 au pire, à la note 0,6 : le maximum possible avec les deux encres de la charte.
            assertTrue("note $score : contraste $contrast", contrast >= 4.45)
        }
    }

    private fun hex(color: Int) = "%06X".format(color and 0xFFFFFF)
}
