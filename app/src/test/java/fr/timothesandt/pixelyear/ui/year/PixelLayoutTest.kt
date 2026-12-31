package fr.timothesandt.pixelyear.ui.year

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PixelLayoutTest {
    private val width = 358f

    private fun layout(year: Int, mode: YearMode) = PixelLayout(year, mode, width, dp = 1f)

    @Test
    fun `chaque jour a son pixel, dans la largeur, sans chevauchement`() {
        for (mode in YearMode.entries) for (year in listOf(2012, 2026, 2027, 2028)) {
            val layout = layout(year, mode)
            val days = (1..layout.size).map { LocalDate.ofYearDay(year, it) }
            assertEquals(if (year % 4 == 0) 366 else 365, days.size)
            assertEquals(days.size, days.map { layout.boxOf(it) }.distinct().size)
            days.forEach { day ->
                val box = layout.boxOf(day)
                assertTrue(box.left >= 0 && box.right <= width + 0.01f && box.bottom <= layout.height + 0.01f)
                assertEquals(day, layout.dayAt(box.left + box.width / 2, box.top + box.height / 2))
            }
        }
    }

    @Test
    fun `semaines - lundi en haut, trois blocs de quatre mois`() {
        val layout = layout(2026, YearMode.WEEKS)
        fun top(month: Int, day: Int) = layout.boxOf(LocalDate.of(2026, month, day)).top
        fun left(month: Int, day: Int) = layout.boxOf(LocalDate.of(2026, month, day)).left
        assertEquals("deux lundis du même bloc", top(1, 5), top(4, 27), 0.01f)
        assertTrue("dimanche sous lundi, même semaine", top(1, 11) > top(1, 5) && left(1, 11) == left(1, 5))
        assertEquals("mai repart à gauche", left(1, 1), left(5, 1), 0.01f)
        assertTrue(top(5, 1) > top(4, 26))
        assertEquals(12, layout.monthLabels.size)
    }

    @Test
    fun `mois - une colonne par mois, un jour par ligne`() {
        val layout = layout(2026, YearMode.MONTHS)
        val march3 = layout.boxOf(LocalDate.of(2026, 3, 3))
        assertEquals(march3.left, layout.boxOf(LocalDate.of(2026, 3, 31)).left, 0.01f)
        assertEquals(march3.top, layout.boxOf(LocalDate.of(2026, 12, 3)).top, 0.01f)
        val april30 = layout.boxOf(LocalDate.of(2026, 4, 30))
        assertNull("pas de 31 avril", layout.dayAt(april30.left + 1, april30.bottom + 5))
    }

    @Test
    fun `hors de la grille, aucun jour`() {
        assertNull(layout(2026, YearMode.WEEKS).dayAt(-5f, 30f))
        assertNull(layout(2026, YearMode.WEEKS).dayAt(100f, 5f))
    }
}
