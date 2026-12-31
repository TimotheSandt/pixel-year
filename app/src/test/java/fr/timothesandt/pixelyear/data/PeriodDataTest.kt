package fr.timothesandt.pixelyear.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class PeriodDataTest {
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(), PixelYearDatabase::class.java,
    ).build()
    private val periods = database.periodDao()
    private fun date(day: Int) = LocalDate.of(2026, 3, day)

    @After
    fun close() = database.close()

    @Test
    fun `les periodes se superposent librement, et se modifient avec leurs categories`() = runTest {
        val (work, health) = database.criterionDao().let { listOf(it.add("Travail"), it.add("Santé")) }
        val first = periods.save(PeriodEntity(start = date(2), end = date(8), score = 80), mapOf(work to 30, health to 40))
        periods.save(PeriodEntity(start = date(8), end = date(10), score = 20))
        periods.save(PeriodEntity(start = date(1), end = date(20), text = "Voyage"))
        periods.save(PeriodEntity(start = date(2), end = date(8)), mapOf(work to 50))
        assertEquals(4, periods.all().size)

        val changed = PeriodEntity(first, date(2), date(7), 75)
        assertEquals("se modifier garde l'identifiant", first, periods.save(changed, mapOf(health to 45)))
        assertEquals(PeriodRecord(changed, listOf(PeriodScoreEntity(first, health, 45))), periods.all().find { it.period.id == first })
        periods.delete(first)
        assertEquals(3, periods.all().size)
        assertEquals("ses notes partent avec elle", 1, database.backupDao().allPeriodScores().size)
    }

    @Test
    fun `une periode d'un jour, vide ou fausse est refusee`() = runTest {
        assertTrue(runCatching { PeriodEntity(start = date(2), end = date(2), score = 80) }.isFailure)
        assertTrue(runCatching { PeriodEntity(start = date(2), end = date(3), score = 101) }.isFailure)
        assertTrue(runCatching { periods.save(PeriodEntity(start = date(2), end = date(3), text = " ")) }.isFailure)
        assertEquals(0, periods.all().size)
    }

    private fun period(id: Long, days: IntRange, score: Int? = null, vararg categories: Pair<Long, Int>, text: String? = null) =
        PeriodRecord(
            PeriodEntity(id, date(days.first), date(days.last), score, text),
            categories.map { (category, value) -> PeriodScoreEntity(id, category, value) },
        )

    private fun summaries(records: List<DayRecord>, vararg all: PeriodRecord) =
        daySummaries(records, all.toList()).associateBy { it.date.dayOfMonth }

    @Test
    fun `deux ou trois periodes superposees donnent leur moyenne simple`() {
        val days = summaries(emptyList(), period(1, 2..6, 80), period(2, 5..9, 35), period(3, 6..8, 20))
        assertEquals(listOf(80, 80, 80, 58, 45, 28, 28, 35), (2..9).map { days.getValue(it).score })
        assertEquals(setOf(1L, 2L, 3L), days.getValue(6).periods)
        val without = summaries(emptyList(), period(1, 2..6, 80), period(3, 6..8, 20))
        assertEquals("supprimer la deuxième recalcule tout", listOf(80, 50, 20), listOf(5, 6, 7).map { without.getValue(it).score })
        assertNull(without[9])
    }

    @Test
    fun `la note du jour l'emporte, et les periodes completent ses categories`() {
        val noted = DayRecord(DayEntity(date(3), 40), listOf(CriterionScoreEntity(date(3), 1, 10)))
        val all = listOf(period(1, 2..6, 95, 1L to 90, 2L to 60), period(2, 2..6, null, 2L to 71))
        val day = completedDays(listOf(noted), all).single { it.record.day.date == date(3) }
        assertEquals(40, day.summary().score)
        assertEquals("note à part", emptySet<Long>(), day.summary().periods)
        assertEquals("la catégorie du jour est gardée", CategoryValue(10, fromMoments = false), day.categoryValue(1))
        assertEquals("la manquante est la moyenne", CategoryValue(66, fromMoments = false, periods = setOf(1, 2)), day.categoryValue(2))
        assertNull("la note globale ne remplit jamais une catégorie", day.categoryValue(3))
    }

    @Test
    fun `une categorie notee dans un moment n'est pas completee par la periode`() {
        val moment = MomentRecord(MomentEntity(7, date(3), LocalTime.NOON), listOf(MomentScoreEntity(7, 1, 20)))
        val day = completedDays(listOf(DayRecord(DayEntity(date(3)), moments = listOf(moment))), listOf(period(1, 2..6, null, 1L to 90)))
            .single { it.record.day.date == date(3) }
        assertEquals(CategoryValue(20, fromMoments = true), day.categoryValue(1))
        assertEquals(20, day.summary().score)
    }

    @Test
    fun `sans note globale, l'estimation compte les categories des periodes comme celles du jour`() {
        val own = DayRecord(DayEntity(date(3)), listOf(CriterionScoreEntity(date(3), 1, 20)))
        val days = summaries(listOf(own), period(1, 2..4, null, 1L to 90, 2L to 60))
        assertEquals("la période seule", 75, days.getValue(2).score)
        assertEquals(setOf(1L), days.getValue(2).periods)
        assertEquals("20 du jour et 60 de la période", 40, days.getValue(3).score)
        assertTrue("c'est l'estimation du jour", days.getValue(3).estimated && days.getValue(3).periods.isEmpty())
    }

    @Test
    fun `supprimer une categorie retire ses notes de periode, et la periode devenue vide`() = runTest {
        val (work, health) = database.criterionDao().let { listOf(it.add("Travail"), it.add("Santé")) }
        periods.save(PeriodEntity(start = date(1), end = date(2)), mapOf(work to 20))
        periods.save(PeriodEntity(start = date(1), end = date(2), text = " "), mapOf(work to 20))
        periods.save(PeriodEntity(start = date(4), end = date(5), text = "Voyage"), mapOf(work to 20))
        periods.save(PeriodEntity(start = date(7), end = date(8)), mapOf(work to 20, health to 60))
        periods.save(PeriodEntity(start = date(10), end = date(11), score = 70), mapOf(work to 20))
        val impact = DeletionImpact.of(emptyList(), work, periods.all())
        assertEquals(DeletionImpact(0, 0, 0, changedEstimates = 6, periods = 5, emptiedPeriods = 2), impact)
        database.criterionDao().deleteForever(work)
        assertEquals(listOf(4, 7, 10), periods.all().map { it.period.start.dayOfMonth })
        assertEquals(listOf(health), periods.all().flatMap { record -> record.scores.map { it.criterionId } })
    }

    private fun estimated(day: Int, score: Int) =
        DayRecord(DayEntity(date(day)), listOf(CriterionScoreEntity(date(day), 1, score, automatic = true)))

    private fun source(vararg period: PeriodRecord, category: List<CriterionEntity> = emptyList(), today: LocalDate = date(31)) =
        YearSource(
            year = 2026,
            records = listOf(DayRecord(DayEntity(date(3), 40, "Dispute")), estimated(4, 10), DayRecord(DayEntity(date(12), 60))),
            thresholds = MemorableThresholds(),
            firstYear = 2026,
            allCategories = category,
            allPeriods = period.toList(),
            today = today,
        )

    @Test
    fun `sa note, sinon celle de la periode, sinon l'estimation`() {
        val year = source(period(1, 2..6, 95, text = "Vacances")).data(null)
        assertEquals(listOf(95, 40, 95, 95, 95), (2..6).map { year.scoreOf(date(it)) })
        assertEquals(listOf(1L, null, 1L, 1L, 1L), (2..6).map { year.periodsOf(date(it)).singleOrNull() })
        assertFalse(year.isEstimated(date(4)))
        assertNull(year.scoreOf(date(7)))
        assertTrue("à relire", year.hasNotes(date(5)))
        val before = source().data(null)
        assertEquals("sans la période, tout est comme avant", listOf(null, 40, 10), (2..4).map { before.scoreOf(date(it)) })
    }

    @Test
    fun `chaque jour couvert compte dans la moyenne, pas dans les records ni les jours memorables`() {
        val year = source(period(1, 2..6, 95)).data(null)
        assertEquals(6, year.ratedCount)
        assertEquals((95 * 4 + 40 + 60) / 6.0, year.stats!!.average, 0.001)
        assertEquals(listOf(date(12)), year.stats.highest.dates)
        assertEquals(listOf(date(3)), year.stats.lowest.dates)
        assertTrue((2..6).all { year.memorable(date(it)).isEmpty() })
        val only = YearSource(2026, emptyList(), MemorableThresholds(), null, emptyList(), listOf(period(1, 2..6, 95)))
        assertEquals("seulement des périodes", 95, only.data(null).stats!!.highest.score)
        assertEquals(2026, only.data(null).firstYear)
    }

    @Test
    fun `un texte seul ne colorie rien, et une categorie seulement ce qui la note`() {
        assertNull(source(period(1, 20..25, text = "Voyage")).data(null).scoreOf(date(21)))
        val category = source(period(1, 2..6, 95), category = listOf(CriterionEntity(1, "Sommeil", 0))).data(1)
        assertNull(category.scoreOf(date(5)))
        assertEquals(emptySet<Long>(), category.periodsOf(date(5)))
        assertEquals(10, category.scoreOf(date(4)))
        val noted = source(period(1, 2..6, 95, 1L to 30), period(2, 6..8, null, 1L to 50), category = listOf(CriterionEntity(1, "Sommeil", 0)))
        val rated = noted.data(1)
        assertEquals(listOf(30, 30, 10, 30, 40, 50), (2..7).map { rated.scoreOf(date(it)) })
        assertEquals("notée à part", emptySet<Long>(), rated.periodsOf(date(4)))
        assertEquals(setOf(1L, 2L), rated.periodsOf(date(6)))
    }

    @Test
    fun `une periode a cheval sur deux annees colorie chacune, jamais l'avenir`() {
        val period = PeriodRecord(PeriodEntity(1, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 2), 70))
        val year = source(period, today = LocalDate.of(2026, 1, 1)).data(null)
        assertEquals(70, year.scoreOf(LocalDate.of(2026, 1, 1)))
        assertNull(year.scoreOf(LocalDate.of(2026, 1, 2)))
        assertNull(year.days[LocalDate.of(2025, 12, 31)])
        assertEquals("on peut remonter jusqu'à elle", 2025, year.firstYear)
    }

    @Test
    fun `les journees notees sont connues, la base des jours ne change pas`() = runTest {
        database.journalDao().saveDay(date(3), 40, null)
        database.journalDao().saveDay(date(4), null, "Sans note")
        periods.save(PeriodEntity(start = date(2), end = date(6), score = 95))
        assertEquals(listOf(date(3)), database.journalDao().observeNotedDays().first())
        assertEquals(2, database.journalDao().observeAllRecords().first().size)
    }

    @Test
    fun `changer les jours garde tout le reste, l'etoile se change seule`() = runTest {
        val work = database.criterionDao().add("Travail")
        val id = periods.save(PeriodEntity(start = date(2), end = date(6), score = 80, text = "Vacances"), mapOf(work to 30))
        periods.setManuallyMemorable(id, true)
        periods.setDays(id, date(4), date(9))
        val expected = PeriodEntity(id, date(4), date(9), 80, "Vacances", manuallyMemorable = true)
        assertEquals(PeriodRecord(expected, listOf(PeriodScoreEntity(id, work, 30))), periods.all().single())
        periods.setManuallyMemorable(id, false)
        assertEquals(expected.copy(manuallyMemorable = false), periods.find(id))
    }

    @Test
    fun `une periode memorable a un seul repere, sur son premier jour montre`() {
        fun star(start: LocalDate, end: LocalDate) = PeriodRecord(PeriodEntity(1, start, end, 95, manuallyMemorable = true))
        val inYear = source(star(date(2), date(6))).data(null)
        assertEquals(listOf(date(2)), (1..31).map(::date).filter(inYear::isMarked))
        assertTrue("ses jours ne sont pas mémorables", inYear.memorable(date(2)).isEmpty())
        val across = source(star(LocalDate.of(2025, 12, 20), date(6))).data(null)
        assertTrue(across.isMarked(LocalDate.of(2026, 1, 1)))
        assertEquals(setOf(LocalDate.of(2026, 1, 1)), across.periodStars)
        assertEquals("pas encore", emptySet<LocalDate>(), source(star(date(20), date(25)), today = date(10)).data(null).periodStars)
    }
}
