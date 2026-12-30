package fr.timothesandt.pixelyear.ui.memorable

import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.memorableReasons
import fr.timothesandt.pixelyear.domain.recordOf
import fr.timothesandt.pixelyear.ui.year.closed

data class MemorableDay(val day: DayEntity, val reasons: Set<MemorableReason>, val record: YearRecord?)

enum class MemorableFilter(private val reason: MemorableReason?) {
    ALL(null),
    HIGH(MemorableReason.VERY_HIGH),
    LOW(MemorableReason.VERY_LOW),
    MANUAL(MemorableReason.MANUAL);

    fun accepts(day: MemorableDay): Boolean = reason == null || reason in day.reasons
}

/** Les jours mémorables de toutes les années, du plus récent au plus ancien. */
fun memorableDays(days: List<DayEntity>, thresholds: MemorableThresholds): List<MemorableDay> {
    val stats = days.groupBy { it.date.year }.mapValues { (year, inYear) -> YearStats.of(year, inYear.closed()) }
    return days.sortedByDescending { it.date }.mapNotNull { day ->
        memorableReasons(day.globalScore, day.manuallyMemorable, thresholds)
            .takeIf { it.isNotEmpty() }
            ?.let { MemorableDay(day, it, stats[day.date.year]?.recordOf(day.date)) }
    }
}
