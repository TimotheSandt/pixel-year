package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year

class YearCalendarTest {
    @Test
    fun `jours restants, annees bissextiles comprises`() {
        assertEquals(364, YearCalendar.daysRemaining(LocalDate.of(2026, 1, 1)))
        assertEquals(365, YearCalendar.daysRemaining(LocalDate.of(2028, 1, 1)))
        assertEquals(306, YearCalendar.daysRemaining(LocalDate.of(2028, 2, 29)))
        assertEquals(306, YearCalendar.daysRemaining(LocalDate.of(2026, 2, 28)))
        assertEquals(1, YearCalendar.daysRemaining(LocalDate.of(2026, 12, 30)))
        assertEquals(0, YearCalendar.daysRemaining(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun `la grille contient chaque jour une fois, du lundi au dimanche`() {
        for (year in 2000..2060) {
            val weeks = YearCalendar.weeks(year)
            assertTrue(weeks.all { it.size == 7 })
            weeks.forEach { week ->
                week.forEachIndexed { row, day ->
                    if (day != null) assertEquals(DayOfWeek.of(row + 1), day.dayOfWeek)
                }
            }
            val expected = (1..Year.of(year).length()).map { LocalDate.ofYearDay(year, it) }
            assertEquals(expected, weeks.flatten().filterNotNull())
            assertTrue(weeks.first().any { it != null } && weeks.last().any { it != null })
        }
    }

    @Test
    fun `2026 commence un jeudi et tient sur 53 semaines, 2028 sur 53, 2012 sur 54`() {
        assertEquals(listOf(null, null, null, LocalDate.of(2026, 1, 1)), YearCalendar.weeks(2026).first().take(4))
        assertEquals(53, YearCalendar.weeks(2026).size)
        assertEquals(53, YearCalendar.weeks(2028).size)
        assertEquals(54, YearCalendar.weeks(2012).size)
    }
}
