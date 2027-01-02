package fr.timothesandt.pixelyear.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * À partir de quand une année a de quoi parler d'un sujet. Sous ces seuils, le sujet n'existe pas : une story de remplissage
 * serait pire que pas de story. Une moyenne sur moins de [AVERAGE_DAYS] jours n'est jamais donnée sans dire sur combien elle porte.
 */
object StoryRules {
    const val AVERAGE_DAYS = 5

    /** Jours notés pour raconter l'année en stories. */
    const val YEAR_DAYS = 5

    /** En dessous, l'année est annoncée comme à peine commencée. */
    const val FEW_DAYS = 30

    /** Mois comparables avant d'en mettre un à part : avec deux, la story des mois a déjà tout dit. */
    const val COMPARED_MONTHS = 3
    const val STREAK_DAYS = 3

    /** Jours de la semaine qui ont leur moyenne. */
    const val WEEKDAYS = 5
    const val TAGS_SHOWN = 3
    const val PHOTOS = 3
    const val ALBUM_PHOTOS = 5
    const val MEMORABLES = 2
    const val CATEGORIES = 2
    const val PERIOD_DAYS = 2

    /** Une journée basse, et de combien de fois il faut être remonté pour en parler. */
    const val LOW = 35
    const val RECOVERIES = 3

    /** Sans note plus longtemps que cela, on ne sait pas quand la personne est remontée. */
    const val LONGEST_SILENCE = 7L

    /** Une nuit notée sous ce seuil est une mauvaise nuit. */
    const val BAD_NIGHT = 50

    /** Jours notés dans chacune des deux années. */
    const val YEARS_DAYS = 20

    /** Jours où deux catégories sont notées, et force minimale de leur lien. */
    const val TOGETHER_DAYS = 20
    const val TOGETHER_LINK = 0.3

    /** Combien d'un même genre au plus, pour qu'une année ne soit pas qu'une suite de tags ou de citations. */
    const val MOST_TAGS = 4
    const val MOST_PAIRS = 2
    const val MOST_ALBUMS = 2
    const val MOST_QUOTES = 6

    /** Stories d'un récap, la dernière comprise. Le minimum ne vaut que si l'année a autant de sujets. */
    const val FEWEST = 4
    const val MOST = 20
    const val FEWEST_CLASSIC = 2

    /** De même pour un mois : trente jours n'ont pas de quoi en remplir vingt. */
    const val MONTH_FEWEST = 3
    const val MONTH_MOST = 6

    /** Jours notés pour qu'une année se compare à une autre sans réserve. En dessous, elle est dite incomplète. */
    const val FULL_YEAR_DAYS = 300

    /** Un tag qui n'a plus servi depuis tant de jours a disparu. */
    const val GONE_DAYS = 365L
}

/** Stories d'un récap de cette portée, la dernière comprise. */
val RecapScope.fewest: Int get() = if (this is RecapScope.Month) StoryRules.MONTH_FEWEST else StoryRules.FEWEST
val RecapScope.most: Int get() = if (this is RecapScope.Month) StoryRules.MONTH_MOST else StoryRules.MOST

/** Citations proposées, et celles que l'app montre quand personne d'autre ne choisit. */
val RecapScope.offeredQuotes: Int get() = if (this == RecapScope.All) 10 else StoryRules.MOST_QUOTES
val RecapScope.shownQuotes: Int get() = when (this) {
    is RecapScope.Month -> 1
    is RecapScope.Year -> 2
    RecapScope.All -> 4
}

enum class Season(vararg val months: Int) {
    WINTER(12, 1, 2), SPRING(3, 4, 5), SUMMER(6, 7, 8), AUTUMN(9, 10, 11);

    companion object {
        fun of(date: LocalDate): Season = entries.first { date.monthValue in it.months }
    }
}

/** Les saisons assez notées, dans l'ordre. L'hiver est celui de l'année civile : janvier, février et décembre. Vide s'il n'y en a qu'une. */
fun seasons(days: List<ScoredDay>): List<Slice<Season>> = days.groupBy { Season.of(it.date) }.toSortedMap()
    .filterValues { it.size >= StoryRules.AVERAGE_DAYS }
    .map { (season, on) -> Slice(season, mean(on), on.map { it.date }) }.takeIf { it.size > 1 }.orEmpty()

/** Toutes les plus longues suites de dates : plusieurs à égalité. Vide si elles ont moins de [shortest] jours. */
fun longestStreaks(dates: List<LocalDate>, shortest: Int = StoryRules.STREAK_DAYS): List<Streak> {
    val all = mutableListOf<Streak>()
    dates.distinct().sorted().forEach { date ->
        val last = all.lastOrNull()
        if (last != null && last.last.plusDays(1) == date) all[all.lastIndex] = last.copy(last = date) else all += Streak(date, date)
    }
    val longest = all.maxOfOrNull { it.days } ?: return emptyList()
    return if (longest < shortest) emptyList() else all.filter { it.days == longest }
}

fun Streak.dates(): List<LocalDate> = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()

/** Une passe commencée par une journée basse. [days] : avant la première journée revenue à la moyenne. */
data class Recovery(val low: LocalDate, val back: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(low, back).toInt()
}

/** [lows] : toutes les journées basses. [open] : la dernière passe n'est pas finie. */
data class Recoveries(val lows: List<LocalDate>, val all: List<Recovery>, val open: Boolean) {
    val average: Int get() = checkNotNull(DayRules.mean(all.map { it.days * 10 }))
    val longest: Recovery get() = all.maxBy { it.days }

    companion object {
        /**
         * Nul si la personne n'est pas remontée assez de fois. Une journée basse pendant une passe ne la recommence pas. Les
         * jours d'une période ont tous sa note : ils ne disent ni quand ça a commencé ni quand c'est remonté.
         */
        fun of(days: List<ScoredDay>, average: Int): Recoveries? {
            val sorted = days.filterNot { it.fromPeriod }.sortedBy { it.date }
            val all = mutableListOf<Recovery>()
            var low: LocalDate? = null
            var before: LocalDate? = null
            sorted.forEach { day ->
                // Trop longtemps sans note : on ne sait pas ce qui s'est passé.
                if (before != null && ChronoUnit.DAYS.between(before, day.date) > StoryRules.LONGEST_SILENCE) low = null
                before = day.date
                val since = low
                if (since == null) {
                    if (day.score < StoryRules.LOW) low = day.date
                } else if (day.score >= average) {
                    all += Recovery(since, day.date)
                    low = null
                }
            }
            if (average <= StoryRules.LOW || all.size < StoryRules.RECOVERIES) return null
            return Recoveries(sorted.filter { it.score < StoryRules.LOW }.map { it.date }, all, open = low != null)
        }
    }
}

/** Deux groupes de jours et leur moyenne. [chance] : la probabilité de voir un tel écart s'il ne tenait à rien. */
data class Contrast(val with: List<ScoredDay>, val without: List<ScoredDay>, val chance: Double) {
    val withAverage: Int get() = mean(with)
    val withoutAverage: Int get() = mean(without)
    val gap: Int get() = withAverage - withoutAverage
    val isWide: Boolean get() = abs(gap) >= RecapRules.GAP

    companion object {
        /** Nul s'il n'y a pas assez de jours d'un côté ou de l'autre. */
        fun of(days: List<ScoredDay>, chosen: Set<LocalDate>): Contrast? {
            val sorted = days.sortedBy { it.date }
            val (with, without) = sorted.partition { it.date in chosen }
            if (minOf(with.size, without.size) < StoryRules.AVERAGE_DAYS) return null
            val has = DoubleArray(sorted.size) { if (sorted[it].date in chosen) 1.0 else 0.0 }
            val scores = DoubleArray(sorted.size) { sorted[it].score.toDouble() }
            return Contrast(with, without, Chance.probability(has, scores, follows(sorted.map { it.date })))
        }

        /** Deux morceaux du temps, [now] après [then] ou à côté : voir [Chance.between]. Nul s'il n'y a pas assez de jours. */
        fun between(then: List<ScoredDay>, now: List<ScoredDay>): Contrast? {
            if (minOf(then.size, now.size) < StoryRules.AVERAGE_DAYS) return null
            val (first, second) = then.sortedBy { it.date } to now.sortedBy { it.date }
            fun scores(days: List<ScoredDay>) = DoubleArray(days.size) { days[it].score.toDouble() }
            return Contrast(second, first, Chance.between(scores(first), follows(first.map { it.date }), scores(second), follows(second.map { it.date })))
        }

        /** Le lendemain des jours [chosen], comparé au lendemain des autres jours notés. */
        fun nextDay(days: List<ScoredDay>, chosen: Set<LocalDate>): Contrast? {
            val known = days.map { it.date }.toSet()
            return of(days.filter { it.date.minusDays(1) in known }, chosen.map { it.plusDays(1) }.toSet())
        }
    }
}

/** Deux catégories qui bougent ensemble. [link] de -1 (en sens contraire) à 1 (du même pas). */
data class Together(val first: Long, val second: Long, val dates: List<LocalDate>, val link: Double, val chance: Double)

/** Toutes les paires assez notées, liées ou non : c'est à l'appelant d'écarter celles dues au hasard. */
fun categoriesTogether(categories: Map<Long, List<ScoredDay>>): List<Together> {
    val ids = categories.keys.sorted()
    return ids.flatMapIndexed { i, first ->
        ids.drop(i + 1).mapNotNull { second ->
            val other = categories.getValue(second).associate { it.date to it.score }
            val both = categories.getValue(first).filter { !it.fromPeriod && it.date in other }.sortedBy { it.date }
            if (both.size < StoryRules.TOGETHER_DAYS) return@mapNotNull null
            val x = DoubleArray(both.size) { both[it].score.toDouble() }
            val y = DoubleArray(both.size) { other.getValue(both[it].date).toDouble() }
            Together(first, second, both.map { it.date }, link(x, y), Chance.probability(x, y, follows(both.map { it.date })))
        }
    }
}

private fun link(x: DoubleArray, y: DoubleArray): Double {
    val (meanX, meanY) = x.average() to y.average()
    val product = x.indices.sumOf { (x[it] - meanX) * (y[it] - meanY) }
    val size = sqrt(x.sumOf { (it - meanX) * (it - meanX) } * y.sumOf { (it - meanY) * (it - meanY) })
    return if (size == 0.0) 0.0 else product / size
}

/**
 * Cette année et celle d'avant, sur les mêmes dates : ni une année en cours, ni un journal commencé en mai ne se comparent à une
 * année entière. [from] et [to] : ces dates, dans cette année.
 */
data class TwoYears(val now: List<ScoredDay>, val before: List<ScoredDay>, val from: LocalDate, val to: LocalDate) {
    val nowAverage: Int get() = mean(now)
    val beforeAverage: Int get() = mean(before)

    /** Les mois assez notés dans les deux années, et ceux qui sont mieux notés cette année. */
    val months: List<Pair<MonthAverage, MonthAverage>> = monthAverages(now).filter { it.days >= RecapRules.MONTH_DAYS }.mapNotNull { month ->
        monthAverages(before).find { it.month == month.month && it.days >= RecapRules.MONTH_DAYS }?.let { month to it }
    }
    val better: Int get() = months.count { (now, before) -> now.average > before.average }

    companion object {
        /** [lastDay] : le dernier jour compté de cette année. */
        fun of(now: List<ScoredDay>, before: List<ScoredDay>, lastDay: LocalDate): TwoYears? {
            if (now.isEmpty() || before.isEmpty()) return null
            fun LocalDate.here() = withYear(lastDay.year)
            val from = maxOf(now.minOf { it.date }, before.minOf { it.date }.here())
            val to = minOf(lastDay, before.maxOf { it.date }.here())
            val (kept, same) = now.filter { it.date in from..to } to before.filter { it.date.here() in from..to }
            return if (minOf(kept.size, same.size) < StoryRules.YEARS_DAYS) null else TwoYears(kept, same, from, to)
        }
    }
}

val LocalDate.isWeekend: Boolean get() = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

fun mean(days: List<ScoredDay>): Int = checkNotNull(DayRules.mean(days.map { it.score }))
