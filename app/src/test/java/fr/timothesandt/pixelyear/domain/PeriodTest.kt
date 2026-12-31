package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PeriodTest {
    private val day = LocalDate.of(2026, 9, 16)

    private fun problem(start: LocalDate, end: LocalDate, hasContent: Boolean = true) =
        PeriodRules.problem(start, end, hasContent, today = day)

    @Test
    fun `au moins deux jours, sans maximum`() {
        assertEquals(PeriodProblem.TOO_SHORT, problem(day, day))
        assertNull(problem(day.minusDays(1), day))
        assertNull("plusieurs années", problem(day.minusYears(12), day))
        assertEquals(2, PeriodRules.length(day.minusDays(1), day))
        assertEquals("d'une année à l'autre", 7, PeriodRules.length(LocalDate.of(2025, 12, 29), LocalDate.of(2026, 1, 4)))
    }

    @Test
    fun `jamais a venir, et jamais vide`() {
        assertEquals(PeriodProblem.IN_FUTURE, problem(day, day.plusDays(1)))
        assertEquals(PeriodProblem.EMPTY, problem(day.minusDays(3), day, hasContent = false))
    }
}
