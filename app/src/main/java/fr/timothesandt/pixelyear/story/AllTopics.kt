package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.together
import fr.timothesandt.pixelyear.domain.Chance
import fr.timothesandt.pixelyear.domain.Contrast
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.TagInsights
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.longestStreaks
import fr.timothesandt.pixelyear.domain.mean
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** Les sujets de toutes les années ensemble : ce qu'une seule ne peut pas dire. Toutes les dates y portent leur année. */
internal class AllTopics(years: List<YearRecap>) : TopicBuilder(RecapScope.All, years.together() ?: YearRecap(1970, LocalDate.ofEpochDay(0), false, emptyList())) {
    override val mark = "tout"
    override val within = "depuis le début"
    override val ofWhole = "de toutes les années"
    override val first: LocalDate = LocalDate.of(years.minOfOrNull { it.year } ?: 1970, 1, 1)
    private val byYear = scored.groupBy { it.date.year }

    /** Les années qui ont une moyenne. Il en faut deux, sinon tout ceci redirait le récap de l'année. */
    private val counted = byYear.filterValues { it.size >= StoryRules.YEAR_DAYS }
    override val lack: Lack? get() = when (counted.size) {
        0 -> Lack.FEW_DAYS
        1 -> Lack.ONE_YEAR
        else -> null
    }

    override fun day(date: LocalDate) = "${French.day(date)} ${date.year}"

    override fun subjects() {
        pixels()
        years()
        changes()
        tags()
        places(ranked = false)
        streak()
        noted()
        images("photos:tout")
        memorables(balanced = true)
        topics += quotes.map(::words)
    }

    override fun spare(shown: List<Topic>): List<Topic> = shown.filter { it.isOfTag }.drop(2).reversed() + shown.filter { it.id == "photos:tout" }

    /** La plus haute et la plus basse de toutes, puis celles de chaque année tour à tour : les premières années ne prennent pas toute la place. */
    override fun extremes(): List<LocalDate> = super.extremes() +
        byYear.values.mapNotNull { days -> YearStats.of(days)?.takeIf { it.highest.score != it.lowest.score }?.let(::alternate) }.eachInTurn()

    override fun inTurn(marked: List<Citation>): List<Citation> = marked.groupBy { it.from.year }.values.toList().eachInTurn()

    /** Le premier de chaque liste, puis le deuxième de chacune… */
    private fun <T> List<List<T>>.eachInTurn(): List<T> = flatMap { it.withIndex() }.sortedBy { it.index }.map { it.value }

    private fun pixels() {
        val (start, end) = scored.first().date to scored.last().date
        topics += Topic(
            id("pixels"), "${scored.size} jours, année après année",
            Scene.Years(
                average,
                (start.year..end.year).map { year -> Scene.OneYear(year, (1..LocalDate.of(year, 1, 1).lengthOfYear()).map { scores[LocalDate.ofYearDay(year, it)] }) },
            ),
            levels(elapsed = null), scored.map { it.date },
            summary = "toutes les années en pixels, de ${start.year} à ${end.year}, leur moyenne (${Score.format(average)}) et la répartition des notes",
        )
        find(key("moyenne"), "Moyenne depuis ${French.monthOf(YearMonth.from(start))} : ${Score.format(average)}, sur ${days(scored.size)} notés, de ${start.year} à ${end.year}.", scored.map { it.date }, "notés", average, Fact(Score.format(average), "de moyenne depuis le début"))
        findLevels(key("bons"), key("durs"))
    }

    /** Une année en cours n'a pas encore tous ses mois : elle ne se compare pas non plus. */
    private fun isFull(year: Int) = byYear.getValue(year).size >= StoryRules.FULL_YEAR_DAYS && !(recap.ongoing && year == recap.year)

    private fun years() {
        // Une année commencée en octobre n'a que l'automne : seules les années presque entières peuvent être dites au-dessus ou en dessous.
        val (high, low) = apart(counted.filterKeys(::isFull))
        fun about(year: Int) = "${byYear.getValue(year).size} jours notés" + if (recap.ongoing && year == recap.year) ", en cours" else ""
        val partial = byYear.keys.filterNot(::isFull)
        val most = counted.entries.filter { it.value.size == counted.values.maxOf { days -> days.size } }.singleOrNull()
        topics += Topic(
            id("annees"), "${counted.size} années, côte à côte",
            Scene.Bars(counted.map { (year, days) -> mean(days).let { Scene.Bar("$year" + if (isFull(year)) "" else " (incomplète)", Score.format(it), it / 100f, it) } }),
            listOfNotNull(
                high?.let { Fact(Score.format(mean(counted.getValue(it))), "en $it, nettement au-dessus du reste") },
                low?.let { Fact(Score.format(mean(counted.getValue(it))), "en $it, nettement en dessous du reste") },
                most?.let { (year, days) -> Fact("${days.size}", "jours notés en $year, l’année la plus suivie") },
            ),
            scored.map { it.date },
            when (partial.size) {
                0 -> "Aucune année ne se détache nettement des autres.".takeIf { high == null && low == null }
                1 -> "Année incomplète : ${partial.single()} (${about(partial.single())}). Elle ne se compare pas vraiment aux autres."
                else -> "Années incomplètes : ${partial.joinToString { "$it (${about(it)})" }}. Elles ne se comparent pas vraiment aux autres."
            },
            summary = "la moyenne de chaque année : ${counted.entries.joinToString { (year, days) -> "$year ${Score.format(mean(days))}" + if (isFull(year)) "" else " (incomplète)" }}",
        )
        counted.forEach { (year, days) ->
            val place = when (year) {
                high -> ", nettement mieux que le reste"
                low -> ", nettement moins bien que le reste"
                else -> ""
            }
            val average = mean(days)
            find(key("annee.$year"), "$year : ${Score.format(average)} de moyenne sur ${days(days.size)} notés$place" + (if (isFull(year)) "." else ". Année incomplète."), days.map { it.date }, "de $year", average, Fact(Score.format(average), "de moyenne en $year"))
        }
    }

    /**
     * L'année nettement au-dessus du reste et celle nettement en dessous. La seconde se cherche sans la première, comme pour les jours
     * de la semaine : une très bonne année ferait paraître mauvaise une année ordinaire.
     */
    private fun apart(years: Map<Int, List<ScoredDay>>): Pair<Int?, Int?> {
        /** [way] : 0 dans les deux sens, 1 au-dessus, -1 en dessous. */
        fun most(among: Map<Int, List<ScoredDay>>, way: Int = 0): Pair<Int, Contrast>? {
            val all = among.keys.mapNotNull { year -> Contrast.between((among - year).values.flatten(), among.getValue(year))?.let { year to it } }
            val kept = Chance.kept(all.map { it.second.chance })
            return all.filterIndexed { i, (_, it) -> kept[i] && it.isWide && it.gap * way >= 0 }.maxByOrNull { abs(it.second.gap) }
        }
        val first = most(years) ?: return null to null
        // Entre deux années seulement, l'une au-dessus et l'autre en dessous sont le même constat.
        if (years.size == 2) return if (first.second.gap > 0) first.first to (years.keys - first.first).single() else (years.keys - first.first).single() to first.first
        val found = listOfNotNull(first, most(years - first.first, way = if (first.second.gap > 0) -1 else 1))
        return found.find { it.second.gap > 0 }?.first to found.find { it.second.gap < 0 }?.first
    }

    /** La note, puis chaque catégorie, entre la première et la seconde moitié des jours notés. Une seule famille pour `Chance`. */
    private fun changes() {
        // Une catégorie créée l'an dernier ne dit rien de toutes les années.
        val everywhere = recap.material.categories.filterValues { days -> days.groupBy { it.date.year }.let { on -> counted.keys.all { (on[it]?.size ?: 0) >= StoryRules.AVERAGE_DAYS } } }
        fun halves(days: List<ScoredDay>) = days.sortedBy { it.date }.let { sorted -> Contrast.between(sorted.take(sorted.size / 2), sorted.drop(sorted.size / 2)) }
        val whole = halves(scored) ?: return
        val parts = everywhere.mapNotNull { (category, days) -> halves(days)?.let { category to it } }
        val kept = Chance.kept(listOf(whole.chance) + parts.map { it.second.chance })
        fun span(days: List<ScoredDay>) = "du ${day(days.first().date)} au ${day(days.last().date)}"
        val (then, now) = whole.withoutAverage to whole.withAverage
        val isSolid = kept.first() && whole.isWide
        topics += Topic(
            id("evolution"), "D’une moitié à l’autre", Scene.Versus(Scene.Side(then, span(whole.without)), Scene.Side(now, span(whole.with))),
            listOfNotNull(Fact(signed(whole.gap), "entre les deux moitiés de tes jours notés").takeIf { isSolid }, Fact("${whole.without.size} → ${whole.with.size}", "jours notés")),
            scored.map { it.date }, "Aucun écart net entre les deux.".takeIf { !isSolid },
            summary = "la moyenne de la première moitié des jours notés (${Score.format(then)}) et de la seconde (${Score.format(now)})" + if (isSolid) "" else ", sans écart net",
        )
        find(
            key("evolution"), "Première moitié des jours notés, ${span(whole.without)} : ${Score.format(then)} de moyenne ; seconde, ${span(whole.with)} : ${Score.format(now)}. " + if (isSolid) "L’écart est net." else "Sans écart net.",
            scored.map { it.date }, "notés", now, if (isSolid) Fact(signed(whole.gap), "d’une moitié à l’autre") else null,
        )
        val shown = parts.mapIndexed { i, (category, it) ->
            val all = mean(it.with + it.without)
            val moved = kept[i + 1] && it.isWide
            val way = if (!moved) "sans écart net" else "${if (it.gap > 0) "en hausse" else "en baisse"}, de ${Score.format(it.withoutAverage)} à ${Score.format(it.withAverage)}"
            val dates = (it.with + it.without).map { day -> day.date }
            find(key("categorie.${category.id}"), "« ${category.name} » : ${Score.format(all)} de moyenne sur ${days(dates.size)}, $way entre les deux moitiés.", dates, "où « ${category.name} » est notée", all, Fact(Score.format(all), "de moyenne pour « ${category.name} »"))
            Scene.Tile(all, category.name, "${French.sentence(way)} · ${days(dates.size)}") to dates
        }.sortedByDescending { it.first.score }
        if (shown.size < StoryRules.CATEGORIES) return
        topics += Topic(
            id("categories"), "Tes catégories", Scene.Tiles(shown.take(5).map { it.first }), dates = shown.flatMap { it.second }.distinct().sorted(),
            note = "Seulement celles que tu as notées chaque année.", summary = "la moyenne de chaque catégorie sur toutes les années, et son évolution",
        )
    }

    private fun tags() {
        val named = recap.material.tagged.entries.associate { (tag, dates) -> tag.id to (tag to dates) }
        val insights = TagInsights.of(scored, named.mapValues { it.value.second })
        mostTags()
        insights.effects.filter { it.solid }.forEachIndexed { rank, effect ->
            val (tag, dates) = named.getValue(effect.gap.tag)
            versus(tag, dates.filter { it in scores }.sorted(), effect.gap.with, effect.gap.without, effect.gap.others, asTopic = rank < StoryRules.MOST_TAGS)
        }
        // Un changement jugé par `Chance`, ou un tag qui n'a plus servi depuis un an : cela, ce n'est pas un écart, c'est un fait.
        val shifts = insights.shifts.associateBy { it.tag }
        val gone = insights.uses.filter { it.days >= RecapRules.TAG_DAYS && it.dates.last() < last.minusDays(StoryRules.GONE_DAYS) }.map { it.tag }.toSet()
        val moved = (shifts.keys + gone).take(MOST_MOVED)
        if (moved.isEmpty()) return
        fun said(tag: Long): String {
            val dates = named.getValue(tag).second
            return listOfNotNull(
                shifts[tag]?.let { "${days(it.before)} dans la première moitié, puis ${it.after}" } ?: days(dates.size),
                if (tag in gone) "plus rien depuis le ${day(dates.max())}" else null,
            ).joinToString(" ; ")
        }
        topics += Topic(
            id("tags-evolution"), "Ce qui arrive, ce qui s’en va",
            Scene.Tiles(moved.take(4).map { id -> named.getValue(id).let { (tag, dates) -> Scene.Tile(averageOf(dates).takeIf { dates.count(scores::containsKey) >= StoryRules.AVERAGE_DAYS }, tag.quoted, French.sentence(said(id))) } }),
            listOfNotNull(
                shifts.values.count { it.after > it.before }.let { count(it, "tag plus présent qu’avant", "tags plus présents qu’avant") },
                count(gone.size, "tag absent depuis plus d’un an", "tags absents depuis plus d’un an"),
            ),
            moved.take(4).flatMap { named.getValue(it).second }.distinct().sorted(), "La couleur est la moyenne de ses jours.", ReportPart.TAGS,
            summary = "les tags devenus plus ou moins présents : ${moved.take(4).joinToString { "${named.getValue(it).first.quoted} (${said(it)})" }}",
        )
        moved.forEach { id ->
            val (tag, dates) = named.getValue(id)
            val each = dates.groupingBy { it.year }.eachCount()
            find(key("tag.$id.evolution"), "${tag.quoted} : ${French.list(byYear.keys.map { "${days(each[it] ?: 0)} en $it" })}" + (if (id in gone) ", plus rien depuis le ${day(dates.max())}." else "."), dates.toList(), "avec ${tag.quoted}", averageOf(dates), part = ReportPart.TAGS)
        }
    }

    /** La plus longue suite de jours notés, quelles que soient les notes. */
    private fun noted() {
        val run = longestStreaks(scored.map { it.date }, FEWEST_NOTED).firstOrNull() ?: return
        val dates = scored.map { it.date }.filter { it in run.first..run.last }
        topics += Topic(
            id("suivi"), "Sans manquer un jour", Scene.Big("${run.days}", "jours notés\nde suite"),
            listOfNotNull(Fact(Score.format(mean(dates.map { ScoredDay(it, scores.getValue(it)) })), "de moyenne, du ${day(run.first)} au ${day(run.last)}"), Fact("${scored.size}", "jours notés en tout")),
            dates, summary = "la plus longue suite de jours notés : ${days(run.days)}, du ${day(run.first)} au ${day(run.last)}",
        )
        find(key("suivi"), "Plus longue suite de jours notés : ${days(run.days)}, du ${day(run.first)} au ${day(run.last)}.", dates, "notés de suite", averageOf(dates), Fact("${run.days}", "jours notés de suite"))
    }

    private companion object {
        const val MOST_MOVED = 8
        const val FEWEST_NOTED = 7
    }
}
