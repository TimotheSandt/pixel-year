package fr.timothesandt.pixelyear.widget

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.DaySummary
import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.PeriodValues
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.data.daySummaries
import fr.timothesandt.pixelyear.data.memorables
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearCalendar
import java.time.LocalDate
import kotlin.math.roundToInt

/** Ce que montrent les widgets. */
data class WidgetData(
    val today: LocalDate,
    val year: YearData,
    val lastMemorable: Memorable?,
    /** Moyenne de chaque mois, de janvier à décembre ; nulle sans journée notée. */
    val monthAverages: List<Int?>,
    val memorableCount: Int,
    val todayNotes: TodayNotes,
) {
    val daysLeft: Int = YearCalendar.daysRemaining(today)

    companion object {
        fun of(
            today: LocalDate,
            records: List<DayRecord>,
            thresholds: MemorableThresholds,
            categories: List<CriterionEntity>,
            canUndo: Boolean = false,
            periods: List<PeriodRecord> = emptyList(),
        ): WidgetData = of(
            today,
            daySummaries(records, periods, to = today),
            thresholds,
            todayNotes = TodayNotes.of(
                records.find { it.day.date == today } ?: DayRecord(DayEntity(today)),
                categories,
                periods.filter { today in it },
            ).copy(canUndo = canUndo),
            periods = periods,
        )

        fun of(
            today: LocalDate,
            days: List<DaySummary>,
            thresholds: MemorableThresholds,
            todayNotes: TodayNotes = TodayNotes(),
            periods: List<PeriodRecord> = emptyList(),
        ): WidgetData {
            // Un import peut contenir des jours à venir : ils n'existent pas encore.
            val past = days.filter { it.date <= today }
            val inYear = past.filter { it.date.year == today.year }
            val memorable = memorables(past, periods.filter { it.period.start <= today }, thresholds)
            return WidgetData(
                today = today,
                year = YearData.of(today.year, inYear, thresholds, past.minOfOrNull { it.date.year }),
                lastMemorable = memorable.firstOrNull(),
                monthAverages = (1..12).map { month ->
                    inYear.filter { it.date.monthValue == month }.mapNotNull { it.score }
                        .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
                },
                memorableCount = memorable.count { it.date.year == today.year },
                todayNotes = todayNotes,
            )
        }
    }
}

/** La journée en cours, pour le widget « Aujourd'hui ». */
data class TodayNotes(
    /** Note globale, sinon estimation ; nulle si rien n'est noté. */
    val score: Int? = null,
    val estimated: Boolean = false,
    /** La note est celle d'une période : la journée n'est pas close. */
    val fromPeriod: Boolean = false,
    /** Une note rapide vient d'être posée depuis le widget et peut être annulée. */
    val canUndo: Boolean = false,
    /** Nom et valeur des catégories notées, dans leur ordre, pour la journée ou dans un moment. */
    val categories: List<Pair<String, Int>> = emptyList(),
    val memorable: Boolean = false,
    val reason: String? = null,
) {
    companion object {
        fun of(record: DayRecord, categories: List<CriterionEntity>, periods: List<PeriodRecord>): TodayNotes {
            val values = PeriodValues(periods)
            val summary = record.summary(values)
            return TodayNotes(
                score = summary.score,
                estimated = summary.estimated && summary.score != null && summary.periods.isEmpty(),
                fromPeriod = summary.periods.isNotEmpty(),
                categories = categories.mapNotNull { category ->
                    record.categoryValue(category.id, values)?.let { category.name to it.score }
                },
                memorable = summary.manuallyMemorable,
                reason = summary.reason ?: periods.firstNotNullOfOrNull { it.period.text },
            )
        }
    }
}
