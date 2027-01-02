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

    /** Jours d'un tag avant de le compter parmi les plus présents. Aucune moyenne n'en est tirée. */
    const val TAG_USE_DAYS = 3

    /** Le dixième des journées les mieux notées ne veut rien dire s'il tient en moins de jours que cela. */
    const val PEAK_DAYS = 5
    const val PEAK_TAG_DAYS = 3
    const val PEAK_TAGS = 4

    /** Pour donner la moyenne d'un jour de la semaine, d'une partie de la journée ou d'une ville. */
    const val SLICE_DAYS = 5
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
data class TagGap(val tag: Long, val days: Int, val with: Int, val without: Int, /** Jours notés sans lui. */ val others: Int = 0) {
    val gap: Int get() = with - without
    val size: Int get() = abs(gap)
    val isWide: Boolean get() = size >= RecapRules.GAP
}

/** Les tags dont les journées sont nettement meilleures, et nettement moins bonnes, du plus grand écart au plus petit. */
data class TagsRecap(val better: List<TagGap>, val worse: List<TagGap>) {
    companion object {
        /** [tagged] : les jours de chaque tag. Ceux sans note ne comptent pas. Nul si rien ne ressort. */
        fun of(days: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>): TagsRecap? {
            val gaps = tagged.mapNotNull { (tag, dates) ->
                val (with, without) = days.partition { it.date in dates }
                if (minOf(with.size, without.size) < RecapRules.TAG_DAYS) return@mapNotNull null
                TagGap(tag, with.size, checkNotNull(DayRules.mean(with.map { it.score })), checkNotNull(DayRules.mean(without.map { it.score })), without.size)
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
            return longestOf(days.filter { it.score >= GOOD }.map { it.date }, SHORTEST)
        }

        /** La plus longue suite de dates, si elle a au moins [shortest] jours. */
        fun longestOf(dates: List<LocalDate>, shortest: Int): Streak? {
            val all = mutableListOf<Streak>()
            dates.distinct().sorted().forEach { date ->
                val last = all.lastOrNull()
                if (last != null && last.last.plusDays(1) == date) all[all.lastIndex] = last.copy(last = date) else all += Streak(date, date)
            }
            return all.maxByOrNull { it.days }?.takeIf { it.days >= shortest }
        }
    }
}

/** La moyenne d'une part des jours : un jour de la semaine, une partie de la journée, une ville. */
data class Slice<K>(val key: K, val average: Int, val dates: List<LocalDate>) {
    val days: Int get() = dates.size
}

/** [high] et [low] : celles dont l'écart avec les autres ne peut guère être un hasard. Souvent, il n'y en a pas. */
data class SlicesRecap<K>(val average: Int, val slices: List<Slice<K>>, val high: Slice<K>?, val low: Slice<K>?) {
    companion object {
        /** Une valeur par jour et par part. Nul s'il n'y a pas deux parts avec assez de jours : rien à comparer. */
        fun <K : Comparable<K>> of(values: List<Pair<K, ScoredDay>>): SlicesRecap<K>? {
            val sorted = values.sortedBy { it.second.date }
            fun mean(part: List<Pair<K, ScoredDay>>) = checkNotNull(DayRules.mean(part.map { it.second.score }))
            val slices = sorted.groupBy { it.first }.filterValues { it.size >= RecapRules.SLICE_DAYS }.toSortedMap()
                .map { (key, part) -> Slice(key, mean(part), part.map { it.second.date }) }
            if (slices.size < 2) return null
            // La plus à part d'abord. L'autre se cherche sans elle : un très bon dimanche ferait paraître mauvais un jour ordinaire.
            val first = apart(sorted, slices)
            val second = first?.let { (slice) -> apart(sorted.filter { it.first != slice.key }, slices - slice) }
            val found = listOfNotNull(first, second)
            return SlicesRecap(mean(sorted), slices, found.find { it.second > 0 }?.first, found.find { it.second < 0 }?.first)
        }

        /** La part la plus éloignée du reste et son écart, si ce n'est pas un hasard. */
        private fun <K> apart(values: List<Pair<K, ScoredDay>>, slices: List<Slice<K>>): Pair<Slice<K>, Int>? {
            val scores = DoubleArray(values.size) { values[it].second.score.toDouble() }
            val follows = follows(values.map { it.second.date })
            val kept = Chance.kept(slices.map { slice -> Chance.probability(DoubleArray(values.size) { if (values[it].first == slice.key) 1.0 else 0.0 }, scores, follows) })
            return slices.filterIndexed { i, _ -> kept[i] }.mapNotNull { slice ->
                DayRules.mean(values.filter { it.first != slice.key }.map { it.second.score })?.let { slice to slice.average - it }
            }.filter { abs(it.second) >= RecapRules.GAP }.maxByOrNull { abs(it.second) }
        }
    }
}

/** Quand un moment a été vécu. */
enum class DayPart {
    MORNING, AFTERNOON, EVENING, NIGHT;

    companion object {
        /** [afterMidnight] : dans la nuit qui termine sa journée. */
        fun of(hour: Int, afterMidnight: Boolean): DayPart = when {
            afterMidnight || hour < 5 -> NIGHT
            hour < 12 -> MORNING
            hour < 18 -> AFTERNOON
            else -> EVENING
        }
    }
}

/** Le plus grand changement entre deux mois qui se suivent, tous deux assez notés. Nul en dessous d'un point. */
fun MonthsRecap.biggestChange(): Pair<MonthAverage, MonthAverage>? = months.zipWithNext()
    .filter { (a, b) -> b.month == a.month + 1 && minOf(a.days, b.days) >= RecapRules.MONTH_DAYS && abs(b.average - a.average) >= 10 }
    .maxByOrNull { (a, b) -> abs(b.average - a.average) }
