package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random
import kotlin.time.measureTime

class TagInsightsTest {
    private val first = LocalDate.of(2026, 1, 1)
    private fun date(number: Int) = first.plusDays(number.toLong())
    private fun year(count: Int = 200, score: (Int) -> Int) = List(count) { ScoredDay(date(it), score(it)) }
    private fun every(step: Int, from: Int = 0, until: Int = 200) = (from until until step step).map(::date).toSet()

    /** Autour de 50, sans ordre. */
    private val noise = Random(11).let { random -> List(210) { random.nextInt(40, 61) } }

    @Test
    fun `presence - du plus frequent au moins frequent, mois par mois, a partir de trois jours`() {
        val uses = TagInsights.of(year { 50 }, mapOf(1L to every(50), 2L to every(10), 3L to setOf(date(0), date(1)))).uses
        assertEquals(listOf(2L to 20, 1L to 4), uses.map { it.tag to it.days })
        assertEquals(listOf(4, 2, 3), uses.first().months.take(3))
        assertEquals(20, uses.first().months.sum())
    }

    @Test
    fun `ecart - solide s'il est grand et souvent vu, sur la note et sur une categorie`() {
        val sport = every(4)
        val days = year { noise[it] + if (date(it) in sport) 15 else 0 }
        val health = year { noise[it + 5] - if (date(it) in sport) 20 else 0 }
        val effects = TagInsights.of(days, mapOf(1L to sport, 2L to every(9, 1)), mapOf(7L to health)).effects
        assertEquals(setOf(null, 7L), effects.filter { it.solid }.map { it.category }.toSet())
        assertTrue(effects.filter { it.solid }.all { it.gap.tag == 1L })
        assertEquals("tous ceux qui se mesurent sont rendus", 4, effects.size)
        assertEquals(50 to 150, effects.first { it.category == null && it.gap.tag == 1L }.gap.let { it.days to it.others })
    }

    @Test
    fun `ecart - pas mesure avec quatre jours, pas solide sous un demi-point`() {
        assertEquals(emptyList<TagEffect>(), TagInsights.of(year { noise[it] }, mapOf(1L to every(50))).effects)
        val small = every(2)
        val flat = year { 50 + if (date(it) in small) 4 else 0 }
        assertEquals(listOf(false), TagInsights.of(flat, mapOf(1L to small)).effects.map { it.solid })
    }

    @Test
    fun `une seule semaine de vacances ne prouve rien`() {
        val week = (100 until 107).map(::date).toSet()
        // L'humeur monte et descend par blocs de dix jours, vacances ou non.
        val days = year { listOf(40, 60, 45, 65, 50)[it / 10 % 5] + if (date(it) in week) 20 else 0 }
        val effect = TagInsights.of(days, mapOf(1L to week)).effects.single()
        assertTrue(effect.gap.isWide)
        assertEquals(false, effect.solid)
    }

    @Test
    fun `evolution - entre les deux moities des jours notes`() {
        val late = every(20, until = 100) + every(3, from = 100)
        val shifts = TagInsights.of(year { noise[it] }, mapOf(1L to late, 2L to every(7))).shifts
        assertEquals(listOf(TagShift(1, 5, 34, 100)), shifts)
    }

    @Test
    fun `ensemble - plus souvent que le hasard, au moins cinq jours`() {
        val friends = every(6)
        val cinema = every(12)
        val rain = every(7, 3)
        val rare = every(60)
        val pairs = TagInsights.of(year { noise[it] }, mapOf(1L to friends, 2L to cinema, 3L to rain, 4L to rare)).pairs
        assertEquals(listOf(Triple(1L, 2L, 17)), pairs.map { Triple(it.first, it.second, it.dates.size) })
    }

    @Test
    fun `journees extremes - un dixieme, avec les egalites, sans les notes de periodes`() {
        val days = year { it % 100 }
        val peak = checkNotNull(TagInsights.of(days, mapOf(1L to every(5, 4), 2L to every(100, 99))).best)
        assertEquals(90, peak.limit)
        assertEquals(20, peak.dates.size)
        // Le second n'y est que deux fois.
        assertEquals(listOf(TagShare(1, 4, 40)), peak.tags)
        assertNull("tout est égal", TagInsights.of(year { 50 }, mapOf(1L to every(3))).best)
        assertNull("trop peu de jours", TagInsights.of(year(40) { it }, mapOf(1L to every(3))).worst)
        val covered = days.map { it.copy(fromPeriod = it.score >= 50) }
        assertEquals(45, TagInsights.of(covered, mapOf(1L to every(5, 4) + every(5, 2))).best?.limit)
    }

    @Test
    fun `semaine - deux parts au moins, et un jour a part seulement s'il l'est vraiment`() {
        fun week(score: (Int) -> Int) = SlicesRecap.of(year { score(it) }.map { it.date.dayOfWeek to it })
        val sunday = checkNotNull(week { noise[it] + if (date(it).dayOfWeek.value == 7) 25 else 0 })
        assertEquals(7, sunday.slices.size)
        assertEquals(7, sunday.high?.key?.value)
        assertNull(sunday.low)
        assertNull(checkNotNull(week { noise[it] }).high)
        assertNull("quatre semaines", SlicesRecap.of(year(28) { 50 }.map { it.date.dayOfWeek to it }))
    }

    @Test
    fun `parties de la journee - la nuit est celle qui finit la journee`() {
        assertEquals(listOf(DayPart.NIGHT, DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING, DayPart.NIGHT), listOf(DayPart.of(4, false), DayPart.of(5, false), DayPart.of(12, false), DayPart.of(23, false), DayPart.of(5, true)))
    }

    @Test
    fun `une annee de 366 jours, 60 tags et 10 categories - rapide`() {
        val random = Random(1)
        fun days() = List(366) { ScoredDay(LocalDate.of(2028, 1, 1).plusDays(it.toLong()), random.nextInt(101)) }
        val (scored, categories) = days() to (1L..10L).associateWith { days() }
        val tagged = (1L..60L).associateWith { scored.filter { random.nextInt(8) == 0 }.map { it.date }.toSet() }
        TagInsights.of(scored, tagged, categories)
        val time = measureTime { TagInsights.of(scored, tagged, categories) }
        println("Tags d'une année pleine : $time")
        assertTrue("$time", time.inWholeMilliseconds < 2_000)
    }
}
