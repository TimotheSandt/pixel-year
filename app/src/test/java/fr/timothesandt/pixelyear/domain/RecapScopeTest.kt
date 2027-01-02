package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class RecapScopeTest {
    private val march = RecapScope.Month(YearMonth.of(2026, 3))

    @Test
    fun `la cle se relit, et rien d'autre ne passe pour une cle`() {
        mapOf("2026-03" to march, "2026" to RecapScope.Year(2026), "tout" to RecapScope.All).forEach { (key, scope) ->
            assertEquals(key, scope.key)
            assertEquals(scope, RecapScope.of(key))
        }
        listOf("", "2026-13", "2026-3", "26", "Tout", "2026-03-01", "abcd").forEach { assertNull(it, RecapScope.of(it)) }
    }

    @Test
    fun `les titres et les jours`() {
        assertEquals(listOf("Mars 2026", "2026", "Depuis le début"), listOf(march, RecapScope.Year(2026), RecapScope.All).map { it.title })
        assertTrue(LocalDate.of(2026, 3, 31) in march && LocalDate.of(2026, 4, 1) !in march && LocalDate.of(2025, 3, 31) !in march)
        assertTrue(LocalDate.of(2026, 12, 31) in RecapScope.Year(2026) && LocalDate.of(2027, 1, 1) !in RecapScope.Year(2026))
        assertTrue("février bissextile", LocalDate.of(2028, 2, 29) in RecapScope.Month(YearMonth.of(2028, 2)))
    }

    @Test
    fun `finie le lendemain de son dernier jour, jamais pour tout`() {
        assertFalse(march.isOver(LocalDate.of(2026, 3, 31)))
        assertTrue(march.isOver(LocalDate.of(2026, 4, 1)))
        assertFalse(RecapScope.Year(2026).isOver(LocalDate.of(2026, 12, 31)))
        assertTrue(RecapScope.Year(2026).isOver(LocalDate.of(2027, 1, 1)))
        assertFalse(RecapScope.Month(YearMonth.of(2028, 2)).isOver(LocalDate.of(2028, 2, 29)))
        assertFalse(RecapScope.All.isOver(LocalDate.of(2999, 1, 1)))
    }
}
