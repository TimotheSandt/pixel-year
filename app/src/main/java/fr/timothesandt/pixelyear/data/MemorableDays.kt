package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.recordOf
import fr.timothesandt.pixelyear.domain.memorableReasons as reasonsFor

data class MemorableDay(val day: DaySummary, val reasons: Set<MemorableReason>, val record: YearRecord?)

enum class MemorableFilter(private val reason: MemorableReason?) {
    ALL(null),
    HIGH(MemorableReason.VERY_HIGH),
    LOW(MemorableReason.VERY_LOW),
    MANUAL(MemorableReason.MANUAL);

    fun accepts(day: MemorableDay): Boolean = reason == null || reason in day.reasons
}

/** Les jours mémorables de toutes les années, du plus récent au plus ancien. */
fun memorableDays(days: List<DaySummary>, thresholds: MemorableThresholds): List<MemorableDay> {
    val stats = days.groupBy { it.date.year }.mapValues { (year, inYear) -> YearStats.of(year, inYear.scored()) }
    return days.sortedByDescending { it.date }.mapNotNull { day ->
        day.memorableReasons(thresholds)
            .takeIf { it.isNotEmpty() }
            ?.let { MemorableDay(day, it, stats[day.date.year]?.recordOf(day.date)) }
    }
}

/** Très haute ou très basse, une période ne rend pas tous ses jours mémorables : seule l'étoile compte alors. */
fun DaySummary.memorableReasons(thresholds: MemorableThresholds): Set<MemorableReason> =
    reasonsFor(score.takeIf { periods.isEmpty() }, manuallyMemorable, thresholds)
