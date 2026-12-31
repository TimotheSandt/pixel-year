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
