package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MonthAverage
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.Trend
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PageKind { OVERVIEW, MONTHS, CATEGORIES, TAGS, MEMORABLES }

/**
 * Ce que l'IA du téléphone reçoit d'une page : des phrases déjà justes, dont tout ce qui peut devenir faux (nombres, dates,
 * noms) est entre crochets. Elle doit recopier ces blocs sans y toucher. Les textes de la personne n'y sont jamais.
 *
 * [meaning] : ce que dit chaque bloc, 1 pour haut ou en hausse, -1 pour bas ou en baisse, 0 sinon.
 * [required] : les blocs sans lesquels la page ne dit plus l'essentiel.
 */
data class PageFacts(val kind: PageKind, val sentences: List<String>, val meaning: Map<String, Int>, val required: List<String>)

/** Nul si cette page n'a rien à confier : elle garde alors les phrases de l'app. */
fun RecapPage.facts(recap: YearRecap): PageFacts? = when (this) {
    is RecapPage.Overview -> Facts(PageKind.OVERVIEW).overview(this)
    is RecapPage.Months -> Facts(PageKind.MONTHS).months(this)
    is RecapPage.Categories -> Facts(PageKind.CATEGORIES).categories(this)
    is RecapPage.Tags -> Facts(PageKind.TAGS).tags(this)
    is RecapPage.Memorables -> Facts(PageKind.MEMORABLES).memorables(this, recap)
    is RecapPage.Rhythm, is RecapPage.TagPortraits, is RecapPage.Places, is RecapPage.Photos -> null
}

private class Facts(private val kind: PageKind) {
    private val sentences = mutableListOf<String>()
    private val meaning = linkedMapOf<String, Int>()

    private fun block(text: String, means: Int = 0): String {
        meaning[text] = means
        return "[$text]"
    }
    private fun result(required: List<String> = meaning.keys.toList()) = PageFacts(kind, sentences, meaning, required)

    fun overview(page: RecapPage.Overview): PageFacts {
        val (stats, scores) = page.stats to page.scores
        val average = "${Score.format(stats.average.roundToInt())} sur 10"
        sentences += "Tu as noté ${block("${French.count(page.counted, "journée")} sur ${page.elapsed}")}."
        sentences += "Ta moyenne est de ${block(average)}."
        if (stats.highest.score != stats.lowest.score) {
            extreme(stats.highest, "Ta meilleure journée est", "Tes meilleures journées sont", 1)
            extreme(stats.lowest, "Ta journée la plus dure est", "Tes journées les plus dures sont", -1)
        }
        if (scores.size >= ENOUGH) {
            val before = checkNotNull(DayRules.mean(scores.take(scores.size / 2)))
            val after = checkNotNull(DayRules.mean(scores.drop(scores.size / 2)))
            if (after - before >= RecapRules.GAP) sentences += "La seconde moitié de tes journées est mieux notée que la première ${block("${Score.format(before)} puis ${Score.format(after)}", 1)}."
            if (before - after >= RecapRules.GAP) sentences += "La seconde moitié de tes journées est moins bien notée que la première ${block("${Score.format(before)} puis ${Score.format(after)}", -1)}."
            val mean = scores.average()
            val spread = sqrt(scores.sumOf { (it - mean).pow(2) } / scores.size)
            if (spread >= 20) {
                sentences += "Tes notes ont beaucoup varié."
            } else if (spread <= 12 && scores.max() - scores.min() <= 40) {
                sentences += "Tes notes sont restées proches les unes des autres."
            }
        }
        return result(listOf(average))
    }

    /** Au-delà de trois jours à égalité, aucun n'est la meilleure journée. */
    private fun extreme(extreme: Extreme, one: String, many: String, means: Int) {
        if (extreme.dates.size > 3) return
        val days = French.list(extreme.dates.map { "le ${French.day(it)}" })
        sentences += "${if (extreme.dates.size == 1) one else many} ${block("$days (${Score.format(extreme.score)})", means)}."
    }

    fun months(page: RecapPage.Months): PageFacts {
        fun told(months: List<MonthAverage>, way: String, means: Int) {
            val named = block("${French.list(months.map { French.month(it.month) })} (${Score.format(months.first().average)})", means)
            sentences += if (months.size == 1) "Le mois le $way noté est $named." else "Les mois les $way notés sont $named."
        }
        told(page.recap.best, "mieux", 1)
        told(page.recap.worst, "moins bien", -1)
        val required = meaning.keys.toList()
        val jumps = page.recap.months.zipWithNext().filter { (a, b) -> b.month == a.month + 1 && minOf(a.days, b.days) >= RecapRules.MONTH_DAYS }
        fun jump(pair: Pair<MonthAverage, MonthAverage>?, way: String, means: Int) {
            val (from, to) = pair ?: return
            if ((to.average - from.average) * means < RecapRules.GAP) return
            val between = "${French.of(French.month(from.month))} (${Score.format(from.average)}) à ${French.month(to.month)} (${Score.format(to.average)})"
            sentences += "La plus forte $way d’un mois à l’autre va ${block(between, means)}."
        }
        jump(jumps.maxByOrNull { (a, b) -> b.average - a.average }, "hausse", 1)
        jump(jumps.minByOrNull { (a, b) -> b.average - a.average }, "baisse", -1)
        return result(required)
    }

    fun categories(page: RecapPage.Categories): PageFacts {
        page.evolutions.forEach { (category, it) ->
            val means = when (it.trend) {
                Trend.UP -> 1
                Trend.DOWN -> -1
                Trend.STEADY -> 0
            }
            val way = when (it.trend) {
                Trend.UP -> "en hausse"
                Trend.DOWN -> "en baisse"
                Trend.STEADY -> "stable"
            }
            sentences += "${block("${category.name.safe()} (${Score.format(it.before)} puis ${Score.format(it.after)})", means)} est $way."
        }
        return result()
    }

    fun tags(page: RecapPage.Tags): PageFacts {
        fun told(tags: List<Pair<TagEntity, TagGap>>, way: String, means: Int) = tags.take(3).forEach { (tag, gap) ->
            sentences += "Les journées avec ${block("« ${tag.name.safe()} » (${Score.format(gap.with)} contre ${Score.format(gap.without)})", means)} sont $way notées que les autres."
        }
        told(page.better, "mieux", 1)
        told(page.worse, "moins bien", -1)
        return result()
    }

    fun memorables(page: RecapPage.Memorables, recap: YearRecap): PageFacts {
        val moments = page.items.map { it.memorable }
        val count = French.count(moments.size, "moment")
        sentences += "Tu as gardé ${block(count)} de cette année."
        if (moments.size > 1) {
            // Une période peut déborder sur les années voisines, et avoir commencé avant la première journée de la liste.
            val first = moments.minOf { (it as? MemorablePeriod)?.record?.period?.start ?: it.date }.takeIf { it.year == recap.year }?.monthValue ?: 1
            val last = moments.maxOf { it.date }.takeIf { it.year == recap.year }?.monthValue ?: 12
            if (first != last) {
                val between = "${French.month(first)} à ${French.month(last)}"
                sentences += "Ils vont ${French.of(between).removeSuffix(between)}${block(between)}."
            }
            val (periods, days) = moments.partition { it is MemorablePeriod }
            val good = days.count { (it.score ?: 50) >= GOOD }
            val hard = days.count { (it.score ?: 50) < HARD }
            when {
                good > 0 && hard > 0 -> sentences += "Il y a des journées bien notées et des journées dures."
                good > 0 -> sentences += "Il y a des journées bien notées."
                hard * 2 > moments.size -> sentences += "Ce sont surtout des journées dures."
                hard > 0 -> sentences += "Il y a des journées dures."
            }
            if (periods.size == 1) sentences += "Il y a aussi une période de plusieurs jours."
            if (periods.size > 1) sentences += "Il y a aussi des périodes de plusieurs jours."
        }
        return result(listOf(count))
    }

    /** Un nom choisi par la personne ne peut pas fabriquer un bloc. */
    private fun String.safe() = replace('[', '(').replace(']', ')').split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private companion object {
        const val ENOUGH = 10
        const val GOOD = 65
        const val HARD = 45
    }
}
