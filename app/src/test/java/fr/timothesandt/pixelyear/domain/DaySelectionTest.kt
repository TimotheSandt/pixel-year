package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DaySelectionTest {
    private fun date(day: Int) = LocalDate.of(2026, 3, day)
    private val today = date(20)

    @Test
    fun `glisser dans les deux sens suit l'ordre des dates`() {
        val start = DaySelection(date(10), date(10))
        assertFalse("un seul jour ne suffit pas", start.isPeriod)
        val after = start.moveTo(date(12), today)
        assertEquals(listOf(date(10), date(12), 3), listOf(after.start, after.end, after.days))
        val before = after.moveTo(date(7), today)
        assertEquals("le jour de départ reste choisi", listOf(date(7), date(10), 4), listOf(before.start, before.end, before.days))
        assertTrue(before.isPeriod && date(8) in before && date(11) !in before)
    }

    @Test
    fun `jamais apres aujourd'hui`() {
        assertEquals(today, DaySelection(date(10), date(10)).moveTo(date(28), today).end)
    }

    @Test
    fun `reprendre une extremite ne bouge que celle-la, meme si elle depasse l'autre`() {
        val selection = DaySelection(date(12), date(8))
        val first = selection.holdingStart().moveTo(date(9), today)
        assertEquals(date(9) to date(12), first.start to first.end)
        val last = selection.holdingEnd().moveTo(date(15), today)
        assertEquals(date(8) to date(15), last.start to last.end)
        val crossed = selection.holdingStart().moveTo(date(18), today)
        assertEquals(date(12) to date(18), crossed.start to crossed.end)
        assertEquals("et elle revient", date(5), crossed.moveTo(date(5), today).start)
    }

    @Test
    fun `depuis une autre annee, c'est le bout le plus proche qui vient`() {
        val end = LocalDate.of(2026, 12, 28)
        val december = DaySelection(end, LocalDate.of(2026, 12, 31))
        val january = LocalDate.of(2027, 1, 3)
        val across = december.holdingNearest(january).moveTo(january, LocalDate.of(2027, 1, 10))
        assertEquals(end to january, across.start to across.end)
        assertTrue(across.leaves(2026) && across.leaves(2027))
        assertFalse(december.leaves(2026))
        val back = DaySelection(january, LocalDate.of(2027, 1, 5)).holdingNearest(end).moveTo(end, LocalDate.of(2026, 12, 31))
        assertEquals(end to LocalDate.of(2027, 1, 5), back.start to back.end)
        val long = DaySelection(LocalDate.of(2024, 3, 1), LocalDate.of(2026, 3, 1))
        val shorter = long.holdingNearest(LocalDate.of(2025, 11, 1)).moveTo(LocalDate.of(2025, 11, 1), today)
        assertEquals("plus d'un an", LocalDate.of(2024, 3, 1) to LocalDate.of(2025, 11, 1), shorter.start to shorter.end)
    }

    @Test
    fun `un bout avance ou recule sans croiser l'autre ni l'avenir`() {
        val selection = DaySelection(date(12), date(8))
        assertEquals(DaySelection(date(7), date(12)), selection.shift(-1, 0, today))
        assertEquals(DaySelection(date(8), date(19)), selection.shift(0, 7, today))
        assertEquals(null, selection.shift(0, 14, today))
        assertEquals(null, selection.shift(7, 0, today))
    }

    @Test
    fun `le tour ne passe jamais entre deux jours choisis`() {
        // Lundi 2 et mardi 3 mars : une colonne de deux pixels.
        val selection = DaySelection(date(2), date(3))
        val sides = border(selection, (1..31).map(::date), PixelGrid.WEEK_BLOCKS)
        assertEquals(
            setOf(
                date(2) to PixelSide.TOP, date(2) to PixelSide.LEFT, date(2) to PixelSide.RIGHT,
                date(3) to PixelSide.BOTTOM, date(3) to PixelSide.LEFT, date(3) to PixelSide.RIGHT,
            ),
            sides.toSet(),
        )
    }
}
