package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.memorableReasons as reasonsFor
import fr.timothesandt.pixelyear.domain.recordOf
import java.time.LocalDate

/** Ce que montre l'onglet Mémorables : une journée, ou une période entière, une seule fois. */
sealed interface Memorable {
    /** Sa place dans l'ordre du temps : le dernier jour d'une période. */
    val date: LocalDate
    val score: Int?
    val reasons: Set<MemorableReason>
}

data class MemorableDay(val day: DaySummary, override val reasons: Set<MemorableReason>, val record: YearRecord?) : Memorable {
    override val date: LocalDate get() = day.date
    override val score: Int? get() = day.score
}

/** Une période marquée d'une étoile : jamais mémorable à cause de sa seule note. */
data class MemorablePeriod(val record: PeriodRecord) : Memorable {
    override val date: LocalDate get() = record.period.end
    override val score: Int? get() = record.value
    override val reasons: Set<MemorableReason> get() = setOf(MemorableReason.MANUAL)
}

enum class MemorableFilter(private val reason: MemorableReason?) {
    ALL(null),
    HIGH(MemorableReason.VERY_HIGH),
    LOW(MemorableReason.VERY_LOW),
    MANUAL(MemorableReason.MANUAL);

    fun accepts(memorable: Memorable): Boolean = reason == null || reason in memorable.reasons
}

/** Le même jour : la journée d'abord, puis les périodes, la plus courte en premier. */
private val sameDate: Comparator<Memorable> =
    compareByDescending<Memorable> { (it as? MemorablePeriod)?.record?.period?.start ?: LocalDate.MAX }
        .thenBy { (it as? MemorablePeriod)?.record?.period?.id ?: 0 }
private val newest: Comparator<Memorable> = compareByDescending<Memorable> { it.date }.then(sameDate)

/** À note égale, le plus récent d'abord. Ce qui n'a pas de note va à la fin. */
enum class MemorableSort(internal val order: Comparator<Memorable>) {
    NEWEST(newest),
    OLDEST(compareBy<Memorable> { it.date }.then(sameDate)),
    BEST(compareBy<Memorable, Int?>(nullsLast(reverseOrder())) { it.score }.then(newest)),
    WORST(compareBy<Memorable, Int?>(nullsLast()) { it.score }.then(newest)),
}

fun List<Memorable>.sorted(sort: MemorableSort): List<Memorable> = sortedWith(sort.order)

/** Tout ce qui est mémorable, toutes années confondues, du plus récent au plus ancien. */
fun memorables(days: List<DaySummary>, periods: List<PeriodRecord>, thresholds: MemorableThresholds): List<Memorable> =
    (memorableDays(days, thresholds) + periods.filter { it.period.manuallyMemorable }.map(::MemorablePeriod))
        .sorted(MemorableSort.NEWEST)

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

/**
 * Ce moment est-il mémorable ? La base ne sait pas encore le dire : toujours non. Le seul endroit à changer quand elle le
 * saura, la carte et la liste suivent.
 */
fun MomentRecord.isMemorable(): Boolean = false
