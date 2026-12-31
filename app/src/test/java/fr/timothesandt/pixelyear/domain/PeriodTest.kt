package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeriodTest {
    private val day = LocalDate.of(2026, 9, 16)

    private fun problem(start: LocalDate, end: LocalDate, score: Int? = 70, text: String? = null) =
        PeriodRules.problem(start, end, score, text, today = day)

    @Test
    fun `au moins deux jours, sans maximum`() {
        assertEquals(PeriodProblem.TOO_SHORT, problem(day, day))
        assertNull(problem(day.minusDays(1), day))
        assertNull("plusieurs années", problem(day.minusYears(12), day))
        assertEquals(2, PeriodRules.length(day.minusDays(1), day))
        assertEquals("d'une année à l'autre", 7, PeriodRules.length(LocalDate.of(2025, 12, 29), LocalDate.of(2026, 1, 4)))
    }

    @Test
    fun `jamais a venir, et une note ou un texte`() {
        assertEquals(PeriodProblem.IN_FUTURE, problem(day, day.plusDays(1)))
        assertEquals(PeriodProblem.EMPTY, problem(day.minusDays(3), day, score = null, text = "  "))
        assertNull(problem(day.minusDays(3), day, score = null, text = "Vacances"))
    }

    @Test
    fun `deux periodes se chevauchent des qu'elles partagent un jour`() {
        fun overlap(start: Int, end: Int) =
            PeriodRules.overlap(day.withDayOfMonth(10), day.withDayOfMonth(12), day.withDayOfMonth(start), day.withDayOfMonth(end))
        assertTrue(overlap(12, 14) && overlap(8, 10) && overlap(1, 30) && overlap(11, 12))
        assertFalse("bout à bout", overlap(13, 14) || overlap(8, 9))
    }
}
