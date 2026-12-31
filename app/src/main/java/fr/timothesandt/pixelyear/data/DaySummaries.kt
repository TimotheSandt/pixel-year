package fr.timothesandt.pixelyear.data

import java.time.LocalDate

/** Une journée et ce que ses périodes lui apportent. Rien n'est recopié dans la base. */
data class CompletedDay(val record: DayRecord, val periods: PeriodValues) {
    fun summary(): DaySummary = record.summary(periods)
    fun categoryValue(categoryId: Long): CategoryValue? = record.categoryValue(categoryId, periods)
}

/**
 * Les journées enregistrées, et celles qu'une période note même si rien d'autre n'y est enregistré,
 * dans [from]..[to]. Un texte seul n'ajoute aucune journée.
 */
fun completedDays(
    records: List<DayRecord>,
    periods: List<PeriodRecord>,
    from: LocalDate = LocalDate.MIN,
    to: LocalDate = LocalDate.MAX,
): List<CompletedDay> {
    val covering = periods.filter { it.value != null }.flatMap { period ->
        generateSequence(maxOf(period.period.start, from)) { it.plusDays(1) }
            .takeWhile { it <= minOf(period.period.end, to) }
            .map { it to period }
    }.groupBy({ it.first }, { it.second }).mapValues { PeriodValues(it.value) }
    val known = records.map { it.day.date }.toSet()
    val filled = covering.keys.filter { it !in known }.map { DayRecord(DayEntity(it)) }
    return (records + filled).sortedBy { it.day.date }.map { CompletedDay(it, covering[it.day.date] ?: PeriodValues.NONE) }
}

/** Chaque journée telle qu'on la montre : voir [DayRecord.summary]. */
fun daySummaries(
    records: List<DayRecord>,
    periods: List<PeriodRecord>,
    from: LocalDate = LocalDate.MIN,
    to: LocalDate = LocalDate.MAX,
): List<DaySummary> = completedDays(records, periods, from, to).map { it.summary() }
