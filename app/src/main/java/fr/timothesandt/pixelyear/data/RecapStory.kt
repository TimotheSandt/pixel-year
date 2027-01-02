package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MonthAverage
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.Slice
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.Trend
import fr.timothesandt.pixelyear.domain.biggestChange
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ce que la personne a écrit, mot pour mot. Jamais résumé, ni corrigé, ni mêlé à une phrase de l'app. */
data class Quote(val from: String, val text: String)

/** Une page racontée : des phrases écrites par l'app, toutes vérifiables, puis des textes cités. */
data class Story(val sentences: List<String>, val quotes: List<Quote> = emptyList())

/**
 * Les phrases d'une page du récap. Elles ne disent que ce que les chiffres de la page disent déjà : pas de cause, pas de
 * conseil, pas de jugement. Écrites ici et non dans `strings.xml`, parce qu'elles s'accordent et changent de forme.
 */
fun RecapPage.story(): Story = when (this) {
    is RecapPage.Overview -> overview(this)
    is RecapPage.Months -> Story(months(this))
    is RecapPage.Categories -> Story(categories(this))
    is RecapPage.Rhythm -> Story(rhythm(this))
    is RecapPage.Tags -> Story(tags(this))
    is RecapPage.TagPortraits -> Story(portraits(this))
    is RecapPage.Places -> Story(places(this))
    is RecapPage.Memorables -> Story(memorables(this))
    is RecapPage.Photos -> Story(listOf("Tu as gardé ${French.count(total, "photo ou vidéo", "photos et vidéos")} de cette année."))
}

/** Ce que la personne a écrit de ses moments marquants, dans l'ordre de l'année. */
fun RecapPage.Memorables.quotes(): List<Quote> = items.mapNotNull { (memorable) ->
    val (on, text) = when (memorable) {
        is MemorableDay -> "Le ${French.day(memorable.date)}" to memorable.day.reason
        is MemorableMoment -> memorable.record.moment.let { "Moment de ${it.time.hourAndMinute()}, le ${French.day(it.date)}" to it.reason }
        is MemorablePeriod -> memorable.record.period.let { "Du ${French.day(it.start)} au ${French.day(it.end)}" to it.text }
    }
    text?.takeIf { it.isNotBlank() }?.let { Quote(on + memorable.score?.let { score -> ", ${Score.format(score)}" }.orEmpty(), it) }
}

private fun overview(page: RecapPage.Overview): Story {
    val (stats, counted) = page.stats to page.counted
    if (counted == 1) return Story(listOf("Une seule journée compte pour l’instant : ${Score.format(stats.average.roundToInt())}."), page.quotes)
    val good = page.scores.count { it >= GOOD }
    val hard = page.scores.count { it < HARD }
    val sentences = mutableListOf("${French.count(counted, "journée")} comptent, avec ${Score.format(stats.average.roundToInt())} de moyenne.")
    sentences += when {
        good > 0 && hard > 0 -> "${French.count(good, "journée a", "journées ont")} eu 7 ou plus, et $hard moins de 3,5."
        good > 0 -> "${French.count(good, "journée a", "journées ont")} eu 7 ou plus, et aucune moins de 3,5."
        hard > 0 -> "${French.count(hard, "journée a", "journées ont")} eu moins de 3,5."
        else -> "Toutes sont entre 3,5 et 7."
    }
    page.streak?.let {
        sentences += "Ta plus longue suite de journées à 7 ou plus a duré ${it.days} jours, du ${French.day(it.first)} au ${French.day(it.last)}."
    }
    return Story(sentences, page.quotes)
}

private fun months(page: RecapPage.Months): List<String> {
    val (best, worst) = page.recap.best to page.recap.worst
    fun names(months: List<MonthAverage>) = French.list(months.map { French.month(it.month) })
    val sentences = mutableListOf(
        French.sentence(names(best)) + (if (best.size == 1) " a été ton meilleur mois" else " ont été tes meilleurs mois") +
            ", avec ${Score.format(best.first().average)} de moyenne. " +
            (if (worst.size == 1) "Le plus dur a été " else "Les plus durs ont été ") + names(worst) + ", avec ${Score.format(worst.first().average)}.",
    )
    page.recap.biggestChange()?.let { (before, after) ->
        val way = if (after.average > before.average) "plus" else "moins"
        sentences += "Le plus grand changement d’un mois au suivant est entre ${French.month(before.month)} et ${French.month(after.month)} : " +
            "${French.points(abs(after.average - before.average))} de $way."
    }
    return sentences
}

private fun categories(page: RecapPage.Categories): List<String> = buildList {
    val sorted = page.evolutions.sortedByDescending { it.second.average }
    val (high, low) = sorted.first() to sorted.last()
    if (high.second.average > low.second.average) {
        add("« ${high.first.name} » est ta catégorie la mieux notée, avec ${Score.format(high.second.average)}. « ${low.first.name} » est la moins bien notée, avec ${Score.format(low.second.average)}.")
    }
    val moved = page.evolutions.filter { it.second.trend != Trend.STEADY }.maxByOrNull { abs(it.second.after - it.second.before) }
    if (moved != null) {
        val (category, evolution) = moved
        add("Celle qui a le plus changé est « ${category.name} » : ${Score.format(evolution.before)}, puis ${Score.format(evolution.after)}.")
    } else {
        add(if (page.evolutions.size == 1) "« ${high.first.name} » a presque le même niveau dans les deux moitiés de ses jours notés." else "Aucune n’a beaucoup changé entre les deux moitiés de ses jours notés.")
    }
}

private fun tags(page: RecapPage.Tags): List<String> = buildList {
    fun told(pair: Pair<TagEntity, TagGap>, way: String) =
        "Les journées avec « ${pair.first.name} » ont en moyenne ${French.points(abs(pair.second.gap))} de $way que les autres."
    page.better.firstOrNull()?.let { add(told(it, "plus")) }
    page.worse.firstOrNull()?.let { add(told(it, "moins")) }
}

private fun portraits(page: RecapPage.TagPortraits): List<String> = buildList {
    val most = page.portraits.filter { it.days == page.portraits.first().days }
    add(
        when (most.size) {
            1 -> "Ton tag le plus présent est « ${most.single().tag.name} », avec ${most.single().days} jours."
            in 2..3 -> "Tes tags les plus présents sont ${French.list(most.map { "« ${it.tag.name} »" })}, avec ${most.first().days} jours chacun."
            else -> "${most.size} tags sont aussi présents les uns que les autres, avec ${most.first().days} jours chacun."
        },
    )
    page.portraits.mapNotNull { portrait -> portrait.shift?.let { portrait to it } }.maxByOrNull { (_, it) -> abs(it.after - it.before) }?.let { (portrait, _) ->
        add("« ${portrait.tag.name} » est celui qui a le plus changé : ${portrait.shiftText()}.")
    }
}

/** Nul si ce tag est resté à peu près aussi fréquent. */
fun TagPortrait.shiftText(): String? = shift?.let {
    "${French.count(it.before, "jour")} dans la première moitié de tes journées notées, puis ${it.after} dans la seconde"
}

private fun rhythm(page: RecapPage.Rhythm): List<String> = buildList {
    page.weekdays?.let { week ->
        val high = week.high?.let { "le ${French.weekday(it.key)}" to it }
        val low = week.low?.let { "le ${French.weekday(it.key)}" to it }
        add(standOut(high, low) ?: "Aucun jour de la semaine ne se détache nettement des autres.")
    }
    page.parts?.let { day ->
        standOut(day.high?.let { French.part(it.key) to it }, day.low?.let { French.part(it.key) to it })?.let { add("Pour tes moments : " + it.replaceFirstChar(Char::lowercase)) }
    }
}

private fun standOut(high: Pair<String, Slice<*>>?, low: Pair<String, Slice<*>>?): String? = when {
    high != null && low != null -> "${French.sentence(high.first)} est nettement mieux noté que le reste (${Score.format(high.second.average)}), et ${low.first} nettement moins bien (${Score.format(low.second.average)})."
    high != null -> "${French.sentence(high.first)} est nettement mieux noté que le reste, avec ${Score.format(high.second.average)}."
    low != null -> "${French.sentence(low.first)} est nettement moins bien noté que le reste, avec ${Score.format(low.second.average)}."
    else -> null
}

private fun places(page: RecapPage.Places): List<String> {
    val (most, next) = page.cities
    val more = page.cities.size - 2
    val tail = if (more > 0) " ${French.count(more, "autre ville revient", "autres villes reviennent")} sur au moins ${RecapRules.SLICE_DAYS} jours." else ""
    return listOf("Tes journées notées se sont surtout passées près ${PlaceRules.of(most.key)} (${most.days} jours), puis près ${PlaceRules.of(next.key)} (${next.days}).$tail")
}

private fun memorables(page: RecapPage.Memorables): List<String> {
    val periods = page.items.count { it.memorable is MemorablePeriod }
    val moments = page.items.count { it.memorable is MemorableMoment }
    val days = page.items.size - periods - moments
    val parts = listOfNotNull(
        if (days > 0) French.count(days, "journée") else null,
        if (moments > 0) French.count(moments, "moment") else null,
        if (periods > 0) French.count(periods, "période") else null,
    )
    return listOf("${French.sentence(French.list(parts))} ${if (page.items.size == 1) "sort" else "sortent"} du lot, dans l’ordre de l’année.")
}

private const val GOOD = Streak.GOOD
private const val HARD = 35

/** « 06:50 ». */
private fun LocalTime.hourAndMinute(): String = format(DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH))
