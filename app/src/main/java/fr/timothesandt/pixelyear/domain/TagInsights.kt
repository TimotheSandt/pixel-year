package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import kotlin.math.abs

/** Les jours d'un tag dans l'année. [dates] dans l'ordre. */
data class TagUse(val tag: Long, val dates: List<LocalDate>) {
    val days: Int get() = dates.size

    /** Combien chaque mois, de janvier à décembre. */
    val months: List<Int> = IntArray(12).also { months -> dates.forEach { months[it.monthValue - 1]++ } }.toList()
}

/** Un tag devenu plus ou moins fréquent : ses jours dans les [half] premiers et les [half] derniers jours notés. */
data class TagShift(val tag: Long, val before: Int, val after: Int, val half: Int)

/** L'écart d'un tag sur la note, ou sur une [category]. [solid] : trop grand pour n'être qu'un hasard. */
data class TagEffect(val category: Long?, val gap: TagGap, val solid: Boolean)

/** Deux tags posés les mêmes jours plus souvent que le hasard ne le ferait. */
data class TagPair(val first: Long, val second: Long, val dates: List<LocalDate>)

/** [days] : ses jours parmi ceux d'un groupe ; [all] : ses jours notés de l'année. */
data class TagShare(val tag: Long, val days: Int, val all: Int)

/** Les journées les mieux notées, ou les moins bien. [limit] : la note à partir de laquelle une journée en fait partie. */
data class TagPeak(val limit: Int, val dates: List<LocalDate>, val tags: List<TagShare>)

/** Tout ce que les tags d'une année disent. Des coïncidences, jamais des causes. */
data class TagInsights(
    /** Du plus présent au moins présent. */
    val uses: List<TagUse>,
    /** Du plus grand changement au plus petit. */
    val shifts: List<TagShift>,
    /** Tous ceux qu'on a assez de jours pour mesurer, du plus grand écart au plus petit. */
    val effects: List<TagEffect>,
    /** De la paire la plus fréquente à la moins fréquente. */
    val pairs: List<TagPair>,
    val best: TagPeak?,
    val worst: TagPeak?,
) {
    companion object {
        /** [tagged] : les jours de chaque tag. [categories] : les jours où chaque catégorie est notée. */
        fun of(days: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>, categories: Map<Long, List<ScoredDay>> = emptyMap()): TagInsights {
            val sorted = days.sortedBy { it.date }
            val uses = tagged.filterValues { it.size >= RecapRules.TAG_USE_DAYS }.map { (tag, dates) -> TagUse(tag, dates.sorted()) }.sortedByDescending { it.days }
            // Une journée notée par une période ne dit rien d'elle-même.
            val own = sorted.filterNot { it.fromPeriod }
            return TagInsights(
                uses,
                shifts(sorted, tagged),
                effects(mapOf<Long?, List<ScoredDay>>(null to sorted) + categories, tagged),
                pairs(sorted, tagged),
                peak(own.sortedByDescending { it.score }, sorted, tagged),
                peak(own.sortedBy { it.score }, sorted, tagged),
            )
        }

        private fun effects(measures: Map<Long?, List<ScoredDay>>, tagged: Map<Long, Set<LocalDate>>): List<TagEffect> {
            val found = mutableListOf<Pair<TagEffect, Double>>()
            for ((category, unsorted) in measures) {
                val days = unsorted.sortedBy { it.date }
                val follows = follows(days.map { it.date })
                val scores = DoubleArray(days.size) { days[it].score.toDouble() }
                for ((tag, dates) in tagged) {
                    val has = DoubleArray(days.size) { if (days[it].date in dates) 1.0 else 0.0 }
                    val (with, without) = days.partition { it.date in dates }
                    if (minOf(with.size, without.size) < RecapRules.TAG_DAYS) continue
                    val gap = TagGap(tag, with.size, mean(with), mean(without), without.size)
                    found += TagEffect(category, gap, solid = false) to Chance.probability(has, scores, follows)
                }
            }
            val kept = Chance.kept(found.map { it.second })
            return found.mapIndexed { i, (effect, _) -> effect.copy(solid = kept[i] && effect.gap.isWide) }.sortedByDescending { it.gap.size }
        }

        private fun mean(days: List<ScoredDay>): Int = checkNotNull(DayRules.mean(days.map { it.score }))

        private fun shifts(days: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>): List<TagShift> {
            val half = days.size / 2
            val follows = follows(days.map { it.date })
            val late = DoubleArray(days.size) { if (it < half) 0.0 else 1.0 }
            val found = tagged.mapNotNull { (tag, dates) ->
                val has = DoubleArray(days.size) { if (days[it].date in dates) 1.0 else 0.0 }
                if (has.sum() < RecapRules.TAG_DAYS) return@mapNotNull null
                val shift = TagShift(tag, days.take(half).count { it.date in dates }, days.takeLast(half).count { it.date in dates }, half)
                shift to Chance.probability(late, has, follows)
            }
            val kept = Chance.kept(found.map { it.second })
            return found.filterIndexed { i, _ -> kept[i] }.map { it.first }.filter { it.before != it.after }.sortedByDescending { abs(it.after - it.before) }
        }

        /** Comparés parmi tous les jours notés ou tagués : parmi les seuls jours tagués, deux tags sembleraient s'éviter. */
        private fun pairs(days: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>): List<TagPair> {
            val frequent = tagged.filterValues { it.size >= RecapRules.TAG_DAYS }.toList().sortedByDescending { it.second.size }
            val frame = (days.map { it.date } + tagged.values.flatten()).distinct().sorted()
            val follows = follows(frame)
            val has = frequent.map { (_, dates) -> DoubleArray(frame.size) { if (frame[it] in dates) 1.0 else 0.0 } }
            val found = mutableListOf<Pair<TagPair, Double>>()
            for (a in frequent.indices) for (b in a + 1 until frequent.size) {
                val (first, second) = has[a] to has[b]
                val together = frame.indices.filter { first[it] > 0 && second[it] > 0 }
                val expected = first.sum() * second.sum() / frame.size
                val chance = Chance.probability(first, second, follows)
                // Jamais ensemble compte aussi parmi les comparaisons faites.
                found += TagPair(frequent[a].first, frequent[b].first, if (together.size > expected) together.map { frame[it] } else emptyList()) to chance
            }
            val kept = Chance.kept(found.map { it.second })
            return found.filterIndexed { i, _ -> kept[i] }.map { it.first }.filter { it.dates.size >= RecapRules.TAG_DAYS }.sortedByDescending { it.dates.size }
        }

        /** [ranked] : les journées, les plus marquées d'abord. Un dixième de l'année, et toutes celles à égalité avec la dernière. */
        private fun peak(ranked: List<ScoredDay>, all: List<ScoredDay>, tagged: Map<Long, Set<LocalDate>>): TagPeak? {
            val count = ranked.size / 10
            if (count < RecapRules.PEAK_DAYS) return null
            val limit = ranked[count - 1].score
            val inside = ranked.filterIndexed { i, day -> i < count || day.score == limit }
            // Trop d'égalités : ce ne sont plus les journées les plus marquées.
            if (inside.size > 2 * count) return null
            val dates = inside.map { it.date }.toSet()
            val shares = tagged.map { (tag, on) -> TagShare(tag, on.count { it in dates }, all.count { it.date in on }) }
                .filter { it.days >= RecapRules.PEAK_TAG_DAYS }.sortedByDescending { it.days }.take(RecapRules.PEAK_TAGS)
            return if (shares.isEmpty()) null else TagPeak(limit, dates.sorted(), shares)
        }
    }
}

/** Pour [Chance.probability] : chaque date est-elle le lendemain de celle d'avant ? */
internal fun follows(dates: List<LocalDate>): BooleanArray =
    BooleanArray(dates.size) { it > 0 && dates[it].toEpochDay() - dates[it - 1].toEpochDay() <= 1 }
