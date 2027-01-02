package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RecapTest {
    /** [count] jours de suite notés [score] à partir du 1er du mois. */
    private fun days(month: Int, count: Int, score: Int, from: Int = 1) =
        List(count) { ScoredDay(LocalDate.of(2026, month, from + it), score) }

    @Test
    fun `meilleur et pire mois, seulement parmi ceux assez notes`() {
        val recap = checkNotNull(MonthsRecap.of(days(1, 5, 60) + days(2, 4, 100) + days(3, 20, 40) + days(4, 1, 0)))
        assertEquals(listOf(1 to 60, 2 to 100, 3 to 40, 4 to 0), recap.months.map { it.month to it.average })
        assertEquals(listOf(1), recap.best.map { it.month })
        assertEquals(listOf(3), recap.worst.map { it.month })
    }

    @Test
    fun `mois a egalite - tous cites, et rien a comparer si tout est egal`() {
        val recap = checkNotNull(MonthsRecap.of(days(1, 5, 70) + days(5, 5, 70) + days(3, 5, 40)))
        assertEquals(listOf(1, 5), recap.best.map { it.month })
        assertNull(MonthsRecap.of(days(1, 5, 70) + days(5, 5, 70)))
        assertNull("un seul mois assez noté", MonthsRecap.of(days(1, 5, 70) + days(5, 4, 20)))
        assertNull(MonthsRecap.of(emptyList()))
    }

    @Test
    fun `evolution entre les deux moities des jours notes`() {
        val up = checkNotNull(Evolution.of(days(6, 5, 70) + days(1, 5, 40)))
        assertEquals(listOf(40, 70, 55), listOf(up.before, up.after, up.average))
        assertEquals(Trend.UP, up.trend)
        assertEquals(Trend.DOWN, Evolution.of(days(1, 5, 60) + days(2, 5, 55))?.trend)
        assertEquals("moins d'un demi-point", Trend.STEADY, Evolution.of(days(1, 5, 60) + days(2, 5, 64))?.trend)
        assertNull("trop peu de jours", Evolution.of(days(1, 9, 60)))
    }

    @Test
    fun `tags - il faut assez de jours avec et sans, et un vrai ecart`() {
        val good = days(1, 5, 80)
        val bad = days(2, 6, 30)
        val rest = days(3, 10, 55)
        fun dates(days: List<ScoredDay>) = days.map { it.date }.toSet()
        val recap = checkNotNull(
            TagsRecap.of(
                good + bad + rest,
                mapOf(
                    1L to dates(good),
                    2L to dates(bad),
                    3L to dates(good.take(4)),
                    4L to dates(rest.take(5)),
                    // Presque toutes les journées : il en reste trop peu sans lui.
                    5L to dates(good + bad) + dates(rest.take(7)),
                    // Un jour tagué sans note ne compte pas.
                    6L to dates(good.take(4)) + LocalDate.of(2026, 12, 1),
                ),
            ),
        )
        assertEquals(listOf(TagGap(1, 5, 80, 46, 16)), recap.better)
        assertEquals(listOf(TagGap(2, 6, 30, 63, 15)), recap.worse)
        assertNull(TagsRecap.of(good + rest, mapOf(4L to emptySet())))
        assertNull(TagsRecap.of(emptyList(), emptyMap()))
    }

    @Test
    fun `choisir des elements regulierement`() {
        assertEquals(listOf(0, 3, 6, 9), (0..9).toList().spread(4))
        assertEquals(listOf(1, 2), listOf(1, 2).spread(4))
        assertEquals(listOf(0), (0..9).toList().spread(1))
        assertEquals(12, (0..12).toList().spread(12).toSet().size)
    }
}
