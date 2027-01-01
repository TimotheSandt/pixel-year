package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearRecord
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.time.LocalDate

class MemorableDaysTest {
    private fun day(date: String, score: Int?, manual: Boolean = false) =
        DaySummary(LocalDate.parse(date), score, manuallyMemorable = manual)

    private val days = listOf(
        day("2025-06-01", 95),
        day("2026-02-14", 41, manual = true),
        day("2026-03-03", 6),
        day("2026-06-21", 93),
        day("2026-07-18", 97, manual = true),
        day("2026-08-01", 50),
        day("2026-09-01", null, manual = true),
    )

    private fun dates(filter: MemorableFilter, thresholds: MemorableThresholds = MemorableThresholds()) =
        memorableDays(days, thresholds).filter(filter::accepts).map { it.day.date.toString() }

    @Test
    fun `du plus recent au plus ancien, sans les jours ordinaires`() {
        assertEquals(
            listOf("2026-09-01", "2026-07-18", "2026-06-21", "2026-03-03", "2026-02-14", "2025-06-01"),
            dates(MemorableFilter.ALL),
        )
    }

    @Test
    fun `filtres`() {
        assertEquals(listOf("2026-07-18", "2026-06-21", "2025-06-01"), dates(MemorableFilter.HIGH))
        assertEquals(listOf("2026-03-03"), dates(MemorableFilter.LOW))
        assertEquals(listOf("2026-09-01", "2026-07-18", "2026-02-14"), dates(MemorableFilter.MANUAL))
    }

    @Test
    fun `les seuils regles s'appliquent`() {
        assertEquals(listOf("2026-07-18"), dates(MemorableFilter.HIGH, MemorableThresholds(high = 96)))
        assertEquals(listOf("2026-03-03", "2026-02-14"), dates(MemorableFilter.LOW, MemorableThresholds(low = 41)))
    }

    @Test
    fun `les records se calculent par annee, et pas sur une seule note`() {
        val records = memorableDays(days, MemorableThresholds()).associate { it.day.date.toString() to it.record }
        assertEquals(YearRecord.HIGHEST, records["2026-07-18"])
        assertEquals(YearRecord.LOWEST, records["2026-03-03"])
        assertEquals(null, records["2026-06-21"])
        assertEquals(null, records["2025-06-01"])
    }

    private fun period(id: Long, start: String, end: String, score: Int?, star: Boolean = true) =
        PeriodRecord(PeriodEntity(id, LocalDate.parse(start), LocalDate.parse(end), score, "Voyage", star))

    private val periods = listOf(
        period(1, "2026-05-01", "2026-06-21", 20),
        period(2, "2026-06-10", "2026-06-21", 93),
        period(3, "2025-12-20", "2026-01-04", null),
        period(4, "2026-08-01", "2026-08-20", 99, star = false),
    )
    private val mixed = memorables(days, periods, MemorableThresholds())

    private fun names(sort: MemorableSort, filter: MemorableFilter = MemorableFilter.ALL) = mixed.filter(filter::accepts).sorted(sort).map {
        when (it) {
            is MemorableDay -> it.date.toString()
            is MemorableMoment -> "m${it.record.moment.id}"
            is MemorablePeriod -> "p${it.record.period.id}"
        }
    }

    @Test
    fun `jours et periodes melanges, une periode a son dernier jour, une seule fois`() {
        val newest = listOf("2026-09-01", "2026-07-18", "2026-06-21", "p2", "p1", "2026-03-03", "2026-02-14", "p3", "2025-06-01")
        assertEquals(newest, names(MemorableSort.NEWEST))
        assertEquals("ordre par défaut", newest, mixed.map { if (it is MemorablePeriod) "p${it.record.period.id}" else "${it.date}" })
        assertEquals(
            listOf("2025-06-01", "p3", "2026-02-14", "2026-03-03", "2026-06-21", "p2", "p1", "2026-07-18", "2026-09-01"),
            names(MemorableSort.OLDEST),
        )
    }

    @Test
    fun `tri par note - sans note a la fin, a egalite le plus recent d'abord`() {
        assertEquals(
            listOf("2026-07-18", "2025-06-01", "2026-06-21", "p2", "2026-02-14", "p1", "2026-03-03", "2026-09-01", "p3"),
            names(MemorableSort.BEST),
        )
        assertEquals(
            listOf("2026-03-03", "p1", "2026-02-14", "2026-06-21", "p2", "2025-06-01", "2026-07-18", "2026-09-01", "p3"),
            names(MemorableSort.WORST),
        )
    }

    @Test
    fun `une periode n'est memorable que par son etoile, jamais par sa note`() {
        assertEquals(listOf("2026-07-18", "2026-06-21", "2025-06-01"), names(MemorableSort.NEWEST, MemorableFilter.HIGH))
        assertEquals(
            listOf("2026-09-01", "2026-07-18", "p2", "p1", "2026-02-14", "p3"),
            names(MemorableSort.NEWEST, MemorableFilter.MANUAL),
        )
    }

    @Test
    fun `un moment et sa journee sont memorables chacun de son cote`() {
        fun moment(id: Long, date: String, time: LocalTime, memorable: Boolean, score: Int = 50, night: Boolean = false) =
            MomentRecord(MomentEntity(id, LocalDate.parse(date), time, score, "m$id", night, memorable), emptyList())
        fun day(date: String, star: Boolean, vararg moments: MomentRecord) =
            DayRecord(DayEntity(LocalDate.parse(date), 50, null, star), emptyList(), moments.toList()).summary()
        val all = memorables(
            listOf(
                day("2026-09-10", false, moment(1, "2026-09-10", LocalTime.of(8, 0), true), moment(2, "2026-09-10", LocalTime.of(1, 0), true, night = true), moment(3, "2026-09-10", LocalTime.of(9, 0), false, 99)),
                day("2026-09-11", true, moment(4, "2026-09-11", LocalTime.of(8, 0), false)),
                day("2026-09-12", true, moment(5, "2026-09-12", LocalTime.of(8, 0), true)),
            ),
            emptyList(), MemorableThresholds(),
        )
        fun names(kind: MemorableKind) = all.filter(kind::accepts).map { (it as? MemorableMoment)?.record?.moment?.reason ?: it.date.toString() }
        assertEquals("la journée d'abord, puis ses moments du dernier au premier", listOf("2026-09-12", "m5", "2026-09-11", "m2", "m1"), names(MemorableKind.ALL))
        assertEquals(listOf("2026-09-12", "2026-09-11"), names(MemorableKind.DAYS))
        assertEquals(listOf("m5", "m2", "m1"), names(MemorableKind.MOMENTS))
        assertEquals(emptyList<String>(), names(MemorableKind.PERIODS))
    }
}
