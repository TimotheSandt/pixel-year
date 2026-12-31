package fr.timothesandt.pixelyear.data

import java.time.LocalDate

/**
 * Chaque journée telle qu'on la montre : sa note globale, sinon la note de sa période, sinon son estimation.
 * Les jours d'une période notée existent ici même si rien d'autre n'y est enregistré, dans [from]..[to].
 */
fun daySummaries(
    records: List<DayRecord>,
    periods: List<PeriodEntity>,
    from: LocalDate = LocalDate.MIN,
    to: LocalDate = LocalDate.MAX,
): List<DaySummary> {
    val covering = periods.filter { it.score != null }.flatMap { period ->
        generateSequence(maxOf(period.start, from)) { it.plusDays(1) }
            .takeWhile { it <= minOf(period.end, to) }
            .map { it to period }
    }.toMap()
    val recorded = records.map { it.summary(covering[it.day.date]) }
    val known = records.map { it.day.date }.toSet()
    val filled = covering.filterKeys { it !in known }.map { (date, period) -> DayRecord(DayEntity(date)).summary(period) }
    return (recorded + filled).sortedBy { it.date }
}
