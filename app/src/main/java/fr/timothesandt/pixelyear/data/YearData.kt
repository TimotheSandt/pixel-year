package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.memorableReasons
import java.time.LocalDate

/** Une année telle qu'on la montre. */
data class YearData(
    val year: Int,
    val days: Map<LocalDate, DaySummary>,
    val stats: YearStats?,
    val thresholds: MemorableThresholds,
    /** Année de la plus ancienne journée enregistrée, toutes années confondues. */
    val firstYear: Int?,
) {
    val ratedCount: Int = days.values.count { it.score != null }

    fun scoreOf(date: LocalDate): Int? = days[date]?.score

    /** La valeur montrée vient-elle d'une estimation ? */
    fun isEstimated(date: LocalDate): Boolean = days[date]?.run { score != null && estimated } == true

    fun memorable(date: LocalDate): Set<MemorableReason> =
        days[date]?.let { memorableReasons(it.score, it.manuallyMemorable, thresholds) }.orEmpty()

    companion object {
        fun of(year: Int, days: List<DaySummary>, thresholds: MemorableThresholds, firstYear: Int?) = YearData(
            year = year,
            days = days.associateBy { it.date },
            stats = YearStats.of(year, days.scored()),
            thresholds = thresholds,
            firstYear = firstYear,
        )
    }
}

fun List<DaySummary>.scored(): List<ScoredDay> =
    mapNotNull { day -> day.score?.let { ScoredDay(day.date, it) } }
