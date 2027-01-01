package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class YearRecapTest {
    private val today = LocalDate.of(2026, 9, 16)
    private val sport = TagEntity(1, "Sport")

    private fun source(records: List<DayRecord> = emptyList(), periods: List<PeriodRecord> = emptyList(), today: LocalDate = this.today) =
        YearSource(2026, records, MemorableThresholds(), 2026, listOf(CriterionEntity(1, "Travail", 0)), periods, today)

    private fun day(date: LocalDate, score: Int?, work: Int? = null, vararg tags: TagEntity, starred: Boolean = false) = DayRecord(
        DayEntity(date, score, manuallyMemorable = starred),
        listOfNotNull(work?.let { CriterionScoreEntity(date, 1, it) }),
        tags = tags.toList(),
    )

    private fun period(id: Long, start: LocalDate, end: LocalDate, score: Int? = null, vararg tags: TagEntity, starred: Boolean = false, photos: Int = 0) =
        PeriodRecord(PeriodEntity(id, start, end, score, "P$id", starred), photos = List(photos) { PeriodPhotoEntity(it + 1L, id, name(100 * id + it)) }, tags = tags.toList())

    private fun name(number: Long) = "00000000-0000-0000-0000-%012d.jpg".format(number)
    private fun recap(source: YearSource, photos: List<PhotoEntity> = emptyList()) = YearRecap.of(source, photos)
    private inline fun <reified P : RecapPage> YearRecap.page(): P = pages.filterIsInstance<P>().single()

    @Test
    fun `annee vide - aucune page, un seul jour - seulement la premiere`() {
        assertEquals(emptyList<RecapPage>(), recap(source()).pages)
        val single = recap(source(listOf(day(today, 62))))
        val overview = single.pages.single() as RecapPage.Overview
        assertEquals(62.0, overview.stats.average, 0.0)
        assertEquals(1 to 259, overview.counted to overview.elapsed)
        assertTrue(single.ongoing)
    }

    @Test
    fun `annee finie, meme le 31 decembre`() {
        val end = LocalDate.of(2026, 12, 31)
        assertFalse(recap(source(today = end)).ongoing)
        assertFalse(recap(source(today = end.plusDays(40))).ongoing)
        assertEquals(end, recap(source(today = end.plusDays(40))).lastDay)
        assertTrue(recap(source(today = end.minusDays(1))).ongoing)
    }

    @Test
    fun `memes chiffres que l'ecran Annee, periodes et estimations comprises`() {
        val source = source(
            listOf(day(today, null, work = 30), day(today.minusDays(1), 90)),
            // À cheval sur aujourd'hui : les jours à venir ne comptent pas.
            listOf(period(1, today.minusDays(3), today.plusDays(5), 50)),
        )
        val overview = recap(source).page<RecapPage.Overview>()
        assertEquals(source.data(null).stats, overview.stats)
        assertEquals(source.data(null).ratedCount, overview.counted)
        assertEquals(4, overview.counted)
    }

    @Test
    fun `un tag de periode compte sur ses jours, et la categorie a son evolution`() {
        val start = LocalDate.of(2026, 1, 1)
        val recap = recap(source(List(20) { day(start.plusDays(it.toLong()), if (it < 6) 80 else 40, work = 20 + it) }, listOf(period(1, start, start.plusDays(5), null, sport))))
        val tags = recap.page<RecapPage.Tags>()
        assertEquals(listOf("Sport" to 6), tags.better.map { (tag, gap) -> tag.name to gap.days })
        assertEquals(0, tags.worse.size)
        assertEquals(listOf("Travail" to 20), recap.page<RecapPage.Categories>().evolutions.map { (category, evolution) -> category.name to evolution.days })
    }

    @Test
    fun `memorables dans l'ordre de l'annee, avec leurs photos`() {
        val late = day(today, 40, starred = true)
        val early = day(today.minusDays(60), 95)
        val photo = PhotoEntity(1, today, name(1))
        val recap = recap(source(listOf(early, late, day(today.minusDays(2), 50)), listOf(period(3, today.minusDays(20), today.minusDays(10), starred = true, photos = 2))), listOf(photo))
        val items = recap.page<RecapPage.Memorables>().items
        assertEquals(listOf(today.minusDays(60), today.minusDays(10), today), items.map { it.memorable.date })
        assertEquals(listOf(0, 2, 1), items.map { it.photos.size })
    }

    @Test
    fun `photos reparties sur l'annee, pas de page pour deux`() {
        val start = LocalDate.of(2026, 1, 1)
        val photos = List(30) { PhotoEntity(it + 1L, start.plusDays(it * 5L), name(it + 1L)) }
        val page = recap(source(), photos).page<RecapPage.Photos>()
        assertEquals(YearRecap.PHOTOS to 30, page.photos.size to page.total)
        assertEquals(listOf(photos.first(), photos.last()), listOf(page.photos.first().photo, page.photos.last().photo))
        assertEquals(0, recap(source(), photos.take(2)).pages.size)
        // Une période commencée l'année d'avant est datée de son premier jour dans l'année.
        val across = recap(source(periods = listOf(period(1, start.minusDays(5), start.plusDays(3), photos = 3))))
        assertEquals(setOf(start), across.page<RecapPage.Photos>().photos.map { it.date }.toSet())
    }
}
