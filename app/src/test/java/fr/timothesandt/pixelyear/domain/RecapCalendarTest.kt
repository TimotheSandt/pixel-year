package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class RecapCalendarTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun keys(seen: String, today: String) = RecapCalendar.finished(day(seen), day(today)).map { it.key }

    @Test
    fun `un mois finit le lendemain de son dernier jour, une annee apres son mois de decembre`() {
        assertEquals(emptyList<String>(), keys("2026-02-27", "2026-02-28"))
        assertEquals(listOf("2026-02"), keys("2026-02-27", "2026-03-01"))
        assertEquals("bissextile : le 29 n'est pas fini", emptyList<String>(), keys("2028-02-27", "2028-02-29"))
        assertEquals(listOf("2026-12", "2026"), keys("2026-12-30", "2027-01-01"))
        assertEquals("déjà vu", emptyList<String>(), keys("2026-12-31", "2027-01-20"))
        assertEquals("plusieurs mois manqués", listOf("2026-11", "2026-12", "2026", "2027-01"), keys("2026-11-15", "2027-02-03"))
        assertEquals("horloge reculée", emptyList<String>(), keys("2027-03-01", "2027-01-01"))
    }

    @Test
    fun `la fin de journee a 4 h retarde la fin du mois`() {
        val end = DayEnd(4)
        fun finished(now: String) = RecapCalendar.finished(day("2026-12-30"), end.dayOf(LocalDateTime.parse(now))).map { it.key }
        assertEquals("à 3 h 59, c'est encore le 31", emptyList<String>(), finished("2027-01-01T03:59"))
        assertEquals(listOf("2026-12", "2026"), finished("2027-01-01T04:00"))
    }

    @Test
    fun `l'IA ne rattrape que le dernier mois et la derniere annee`() {
        val finished = RecapCalendar.finished(day("2025-10-15"), day("2027-03-02"))
        assertEquals(17 + 2, finished.size)
        assertEquals(listOf(RecapScope.Month(YearMonth.of(2027, 2)), RecapScope.Year(2026)), RecapCalendar.toWrite(finished))
        assertEquals(emptyList<RecapScope>(), RecapCalendar.toWrite(emptyList()))
    }

    @Test
    fun `dans une phrase`() {
        assertEquals(listOf("d’avril 2026", "de 2026", "depuis le début"), listOf(RecapScope.Month(YearMonth.of(2026, 4)), RecapScope.Year(2026), RecapScope.All).map { it.inText })
    }
}
