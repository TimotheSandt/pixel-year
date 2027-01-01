package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.Evolution
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.MonthsRecap
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Slice
import fr.timothesandt.pixelyear.domain.SlicesRecap
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.TagShift
import fr.timothesandt.pixelyear.domain.biggestChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class RecapStoryTest {
    private val first = LocalDate.of(2026, 1, 1)
    private val today = LocalDate.of(2026, 12, 31)
    private val criteria = listOf("Travail", "Santé").mapIndexed { i, name -> CriterionEntity(i + 1L, name, i) }

    private fun recap(vararg days: Triple<LocalDate, Int, String?>) = YearRecap.of(
        YearSource(2026, days.map { (date, score, text) -> DayRecord(DayEntity(date, score, text), emptyList()) }, MemorableThresholds(), 2026, criteria, emptyList(), today),
        emptyList(),
    )
    private fun day(number: Int, score: Int, text: String? = null) = Triple(first.plusDays(number.toLong()), score, text)
    private fun YearRecap.overview() = pages.filterIsInstance<RecapPage.Overview>().single().story()
    private fun month(month: Int, score: Int, days: Int = 6) = List(days) { ScoredDay(LocalDate.of(2026, month, it + 1), score) }

    @Test
    fun `la moyenne, les bonnes et les dures, et la plus longue suite`() {
        val story = recap(day(0, 80), day(1, 90), day(2, 70), day(4, 95), day(5, 20), day(6, 50)).overview()
        assertEquals(
            listOf(
                "6 journées comptent, avec 6,8 de moyenne.",
                "4 journées ont eu 7 ou plus, et 1 moins de 3,5.",
                "Ta plus longue suite de journées à 7 ou plus a duré 3 jours, du 1er janvier au 3 janvier.",
            ),
            story.sentences,
        )
        assertEquals(emptyList<Quote>(), story.quotes)
    }

    @Test
    fun `une seule journee, ou aucune extreme`() {
        assertEquals(listOf("Une seule journée compte pour l’instant : 6,2."), recap(day(0, 62)).overview().sentences)
        assertEquals("Toutes sont entre 3,5 et 7.", recap(day(0, 50), day(1, 40)).overview().sentences[1])
        assertEquals("1 journée a eu 7 ou plus, et aucune moins de 3,5.", recap(day(0, 50), day(1, 75)).overview().sentences[1])
        assertEquals("2 journées ont eu moins de 3,5.", recap(day(0, 5), day(1, 10)).overview().sentences[1])
    }

    @Test
    fun `les textes sont cites mot pour mot, celui de la premiere date qui en a un`() {
        val written = "pas dormi… « rien » à dire\n  et pis voilà 🎉 "
        val story = recap(day(0, 95), day(3, 95, written), day(5, 5, "Enterrement."), day(6, 50, "Bof")).overview()
        assertEquals(listOf(Quote("La meilleure, le 4 janvier : 9,5", written), Quote("La plus dure, le 6 janvier : 0,5", "Enterrement.")), story.quotes)
        assertEquals("toutes égales : rien n'est « meilleur »", listOf(Quote("Une journée, le 1er janvier : 5,0", "Bof")), recap(day(0, 50, "Bof"), day(1, 50)).overview().quotes)
        assertEquals(emptyList<Quote>(), recap(day(0, 90, "  "), day(1, 20)).overview().quotes)
    }

    @Test
    fun `mois - egalites, et changement seulement entre deux mois qui se suivent`() {
        fun told(vararg months: List<ScoredDay>) = months.toList().flatten().let { RecapPage.Months(checkNotNull(MonthsRecap.of(it)), it.size).story().sentences }
        assertEquals(
            listOf(
                "Mai a été ton meilleur mois, avec 8,0 de moyenne. Le plus dur a été avril, avec 4,0.",
                "Le plus grand changement d’un mois au suivant est entre avril et mai : 4,0 points de plus.",
            ),
            told(month(3, 50), month(4, 40), month(5, 80)),
        )
        assertEquals(
            listOf("Janvier et mars ont été tes meilleurs mois, avec 8,0 de moyenne. Les plus durs ont été juin, août et octobre, avec 4,0."),
            told(month(1, 80), month(3, 80), month(6, 40), month(8, 40), month(10, 40)),
        )
        assertEquals("1,9 point de moins", told(month(1, 60), month(2, 41)).last().substringAfter(": ").removeSuffix("."))
        assertNull("trop peu de jours en février", MonthsRecap.of(month(1, 80) + month(2, 10, days = 2) + month(3, 40))!!.biggestChange())
    }

    @Test
    fun `categories - la mieux notee, et celle qui change`() {
        fun evolution(vararg scores: Int) = checkNotNull(Evolution.of(scores.mapIndexed { i, score -> ScoredDay(first.plusDays(i.toLong()), score) }))
        val up = evolution(40, 40, 40, 40, 40, 80, 80, 80, 80, 80)
        val flat = evolution(*IntArray(10) { 50 })
        assertEquals(
            listOf("« Travail » est ta catégorie la mieux notée, avec 6,0. « Santé » est la moins bien notée, avec 5,0.", "Celle qui a le plus changé est « Travail » : 4,0, puis 8,0."),
            RecapPage.Categories(listOf(criteria[1] to flat, criteria[0] to up)).story().sentences,
        )
        assertEquals(listOf("« Santé » a presque le même niveau dans les deux moitiés de ses jours notés."), RecapPage.Categories(listOf(criteria[1] to flat)).story().sentences)
        assertEquals(listOf("Aucune n’a beaucoup changé entre les deux moitiés de ses jours notés."), RecapPage.Categories(criteria.map { it to flat }).story().sentences)
    }

    @Test
    fun `tags et moments marquants, au singulier et au pluriel`() {
        val page = RecapPage.Tags(listOf(TagEntity(1, "Sport") to TagGap(1, 9, 72, 60)), listOf(TagEntity(2, "Pluie") to TagGap(2, 9, 35, 60)))
        assertEquals(
            listOf("Les journées avec « Sport » ont en moyenne 1,2 point de plus que les autres.", "Les journées avec « Pluie » ont en moyenne 2,5 points de moins que les autres."),
            page.story().sentences,
        )
        val record = PeriodRecord(PeriodEntity(1, first, first.plusDays(3), 50, "Mer", true), photos = emptyList(), tags = emptyList())
        val period = MemorableItem(MemorablePeriod(record), emptyList())
        val one = MemorableItem(MemorableDay(DaySummary(first, 95), emptySet(), null), emptyList())
        fun told(vararg items: MemorableItem) = RecapPage.Memorables(items.toList()).story().sentences.single()
        assertEquals("1 période sort du lot, dans l’ordre de l’année.", told(period))
        assertEquals("2 journées et 1 période sortent du lot, dans l’ordre de l’année.", told(one, one, period))
    }

    private fun portrait(id: Long, name: String, days: Int, shift: TagShift? = null) =
        TagPortrait(TagEntity(id, name), List(days) { first.plusDays(it.toLong()) }, List(12) { 0 }, shift)

    @Test
    fun `portraits - le plus present, celui qui change, et ceux qui vont ensemble`() {
        val (sport, rain) = portrait(1, "Sport", 46, TagShift(1, 12, 34, 160)) to portrait(2, "Pluie", 20, TagShift(2, 15, 5, 160))
        assertEquals(
            listOf(
                "Ton tag le plus présent est « Sport », avec 46 jours.",
                "« Sport » est celui qui a le plus changé : 12 jours dans la première moitié de tes journées notées, puis 34 dans la seconde.",
                "« Sport » et « Pluie » vont souvent ensemble : 9 jours.",
            ),
            RecapPage.TagPortraits(listOf(sport, rain), listOf(NamedPair(sport.tag, rain.tag, List(9) { first.plusDays(it.toLong()) }))).story().sentences,
        )
        assertEquals(
            listOf("Tes tags les plus présents sont « Mer » et « Ski », avec 4 jours chacun."),
            RecapPage.TagPortraits(listOf(portrait(1, "Mer", 4), portrait(2, "Ski", 4))).story().sentences,
        )
    }

    @Test
    fun `rythme et villes - rien n'est dit d'un jour qui ne se detache pas`() {
        fun week(high: Slice<DayOfWeek>?, low: Slice<DayOfWeek>?) = RecapPage.Rhythm(SlicesRecap(55, emptyList(), high, low)).story().sentences.single()
        val (sunday, monday) = Slice(DayOfWeek.SUNDAY, 71, emptyList()) to Slice(DayOfWeek.MONDAY, 42, emptyList())
        assertEquals("Aucun jour de la semaine ne se détache nettement des autres.", week(null, null))
        assertEquals("Le dimanche est nettement mieux noté que le reste, avec 7,1.", week(sunday, null))
        assertEquals("Le dimanche est nettement mieux noté que le reste (7,1), et le lundi nettement moins bien (4,2).", week(sunday, monday))
        fun city(name: String, days: Int) = Slice(name, 60, List(days) { first.plusDays(it.toLong()) })
        assertEquals(
            listOf("Tes journées notées se sont surtout passées près de Lisbonne (30 jours), puis près du Caire (8). 1 autre ville revient sur au moins 5 jours."),
            RecapPage.Places(listOf(city("Lisbonne", 30), city("Le Caire", 8), city("Tokyo", 5))).story().sentences,
        )
    }

    @Test
    fun `suite - coupee par un jour sans note, la premiere a egalite`() {
        fun days(vararg numbers: Int) = numbers.map { ScoredDay(first.plusDays(it.toLong()), 75) }
        assertNull(Streak.longest(days(0, 1, 3, 4)))
        assertEquals(Streak(first, first.plusDays(2)), Streak.longest(days(0, 1, 2, 4, 5, 6)))
        assertEquals(4, Streak.longest(days(0, 1, 2, 4, 5, 6, 7))!!.days)
    }
}
