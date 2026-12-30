package fr.timothesandt.pixelyear.ui.memorable

import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearRecord
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MemorableDaysTest {
    private fun day(date: String, score: Int?, manual: Boolean = false) =
        DayEntity(LocalDate.parse(date), score, manuallyMemorable = manual)

    private val days = listOf(
        day("2025-06-01", 95),
        day("2026-02-14", 41, manual = true),
        day("2026-03-03", 6),
        day("2026-06-21", 93),
        day("2026-07-18", 97, manual = true),
        day("2026-08-01", 50),
        day("2026-09-01", null, manual = true),
    )

    private fun dates(filter: MemorableFilter, thresholds: MemorableThresholds = MemorableThresholds()) =
        memorableDays(days, thresholds).filter(filter::accepts).map { it.day.date.toString() }

    @Test
    fun `du plus recent au plus ancien, sans les jours ordinaires`() {
        assertEquals(
            listOf("2026-09-01", "2026-07-18", "2026-06-21", "2026-03-03", "2026-02-14", "2025-06-01"),
            dates(MemorableFilter.ALL),
        )
    }

    @Test
    fun `filtres`() {
        assertEquals(listOf("2026-07-18", "2026-06-21", "2025-06-01"), dates(MemorableFilter.HIGH))
        assertEquals(listOf("2026-03-03"), dates(MemorableFilter.LOW))
        assertEquals(listOf("2026-09-01", "2026-07-18", "2026-02-14"), dates(MemorableFilter.MANUAL))
    }

    @Test
    fun `les seuils regles s'appliquent`() {
        assertEquals(listOf("2026-07-18"), dates(MemorableFilter.HIGH, MemorableThresholds(high = 96)))
        assertEquals(listOf("2026-03-03", "2026-02-14"), dates(MemorableFilter.LOW, MemorableThresholds(low = 41)))
    }

    @Test
    fun `les records se calculent par annee, et pas sur une seule note`() {
        val records = memorableDays(days, MemorableThresholds()).associate { it.day.date.toString() to it.record }
        assertEquals(YearRecord.HIGHEST, records["2026-07-18"])
        assertEquals(YearRecord.LOWEST, records["2026-03-03"])
        assertEquals(null, records["2026-06-21"])
        assertEquals(null, records["2025-06-01"])
    }
}
