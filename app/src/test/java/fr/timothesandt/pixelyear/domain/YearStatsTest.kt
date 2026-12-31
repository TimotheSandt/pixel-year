package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class YearStatsTest {
    private fun day(date: String, score: Int) = ClosedDay(LocalDate.parse(date), score)

    @Test
    fun `sans journee close dans l'annee, pas de statistiques`() {
        assertNull(YearStats.of(2026, emptyList()))
        assertNull(YearStats.of(2026, listOf(day("2025-12-31", 80))))
    }

    @Test
    fun `moyenne, plus haut et plus bas avec leurs dates`() {
        val stats = YearStats.of(
            2026,
            listOf(day("2026-07-18", 97), day("2026-03-03", 6), day("2026-01-01", 50), day("2027-01-01", 100)),
        )!!
        assertEquals(51.0, stats.average, 0.0001)
        assertEquals(Extreme(97, listOf(LocalDate.of(2026, 7, 18))), stats.highest)
        assertEquals(Extreme(6, listOf(LocalDate.of(2026, 3, 3))), stats.lowest)
    }

    @Test
    fun `une note extreme atteinte plusieurs fois garde toutes ses dates, triees`() {
        val stats = YearStats.of(2026, listOf(day("2026-05-02", 80), day("2026-02-01", 80)))!!
        val dates = listOf(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 5, 2))
        assertEquals(Extreme(80, dates), stats.highest)
        assertEquals(Extreme(80, dates), stats.lowest)
    }
}
