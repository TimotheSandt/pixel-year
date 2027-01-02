package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StoryRulesTest {
    private val first = LocalDate.of(2026, 1, 1)
    private fun day(number: Int, score: Int, period: Boolean = false) = ScoredDay(first.plusDays(number.toLong()), score, period)

    @Test
    fun `les plus longues suites, toutes celles a egalite, et rien sous trois jours`() {
        fun dates(vararg numbers: Int) = numbers.map { first.plusDays(it.toLong()) }
        assertEquals(listOf(3, 3), longestStreaks(dates(0, 1, 2, 5, 6, 7, 9)).map { it.days })
        assertEquals(listOf(4), longestStreaks(dates(0, 1, 2, 5, 6, 7, 8)).map { it.days })
        assertEquals(emptyList<Streak>(), longestStreaks(dates(0, 1, 5)))
        assertEquals(emptyList<Streak>(), longestStreaks(emptyList()))
    }

    @Test
    fun `une saison a partir de cinq jours, et jamais seule`() {
        fun inMonth(month: Int, days: Int, score: Int) = List(days) { ScoredDay(LocalDate.of(2026, month, it + 1), score) }
        assertEquals(listOf(Season.WINTER, Season.SUMMER), seasons(inMonth(1, 3, 40) + inMonth(12, 2, 60) + inMonth(7, 5, 80) + inMonth(4, 4, 90)).map { it.key })
        assertEquals("janvier et décembre ensemble", 48, seasons(inMonth(1, 3, 40) + inMonth(12, 2, 60) + inMonth(7, 5, 80)).first().average)
        assertEquals(0, seasons(inMonth(7, 30, 80) + inMonth(1, 4, 80)).size)
    }

    @Test
    fun `remonter se compte depuis la premiere journee basse`() {
        // Basse, encore basse, revenue le 3e jour ; puis dès le lendemain ; puis en deux jours.
        val days = listOf(day(0, 20), day(1, 30), day(2, 50), day(3, 70), day(4, 20), day(5, 65), day(6, 10), day(7, 50), day(8, 90))
        val found = checkNotNull(Recoveries.of(days, 60))
        assertEquals(listOf(3, 1, 2), found.all.map { it.days })
        assertEquals("quatre journées basses, trois passes", 4, found.lows.size)
        assertEquals(20, found.average)
        assertEquals(first, found.longest.low)
        assertEquals(false, found.open)
        assertNull("deux fois ne suffisent pas", Recoveries.of(days.take(6), 60))
        assertTrue(checkNotNull(Recoveries.of(days + day(9, 10), 60)).open)
    }

    @Test
    fun `un long silence ou une periode ne comptent pas comme une remontee`() {
        val silent = listOf(day(0, 20), day(1, 70), day(2, 20), day(3, 70), day(4, 20), day(20, 70))
        assertNull(Recoveries.of(silent, 60))
        assertNotNull(Recoveries.of(silent.dropLast(1) + day(5, 70), 60))
        assertNull(Recoveries.of(silent.dropLast(1) + day(5, 70, period = true), 60))
        assertNull("une moyenne basse n'est pas un retour", Recoveries.of(silent.dropLast(1) + day(5, 70), 30))
    }

    @Test
    fun `un contraste demande cinq jours de chaque cote, et le lendemain de vrais lendemains`() {
        val days = List(20) { day(it, if (it % 4 == 0) 30 else 70) }
        val chosen = days.filter { it.score == 30 }.map { it.date }.toSet()
        assertEquals(-40, checkNotNull(Contrast.of(days, chosen)).gap)
        assertNull(Contrast.of(days, chosen.take(4).toSet()))
        assertNull(Contrast.of(days.take(8), chosen))
        val next = checkNotNull(Contrast.nextDay(days, chosen))
        assertEquals("les lendemains des jours à 3,0 sont à 7,0", 70 to 5, next.withAverage to next.with.size)
        assertEquals("le premier jour n'a pas de veille", 19, next.with.size + next.without.size)
    }

    @Test
    fun `deux categories ensemble a partir de vingt jours communs`() {
        val work = List(20) { day(it, 20 + it * 3) }
        val rest = List(20) { day(it, 90 - it * 3) }
        val found = categoriesTogether(mapOf(1L to work, 2L to rest)).single()
        assertEquals(-1.0, found.link, 0.001)
        assertEquals(20, found.dates.size)
        assertEquals(0, categoriesTogether(mapOf(1L to work, 2L to rest.drop(1))).size)
        assertEquals("toujours pareil : aucun lien", 0.0, categoriesTogether(mapOf(1L to work, 2L to rest.map { it.copy(score = 50) })).single().link, 0.0)
    }

    @Test
    fun `deux annees se comparent aux memes dates`() {
        val now = List(30) { day(it, 60) }
        val before = List(365) { ScoredDay(LocalDate.of(2025, 1, 1).plusDays(it.toLong()), if (it < 30) 50 else 90) }
        val both = checkNotNull(TwoYears.of(now, before, first.plusDays(29)))
        assertEquals(60 to 50, both.nowAverage to both.beforeAverage)
        assertEquals(1 to 1, both.months.size to both.better)
        assertNull(TwoYears.of(now.take(19), before, first.plusDays(29)))
        assertNull(TwoYears.of(now, before.take(19), first.plusDays(29)))
        assertNull(TwoYears.of(now, emptyList(), first.plusDays(29)))
    }
}
