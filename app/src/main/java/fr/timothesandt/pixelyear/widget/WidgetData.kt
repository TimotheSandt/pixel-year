package fr.timothesandt.pixelyear.widget

import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.data.memorableDays
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearCalendar
import java.time.LocalDate
import kotlin.math.roundToInt

/** Ce que montrent les quatre widgets. */
data class WidgetData(
    val today: LocalDate,
    val year: YearData,
    val lastMemorable: MemorableDay?,
    /** Moyenne de chaque mois, de janvier à décembre ; nulle sans journée close. */
    val monthAverages: List<Int?>,
    val memorableCount: Int,
) {
    val daysLeft: Int = YearCalendar.daysRemaining(today)

    companion object {
        fun of(today: LocalDate, days: List<DayEntity>, thresholds: MemorableThresholds): WidgetData {
            // Un import peut contenir des jours à venir : ils n'existent pas encore.
            val past = days.filter { it.date <= today }
            val inYear = past.filter { it.date.year == today.year }
            val memorable = memorableDays(past, thresholds)
            return WidgetData(
                today = today,
                year = YearData.of(today.year, inYear, thresholds, past.minOfOrNull { it.date.year }),
                lastMemorable = memorable.firstOrNull(),
                monthAverages = (1..12).map { month ->
                    inYear.filter { it.date.monthValue == month }.mapNotNull { it.globalScore }
                        .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
                },
                memorableCount = memorable.count { it.day.date.year == today.year },
            )
        }
    }
}
