package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.DayPart
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.story.StoryFormat
import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.story.StoryTopics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.time.measureTime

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
    fun `annee en cours jusqu'au 31 decembre compris, puis finie`() {
        val end = LocalDate.of(2026, 12, 31)
        // Le 1er janvier à 1 h, avec une journée qui finit à 4 h, « aujourd'hui » est encore le 31.
        assertTrue(recap(source(today = end)).ongoing)
        assertFalse(recap(source(today = end.plusDays(1))).ongoing)
        assertEquals(end, recap(source(today = end.plusDays(40))).lastDay)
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
        assertEquals(setOf(1L), across.page<RecapPage.Photos>().photos.map { it.period?.period?.id }.toSet())
    }

    @Test
    fun `une photo sait si sa journee est notee`() {
        val photos = List(3) { PhotoEntity(it + 1L, today.minusDays(it.toLong()), name(it + 1L)) }
        val page = recap(source(listOf(day(today, 50), day(today.minusDays(1), null), day(today.minusDays(2), null, work = 40))), photos).page<RecapPage.Photos>()
        assertEquals("note, rien, estimation", listOf(true, false, true), page.photos.sortedByDescending { it.date }.map { it.rated })
    }

    @Test
    fun `une periode a cheval compte dans chaque annee, pour ses jours de cette annee`() {
        val stage = period(1, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 3), 80, starred = true)
        val overview = recap(source(periods = listOf(stage))).page<RecapPage.Overview>()
        assertEquals(3, overview.counted)
        assertEquals(1, recap(source(periods = listOf(stage))).page<RecapPage.Memorables>().items.size)
        val before = YearRecap.of(source(periods = listOf(stage)).copy(year = 2025), emptyList())
        assertEquals(2, before.page<RecapPage.Overview>().counted)
        assertFalse(before.ongoing)
    }

    private val rain = TagEntity(2, "Pluie")

    /** 120 jours ; « Sport » un jour sur quatre, « Pluie » un sur douze, toujours avec lui. */
    private fun tagged(photos: Int = 0) = recap(
        source(
            List(120) { i ->
                val sporty = i % 4 == 0
                day(start.plusDays(i.toLong()), 45 + i * 7 % 11 + if (sporty) 20 else 0, 50 + i * 5 % 9, *listOfNotNull(sport.takeIf { sporty }, rain.takeIf { i % 12 == 0 }).toTypedArray())
            },
            listOf(period(4, start.plusDays(200), start.plusDays(202), null, sport, photos = 2)),
        ),
        List(photos) { PhotoEntity(it + 1L, start.plusDays(it * 4L), name(it + 1L)) },
    )
    private val start = LocalDate.of(2026, 1, 1)

    @Test
    fun `portrait d'un tag - jours, mois, ecarts, compagnons et photos, periodes comprises`() {
        val page = tagged(photos = 5).page<RecapPage.TagPortraits>()
        assertEquals(listOf("Sport" to 33, "Pluie" to 10), page.portraits.map { it.tag.name to it.days })
        val first = page.portraits.first()
        assertEquals(3, first.months[6])
        assertEquals("les trois jours de la période n'ont pas de note", 30, first.effects.first().gap.days)
        assertTrue(first.effects.first().run { category == null && solid && gap.gap > 0 })
        assertEquals("« Travail » ne change pas avec lui", listOf(false), first.effects.drop(1).map { it.solid })
        assertEquals(listOf("Pluie" to 10), first.with.map { (tag, dates) -> tag.name to dates.size })
        assertEquals(7, first.photos.size)
        assertEquals("Sport", page.pairs.single().first.name)
    }

    @Test
    fun `seuls les ecarts solides entrent dans la page des notes`() {
        // Cinq jours d'affilée un peu meilleurs parmi des notes très variables : rien de sûr.
        val days = List(100) { i -> day(start.plusDays(i.toLong()), 20 + i * 37 % 61 + if (i in 40..44) 9 else 0, null, *if (i in 40..44) arrayOf(sport) else emptyArray()) }
        val recap = recap(source(days))
        assertEquals(emptyList<RecapPage>(), recap.pages.filterIsInstance<RecapPage.Tags>())
        assertEquals(1, recap.page<RecapPage.TagPortraits>().portraits.size)
    }

    @Test
    fun `villes - au moins deux, avec cinq jours notes chacune`() {
        val source = source(List(20) { day(start.plusDays(it.toLong()), 50 + it) })
        fun cities(vararg sizes: Pair<String, IntRange>) = YearRecap.of(source, emptyList(), sizes.associate { (name, days) -> name to days.map { start.plusDays(it.toLong()) }.toSet() }).pages.filterIsInstance<RecapPage.Places>()
        assertEquals(emptyList<RecapPage>(), cities("Lisbonne" to 0..14, "Tokyo" to 15..18))
        assertEquals(listOf("Lisbonne" to 15, "Tokyo" to 5), cities("Tokyo" to 15..19, "Lisbonne" to 0..14).single().cities.map { it.key to it.days })
        assertEquals("aucune ville sans la demander", 0, recap(source).pages.filterIsInstance<RecapPage.Places>().size)
    }

    @Test
    fun `rythme - moments par partie de la journee, et suites de jours notes`() {
        val days = List(10) { i ->
            val date = start.plusDays(i.toLong())
            fun moment(id: Long, hour: Int, score: Int) = MomentRecord(MomentEntity(id, date, LocalTime.of(hour, 0), score))
            day(date, 50).copy(moments = listOf(moment(1, 8, 40), moment(2, 9, 60), moment(3, 20, 70)))
        }
        val rhythm = recap(source(days)).page<RecapPage.Rhythm>()
        assertEquals(listOf(DayPart.MORNING to 50, DayPart.EVENING to 70), rhythm.parts?.slices?.map { it.key to it.average })
        assertEquals("une valeur par jour, pas par moment", listOf(10, 10), rhythm.parts?.slices?.map { it.days })
        assertEquals(10, rhythm.rated?.days)
        assertEquals(null, rhythm.good)
    }

    @Test
    fun `une annee de 366 jours, 60 tags, 10 categories et 800 photos - rapide`() {
        val random = Random(3)
        val leap = LocalDate.of(2028, 1, 1)
        val tags = List(60) { TagEntity(it + 1L, "Tag $it") }
        val records = List(366) { i ->
            val date = leap.plusDays(i.toLong())
            DayRecord(DayEntity(date, random.nextInt(101)), List(10) { CriterionScoreEntity(date, it + 1L, random.nextInt(101)) }, tags = tags.filter { random.nextInt(10) == 0 })
        }
        val source = YearSource(2028, records, MemorableThresholds(), 2028, List(10) { CriterionEntity(it + 1L, "C$it", it) }, emptyList(), leap.plusYears(1))
        val photos = List(800) { PhotoEntity(it + 1L, leap.plusDays(it % 366L), name(it + 1L)) }.sortedBy { it.date }
        YearRecap.of(source, photos)
        val time = measureTime { YearRecap.of(source, photos) }
        println("Récap d'une année pleine : $time")
        assertTrue("$time", time.inWholeMilliseconds < 3_000)
    }

    @Test
    fun `des tags et des villes ne partent jamais avec les chiffres`() {
        val recap = YearRecap.of(
            source(List(60) { i -> day(start.plusDays(i.toLong()), if (i % 3 == 0) 80 else 40 + i % 5, 50, *if (i % 3 == 0) arrayOf(sport) else emptyArray()) }),
            emptyList(), mapOf("Lisbonne" to (0L..30L).map(start::plusDays).toSet(), "Tokyo" to (31L..50L).map(start::plusDays).toSet()),
        )
        assertTrue(recap.pages.any { it is RecapPage.Places } && recap.pages.any { it is RecapPage.Tags })
        val sent = checkNotNull(StoryRequest.of(StoryTopics.of(recap), setOf(ReportPart.FIGURES), StoryFormat.LINES))
        listOf("Sport", "Lisbonne", "Tokyo").forEach { assertFalse(it, it in sent) }
    }
}
