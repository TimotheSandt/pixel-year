package fr.timothesandt.pixelyear.widget

import fr.timothesandt.pixelyear.data.DaySummary
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WidgetDataTest {
    private val today = LocalDate.of(2026, 9, 16)

    private fun day(date: String, score: Int?, manual: Boolean = false) =
        DaySummary(LocalDate.parse(date), score, manuallyMemorable = manual)

    private fun data(vararg days: DaySummary) = WidgetData.of(today, days.toList(), MemorableThresholds())

    @Test
    fun `sans aucune note`() {
        val data = data()
        assertEquals(106, data.daysLeft)
        assertNull(data.year.stats)
        assertNull(data.lastMemorable)
        assertEquals(List(12) { null }, data.monthAverages)
    }

    @Test
    fun `l'annee en cours seulement, sauf pour le dernier jour memorable`() {
        val data = data(day("2025-12-31", 95), day("2026-01-01", 40), day("2026-01-02", 51), day("2026-03-01", 60))
        assertEquals("2025-12-31", data.lastMemorable!!.date.toString())
        assertEquals(0, data.memorableCount)
        assertEquals(listOf(46, null, 60), data.monthAverages.take(3))
        assertEquals(60, data.year.stats!!.highest.score)
    }

    @Test
    fun `les jours a venir sont ignores`() {
        val data = data(day("2026-09-16", 92), day("2026-12-25", 100, manual = true))
        assertEquals("2026-09-16", data.lastMemorable!!.date.toString())
        assertEquals(1, data.memorableCount)
        assertEquals(92, data.year.stats!!.highest.score)
    }

    @Test
    fun `une periode memorable compte une fois, a son dernier jour`() {
        fun period(id: Long, start: Int, end: Int, star: Boolean = true) =
            PeriodRecord(PeriodEntity(id, today.withDayOfMonth(start), today.withDayOfMonth(end), 50, manuallyMemorable = star))
        val data = WidgetData.of(
            today, listOf(day("2026-09-05", 95)), MemorableThresholds(),
            periods = listOf(period(1, 2, 6), period(2, 7, 9, star = false), period(3, 20, 25)),
        )
        assertEquals(1L, (data.lastMemorable as MemorablePeriod).record.period.id)
        assertEquals("la journée et la période, pas celle à venir", 2, data.memorableCount)
    }
}
