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
    fun `deux notes ne se chevauchent pas, un texte seul peut tout chevaucher`() = runTest {
        assertNull(periods.save(PeriodEntity(start = date(2), end = date(8), score = 80)))
        val first = periods.all().single()
        assertEquals("celle qui gêne", first, periods.save(PeriodEntity(start = date(8), end = date(10), score = 20)))
        assertNull(periods.save(PeriodEntity(start = date(1), end = date(20), text = "Voyage")))
        assertNull("bout à bout", periods.save(PeriodEntity(start = date(9), end = date(10), score = 20)))
        assertEquals(3, periods.all().size)

        assertNull("se modifier soi-même", periods.save(first.copy(end = date(7), score = 75)))
        assertEquals(75, periods.all().find { it.id == first.id }!!.score)
        periods.delete(first.id)
        assertEquals(2, periods.all().size)
    }

    @Test
    fun `une periode d'un jour, ou vide, est refusee`() {
        assertTrue(runCatching { PeriodEntity(start = date(2), end = date(2), score = 80) }.isFailure)
        assertTrue(runCatching { PeriodEntity(start = date(2), end = date(3), text = " ") }.isFailure)
        assertTrue(runCatching { PeriodEntity(start = date(2), end = date(3), score = 101) }.isFailure)
    }

    private fun estimated(day: Int, score: Int) =
        DayRecord(DayEntity(date(day)), listOf(CriterionScoreEntity(date(day), 1, score, automatic = true)))

    private fun source(vararg period: PeriodEntity, category: List<CriterionEntity> = emptyList(), today: LocalDate = date(31)) =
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
        val year = source(PeriodEntity(1, date(2), date(6), 95, "Vacances")).data(null)
        assertEquals(listOf(95, 40, 95, 95, 95), (2..6).map { year.scoreOf(date(it)) })
        assertEquals(listOf(1L, null, 1L, 1L, 1L), (2..6).map { year.periodOf(date(it)) })
        assertFalse(year.isEstimated(date(4)))
        assertNull(year.scoreOf(date(7)))
        assertTrue("à relire", year.hasNotes(date(5)))
        val before = source().data(null)
        assertEquals("sans la période, tout est comme avant", listOf(null, 40, 10), (2..4).map { before.scoreOf(date(it)) })
    }

    @Test
    fun `chaque jour couvert compte dans la moyenne, pas dans les records ni les jours memorables`() {
        val year = source(PeriodEntity(1, date(2), date(6), 95)).data(null)
        assertEquals(6, year.ratedCount)
        assertEquals((95 * 4 + 40 + 60) / 6.0, year.stats!!.average, 0.001)
        assertEquals(listOf(date(12)), year.stats.highest.dates)
        assertEquals(listOf(date(3)), year.stats.lowest.dates)
        assertTrue((2..6).all { year.memorable(date(it)).isEmpty() })
        val only = YearSource(2026, emptyList(), MemorableThresholds(), null, emptyList(), listOf(PeriodEntity(1, date(2), date(6), 95)))
        assertEquals("seulement des périodes", 95, only.data(null).stats!!.highest.score)
        assertEquals(2026, only.data(null).firstYear)
    }

    @Test
    fun `un texte seul ou une seule categorie ne colorient rien`() {
        assertNull(source(PeriodEntity(1, date(20), date(25), text = "Voyage")).data(null).scoreOf(date(21)))
        val category = source(PeriodEntity(1, date(2), date(6), 95), category = listOf(CriterionEntity(1, "Sommeil", 0))).data(1)
        assertNull(category.scoreOf(date(5)))
        assertNull(category.periodOf(date(5)))
        assertEquals(10, category.scoreOf(date(4)))
    }

    @Test
    fun `une periode a cheval sur deux annees colorie chacune, jamais l'avenir`() {
        val period = PeriodEntity(1, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 2), 70)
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
}
