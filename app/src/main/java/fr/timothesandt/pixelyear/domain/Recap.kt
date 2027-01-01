package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** En dessous de ces nombres de jours, une moyenne ne dit rien : elle n'est pas montrée. */
object RecapRules {
    /** Pour dire qu'un mois est le meilleur ou le plus dur. */
    const val MONTH_DAYS = 5

    /** Pour suivre une catégorie : autant de jours dans chaque moitié que [MONTH_DAYS]. */
    const val CATEGORY_DAYS = 10

    /** Jours notés avec un tag, et autant sans lui. */
    const val TAG_DAYS = 5

    /** Un demi-point, en dessous duquel un écart n'est pas relevé. */
    const val GAP = 5
}

/** [month] de 1 à 12. La moyenne est arrondie comme elle s'affiche : deux mois affichés égaux le sont. */
data class MonthAverage(val month: Int, val average: Int, val days: Int)

fun monthAverages(days: List<ScoredDay>): List<MonthAverage> = days.groupBy { it.date.monthValue }.toSortedMap()
    .map { (month, inMonth) -> MonthAverage(month, checkNotNull(DayRules.mean(inMonth.map { it.score })), inMonth.size) }

/** Les mois de l'année. [best] et [worst] à égalité contiennent plusieurs mois. */
data class MonthsRecap(val months: List<MonthAverage>, val best: List<MonthAverage>, val worst: List<MonthAverage>) {
    companion object {
        /** Nul s'il n'y a pas deux mois assez notés et différents : rien à comparer. */
        fun of(days: List<ScoredDay>): MonthsRecap? {
            val months = monthAverages(days)
            val compared = months.filter { it.days >= RecapRules.MONTH_DAYS }
            val high = compared.maxOfOrNull { it.average } ?: return null
            val low = compared.minOf { it.average }
            if (high == low) return null
            return MonthsRecap(months, compared.filter { it.average == high }, compared.filter { it.average == low })
        }
    }
}

enum class Trend { UP, STEADY, DOWN }

/** Comment une valeur a changé entre la première et la seconde moitié de ses jours notés. */
data class Evolution(val average: Int, val days: Int, val months: List<MonthAverage>, val before: Int, val after: Int) {
    val trend: Trend
        get() = when {
            after - before >= RecapRules.GAP -> Trend.UP
            before - after >= RecapRules.GAP -> Trend.DOWN
            else -> Trend.STEADY
        }

    companion object {
        fun of(days: List<ScoredDay>): Evolution? {
            if (days.size < RecapRules.CATEGORY_DAYS) return null
            val sorted = days.sortedBy { it.date }
            fun mean(part: List<ScoredDay>) = checkNotNull(DayRules.mean(part.map { it.score }))
            val half = sorted.size / 2
            return Evolution(mean(sorted), sorted.size, monthAverages(sorted), mean(sorted.take(half)), mean(sorted.drop(half)))
        }
    }
}

/** Les journées qui ont un tag à côté de celles qui ne l'ont pas. Une coïncidence, jamais une cause. */
data class TagGap(val tag: Long, val days: Int, val with: Int, val without: Int) {
    val gap: Int get() = with - without
}

/** Les tags dont les journées sont nettement meilleures, et nettement moins bonnes, du plus grand écart au plus petit. */
data class TagsRecap(val better: List<TagGap>, val worse: List<TagGap>) {
    companion object {
        /** [tagged] : les jours de chaque tag. Ceux sans note ne comptent pas. Nul si rien ne ressort. */
        fun of(days: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>): TagsRecap? {
            val gaps = tagged.mapNotNull { (tag, dates) ->
                val (with, without) = days.partition { it.date in dates }
                if (minOf(with.size, without.size) < RecapRules.TAG_DAYS) return@mapNotNull null
                TagGap(tag, with.size, checkNotNull(DayRules.mean(with.map { it.score })), checkNotNull(DayRules.mean(without.map { it.score })))
            }
            val better = gaps.filter { it.gap >= RecapRules.GAP }.sortedByDescending { it.gap }
            val worse = gaps.filter { it.gap <= -RecapRules.GAP }.sortedBy { it.gap }
            return if (better.isEmpty() && worse.isEmpty()) null else TagsRecap(better, worse)
        }
    }
}

/** [count] éléments pris régulièrement du premier au dernier, sans en répéter. */
fun <T> List<T>.spread(count: Int): List<T> {
    if (size <= count) return this
    if (count <= 1) return take(count)
    return List(count) { this[it * (size - 1) / (count - 1)] }
}

/** Des journées de suite, toutes notées [GOOD] ou plus. */
data class Streak(val first: LocalDate, val last: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(first, last).toInt() + 1

    companion object {
        /** À partir d'ici, une journée compte comme bonne. */
        const val GOOD = 70
        private const val SHORTEST = 3

        /** La plus longue, la première à égalité. Un jour sans note la coupe. Nulle en dessous de trois jours. */
        fun longest(days: List<ScoredDay>): Streak? {
            val good = days.filter { it.score >= GOOD }.map { it.date }.distinct().sorted()
            val all = mutableListOf<Streak>()
            good.forEach { date ->
                val last = all.lastOrNull()
                if (last != null && last.last.plusDays(1) == date) all[all.lastIndex] = last.copy(last = date) else all += Streak(date, date)
            }
            return all.maxByOrNull { it.days }?.takeIf { it.days >= SHORTEST }
        }
    }
}

/** Le plus grand changement entre deux mois qui se suivent, tous deux assez notés. Nul en dessous d'un point. */
fun MonthsRecap.biggestChange(): Pair<MonthAverage, MonthAverage>? = months.zipWithNext()
    .filter { (a, b) -> b.month == a.month + 1 && minOf(a.days, b.days) >= RecapRules.MONTH_DAYS && abs(b.average - a.average) >= 10 }
    .maxByOrNull { (a, b) -> abs(b.average - a.average) }
