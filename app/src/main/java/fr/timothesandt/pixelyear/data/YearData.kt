package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.ClosedDay
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.memorableReasons
import java.time.LocalDate

/** Une année telle qu'on la montre. */
data class YearData(
    val year: Int,
    val days: Map<LocalDate, DayEntity>,
    val stats: YearStats?,
    val thresholds: MemorableThresholds,
    /** Année de la plus ancienne journée enregistrée, toutes années confondues. */
    val firstYear: Int?,
) {
    val ratedCount: Int = days.values.count { it.globalScore != null }

    fun scoreOf(date: LocalDate): Int? = days[date]?.globalScore

    fun memorable(date: LocalDate): Set<MemorableReason> =
        days[date]?.let { memorableReasons(it.globalScore, it.manuallyMemorable, thresholds) }.orEmpty()

    companion object {
        fun of(year: Int, days: List<DayEntity>, thresholds: MemorableThresholds, firstYear: Int?) = YearData(
            year = year,
            days = days.associateBy { it.date },
            stats = YearStats.of(year, days.closed()),
            thresholds = thresholds,
            firstYear = firstYear,
        )
    }
}

fun List<DayEntity>.closed(): List<ClosedDay> =
    mapNotNull { day -> day.globalScore?.let { ClosedDay(day.date, it) } }
