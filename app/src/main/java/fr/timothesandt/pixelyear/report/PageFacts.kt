package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.TagGap
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Les seules pages confiées à l'IA. Sur les autres, elle s'est trompée ou n'apportait rien pendant la mesure. */
enum class PageKind { OVERVIEW, TAGS }

/**
 * Ce que l'IA du téléphone reçoit d'une page : des phrases déjà justes, dont tout ce qui peut devenir faux (nombres, dates,
 * noms) est entre crochets. Elle doit recopier ces blocs sans y toucher. Les textes de la personne n'y sont jamais.
 *
 * [meaning] : ce que dit chaque bloc. 1 haut, -1 bas, 2 en hausse, -2 en baisse, 3 et -3 les deux à la fois, 0 stable, nul s'il ne
 * dit ni l'un ni l'autre.
 * [required] : les blocs sans lesquels la page ne dit plus l'essentiel.
 */
data class PageFacts(val kind: PageKind, val sentences: List<String>, val meaning: Map<String, Int?>, val required: List<String>)

/** Nul si cette page garde les phrases de l'app. */
fun RecapPage.facts(): PageFacts? = when (this) {
    is RecapPage.Overview -> Facts(PageKind.OVERVIEW).overview(this)
    is RecapPage.Tags -> Facts(PageKind.TAGS).tags(this)
    is RecapPage.Months, is RecapPage.Categories, is RecapPage.Memorables, is RecapPage.Photos,
    is RecapPage.Rhythm, is RecapPage.TagPortraits, is RecapPage.Places -> null
}

private class Facts(private val kind: PageKind) {
    private val sentences = mutableListOf<String>()
    private val meaning = linkedMapOf<String, Int?>()

    private fun block(text: String, means: Int? = null): String {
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
            if (after - before >= RecapRules.GAP) sentences += "La seconde moitié de tes journées est mieux notée que la première ${block("${Score.format(before)} puis ${Score.format(after)}", 3)}."
            if (before - after >= RecapRules.GAP) sentences += "La seconde moitié de tes journées est moins bien notée que la première ${block("${Score.format(before)} puis ${Score.format(after)}", -3)}."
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

    fun tags(page: RecapPage.Tags): PageFacts {
        fun told(tags: List<Pair<TagEntity, TagGap>>, way: String, means: Int) = tags.take(3).forEach { (tag, gap) ->
            sentences += "Les journées avec ${block("« ${tag.name.safe()} » (${Score.format(gap.with)} contre ${Score.format(gap.without)})", means)} sont $way notées que les autres."
        }
        told(page.better, "mieux", 1)
        told(page.worse, "moins bien", -1)
        return result()
    }

    /** Un nom choisi par la personne ne peut pas fabriquer un bloc. */
    private fun String.safe() = replace('[', '(').replace(']', ')').split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private companion object {
        const val ENOUGH = 10
    }
}
