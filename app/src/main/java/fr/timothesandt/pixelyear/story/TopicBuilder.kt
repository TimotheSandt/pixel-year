package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.Quote
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.Writing
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.dates
import fr.timothesandt.pixelyear.domain.longestStreaks
import fr.timothesandt.pixelyear.domain.mean
import fr.timothesandt.pixelyear.domain.offeredQuotes
import fr.timothesandt.pixelyear.domain.spread
import java.time.LocalDate
import kotlin.math.abs

/**
 * Calcule ce dont une portée peut parler : chacune ([YearTopics], [MonthTopics], [AllTopics]) ne dit que ses sujets, dans
 * [subjects] ; les phrases, les dates, les citations et les textes se font ici, pareils pour toutes. [recap] n'a que les données de
 * la portée : rien d'ici ne peut regarder à côté.
 */
internal abstract class TopicBuilder(protected val scope: RecapScope, protected val recap: YearRecap) {
    protected val scored = recap.days.values.toList().scored().sortedBy { it.date }
    protected val scores = scored.associate { it.date to it.score }
    protected val own = scored.filterNot { it.fromPeriod }
    protected val topics = mutableListOf<Topic>()
    protected val portraits = recap.pageOf<RecapPage.TagPortraits>()?.portraits.orEmpty()
    protected val average = if (scored.isEmpty()) 0 else mean(scored)
    protected val good = scored.filter { it.score >= Streak.GOOD }.map { it.date }
    protected val hard = scored.filter { it.score < StoryRules.LOW }.map { it.date }
    protected lateinit var quotes: List<Citation>
    private val findings = mutableListOf<Finding>()

    /** Ce qui distingue les noms d'une portée de ceux d'une autre. Vide pour l'année, dont d'anciens récaps citent les noms. */
    protected abstract val mark: String

    /** « dans l’année », « de l’année ». */
    protected abstract val within: String
    protected abstract val ofWhole: String
    protected abstract val first: LocalDate
    protected val last: LocalDate get() = recap.lastDay
    protected open val lack: Lack? get() = Lack.FEW_DAYS.takeIf { scored.size < StoryRules.YEAR_DAYS }

    protected abstract fun subjects()

    /** S'il y a plus de sujets que de places : ce qu'on retire, à commencer par le premier. */
    protected abstract fun spare(shown: List<Topic>): List<Topic>

    protected fun id(name: String) = if (mark.isEmpty()) "graphique:$name" else "graphique:$mark:$name"
    protected fun key(name: String) = if (mark.isEmpty()) name else "$mark.$name"

    protected fun find(
        key: String, text: String, dates: List<LocalDate>, about: String? = null, mood: Int? = null, fact: Fact? = null, part: ReportPart = ReportPart.FIGURES,
    ) {
        findings += Finding(findings.size + 1, key, text, dates.sorted(), about, mood, fact, part)
    }

    fun build(): StoryTopics {
        val all = citations()
        quotes = all.filter { it.id in offeredIds }.distinctBy { it.quote.text }.take(scope.offeredQuotes).mapIndexed { i, it -> it.copy(number = i + 1) }
        val missing = lack
        if (missing == null) {
            subjects()
            recap.writings.forEach(::written)
        }
        return StoryTopics(
            scope, recap, topics, findings, quotes, all.filter { one -> quotes.none { it.id == one.id } }.map { words(it).copy(quote = null) },
            missing, if (missing == null) average else MIDDLE, recap.writings.map { it.id }.filter { it in essential }.toSet(), ::spare,
        )
    }

    protected fun averageOf(dates: Collection<LocalDate>): Int? = dates.mapNotNull { date -> scores[date]?.let { ScoredDay(date, it) } }.takeIf { it.isNotEmpty() }?.let(::mean)

    /** Combien de bonnes journées, de moyennes et de dures. [elapsed] : jours passés, pour dire s'il en manque ; nul si cela n'aide pas. */
    protected fun levels(elapsed: Int?): List<Fact> = listOfNotNull(
        count(good.size, "journée à 7 ou plus", "journées à 7 ou plus"),
        count(scored.size - good.size - hard.size, "journée entre 3,5 et 6,9", "journées entre 3,5 et 6,9"),
        count(hard.size, "journée sous 3,5", "journées sous 3,5"),
        if (elapsed != null && scored.size < elapsed) Fact("${scored.size}", "jours notés sur $elapsed") else null,
    ).take(3)

    protected fun findLevels(good: String, hard: String) {
        if (this.good.isNotEmpty()) find(good, "${French.count(this.good.size, "journée")} à 7 ou plus.", this.good, "à 7 ou plus", mood = averageOf(this.good), fact = count(this.good.size, "journée à 7 ou plus", "journées à 7 ou plus"))
        if (this.hard.isNotEmpty()) find(hard, "${French.count(this.hard.size, "journée")} sous 3,5.", this.hard, "sous 3,5", mood = averageOf(this.hard), fact = count(this.hard.size, "journée sous 3,5", "journées sous 3,5"))
    }

    protected fun streak() {
        val all = longestStreaks(scored.filter { it.score >= Streak.GOOD }.map { it.date })
        val shown = all.firstOrNull() ?: return
        val days = shown.dates().map { ScoredDay(it, scores.getValue(it)) }
        val high = days.maxOf { it.score }
        val highest = days.filter { it.score == high }
        val text = "${days(shown.days)}, du ${day(shown.first)} au ${day(shown.last)}"
        topics += Topic(
            id("serie"), if (all.size == 1) "Ta plus belle série" else "Tes plus belles séries", Scene.Run(days.take(RUN), (days.size - RUN).coerceAtLeast(0)),
            listOfNotNull(
                Fact(Score.format(mean(days)), "de moyenne sur ces jours-là"),
                Fact(Score.format(high), if (highest.size == 1) "le ${day(highest.single().date)}, le sommet" else "au plus haut, ${highest.size} fois"),
                if (all.size > 1) Fact("${all.size}", "séries aussi longues $within, voici la première") else null,
            ),
            shown.dates(),
            summary = "la plus longue suite de journées à 7 ou plus : $text" + if (all.size > 1) ", une des ${all.size} à égalité" else "",
        )
        find(key("serie"), "Plus longue suite de journées à 7 ou plus : $text." + if (all.size > 1) " ${all.size} suites sont aussi longues." else "", shown.dates(), "de suite à 7 ou plus", mean(days), Fact("${shown.days}", "jours de suite à 7 ou plus"))
    }

    /** [ranked] : nommer la ville la mieux notée, comme le récap d'année. Ailleurs, rien ne dit que cet écart n'est pas un hasard. */
    protected fun places(ranked: Boolean = true) {
        val cities = recap.pageOf<RecapPage.Places>()?.cities ?: return
        cities.take(8).forEach { find(key("ville.${it.key.replace(Regex("[^\\p{L}\\d]"), "_")}"), "Près ${PlaceRules.of(it.key)} : ${Score.format(it.average)} de moyenne sur ${days(it.days)}.", it.dates, "près ${PlaceRules.of(it.key)}", it.average, Fact(Score.format(it.average), "de moyenne près ${PlaceRules.of(it.key)}", ReportPart.CITIES), ReportPart.CITIES) }
        val best = cities.filter { it.average == cities.maxOf { city -> city.average } }
        // Un jour passé dans deux villes n'est pas « loin » de la première.
        val elsewhere = cities.drop(1).flatMap { it.dates }.distinct() - cities.first().dates.toSet()
        topics += Topic(
            id("endroits"), "Là où tu étais", Scene.Tiles(cities.take(4).map { Scene.Tile(it.average, it.key, "${days(it.days)} notés") }),
            listOfNotNull(
                Fact(Score.format(best.first().average), "près ${French.list(best.map { PlaceRules.of(it.key) })}, ta meilleure moyenne", ReportPart.CITIES).takeIf { ranked },
                averageOf(elsewhere)?.takeIf { elsewhere.size >= StoryRules.AVERAGE_DAYS }?.let { Fact(Score.format(it), "loin ${PlaceRules.of(cities.first().key)}, sur ${days(elsewhere.size)}", ReportPart.CITIES) },
            ),
            cities.flatMap { it.dates }.distinct().sorted(), "À partir de ${RecapRules.SLICE_DAYS} jours notés au même endroit.", ReportPart.CITIES,
            summary = "la moyenne près de chaque ville : ${cities.take(4).joinToString { "${it.key} ${Score.format(it.average)}" }}",
        )
    }

    /** [fewest] : combien il en faut. [chosen] : seulement ceux que la personne a marqués, quand les extrêmes ont déjà leur story. */
    /** [balanced] : autant de bons que de durs, s'il y en a. Sur plusieurs années, les plus extrêmes seraient souvent tous du même côté. */
    protected fun memorables(fewest: Int = StoryRules.MEMORABLES, chosen: Boolean = false, balanced: Boolean = false) {
        fun List<Memorable>.balanced() = partition { (it.score ?: 50) >= 50 }.let { (good, hard) -> (good.take(2) + hard.take(2)).let { two -> two + (this - two.toSet()).take(4 - two.size) } }
        val page = recap.pageOf<RecapPage.Memorables>() ?: return
        val items = page.items.filter { !chosen || MemorableReason.MANUAL in it.memorable.reasons }
        if (items.size < fewest) return
        // Ceux qui ont un texte d'abord : une note seule ne rappelle rien.
        val shown = items.map { it.memorable }.sortedWith(compareBy({ textOf(it).isNullOrBlank() }, { -abs((it.score ?: 50) - 50) })).let { if (balanced) it.balanced() else it.take(4) }.sortedByDescending { it.score ?: -1 }
        val dates = items.flatMap { (memorable) ->
            if (memorable is MemorablePeriod) scored.map { it.date }.filter { it in memorable.record } else listOf(memorable.date)
        }.distinct().sorted()
        val high = items.count { (it.memorable.score ?: 0) >= Streak.GOOD }
        topics += Topic(
            // Une note très haute ou très basse suffit à en faire un jour mémorable : personne ne l'a choisi.
            id("memorables"), if (items.all { MemorableReason.MANUAL in it.memorable.reasons }) "Ce que tu as voulu garder" else "Ce qui sort du lot",
            Scene.Tiles(shown.map { Scene.Tile(it.score, textOf(it)?.trim()?.takeIf { text -> text.isNotEmpty() }?.let { text -> "« $text »" } ?: dateOf(it), if (textOf(it).isNullOrBlank()) "Sans texte" else dateOf(it)) }),
            listOfNotNull(count(items.size, "souvenir à part", "souvenirs à part"), count(high, "d’entre eux noté 7 ou plus", "d’entre eux notés 7 ou plus")),
            // Le détail ne peut rien ouvrir d'un jour jamais noté ni écrit.
            dates, summary = "quatre jours ou moments mémorables au plus, avec ce qui en a été écrit",
        )
        find(key("memorables"), "${French.count(items.size, "jour, moment ou période mémorable", "jours, moments ou périodes mémorables")}, dont $high à 7 ou plus.", dates, if (dates.size == 1) "mémorable" else "mémorables", averageOf(dates), count(items.size, "souvenir à part", "souvenirs à part"))
    }

    private fun textOf(memorable: Memorable): String? = when (memorable) {
        is MemorableDay -> memorable.day.reason
        is MemorableMoment -> memorable.record.moment.reason
        is MemorablePeriod -> memorable.record.period.text
    }

    private fun dateOf(memorable: Memorable): String = when (memorable) {
        is MemorableDay -> full(memorable.date)
        is MemorableMoment -> "Moment du ${day(memorable.date)}"
        is MemorablePeriod -> range(memorable.record.period.start, memorable.record.period.end)
    }

    /** Les extrêmes d'abord, puis les mémorables, puis les autres journées qui ont un texte : elles ne sont que retrouvées. */
    private fun citations(): List<Citation> {
        val extremes = extremes()
        fun ofDay(date: LocalDate) = recap.days[date]?.let { citation("jour-$date", full(date), it.reason, date, date, it.score) }
        val marked = recap.pageOf<RecapPage.Memorables>()?.items.orEmpty().map { (memorable) ->
            when (memorable) {
                is MemorableDay -> ofDay(memorable.date)
                is MemorableMoment -> citation("moment-${memorable.record.moment.id}", dateOf(memorable), textOf(memorable), memorable.date, memorable.date, memorable.score)
                is MemorablePeriod -> memorable.record.period.let { citation("periode-${it.id}", dateOf(memorable), it.text, it.start, it.end, memorable.score) }
            }
        }
        // Toutes les notes égales : aucune n'est extrême.
        val marking = extremes.takeIf { _ -> recap.pageOf<RecapPage.Overview>()?.stats?.let { it.highest.score != it.lowest.score } == true }.orEmpty()
        essential = marking.map { "jour-$it" }.toSet() + recap.pageOf<RecapPage.Memorables>()?.items.orEmpty().map { refOf(it.memorable) }
        val offered = (extremes.map(::ofDay) + inTurn(marked.filterNotNull())).filterNotNull().distinctBy { it.id }
        offeredIds = offered.map { it.id }.toSet()
        return offered + recap.days.keys.sorted().mapNotNull(::ofDay).filter { it.id !in offeredIds }
    }

    private var offeredIds: Set<String> = emptySet()
    private var essential: Set<String> = emptySet()

    /** Les journées aux notes les plus marquées : la plus haute, la plus basse, puis les autres à égalité. */
    protected open fun extremes(): List<LocalDate> = alternate(recap.pageOf<RecapPage.Overview>()?.stats)

    /** Pas deux bonnes journées avant une dure. */
    protected fun alternate(stats: YearStats?): List<LocalDate> {
        val (high, low) = stats?.highest?.dates.orEmpty() to stats?.lowest?.dates.orEmpty()
        return (0 until maxOf(high.size, low.size)).flatMap { listOfNotNull(high.getOrNull(it), low.getOrNull(it)) }
    }

    /** L'ordre où les textes marquants sont proposés. */
    protected open fun inTurn(marked: List<Citation>): List<Citation> = marked

    /** Trois photos, et combien en tout. [id] commence par `photos:`, sinon aucune IA ne pourrait la choisir. */
    protected fun images(id: String) {
        val page = recap.pageOf<RecapPage.Photos>() ?: return
        val dates = recap.material.photos.map { it.date }.distinct().sorted()
        topics += Topic(
            id, "En images", Scene.Photos(page.photos.filter { it.photo.duration == null }.ifEmpty { page.photos }.spread(3)),
            listOfNotNull(Fact("${page.total}", "photos et vidéos gardées"), averageOf(dates)?.let { Fact(Score.format(it), "de moyenne ces jours-là, sur ${days(dates.count { date -> date in scores })}") }),
            dates, summary = "trois photos prises $within, que tu ne vois pas (${page.total} en tout)",
        )
    }

    /** Les tags les plus présents, sans rien en conclure. */
    protected fun mostTags() {
        val most = portraits.take(5)
        if (most.isEmpty()) return
        topics += Topic(
            id("tags"), "Ce qui est revenu le plus", Scene.Bars(most.map { Scene.Bar(it.tag.name, "${it.days}", it.days / most.first().days.toFloat(), null) }),
            listOf(Fact("${portraits.size}", if (portraits.size == 1) "tag sur au moins ${RecapRules.TAG_USE_DAYS} jours" else "tags sur au moins ${RecapRules.TAG_USE_DAYS} jours")),
            most.flatMap { it.dates }.distinct().sorted(), "En nombre de jours.", ReportPart.TAGS,
            summary = "les tags les plus présents, en nombre de jours : ${most.joinToString { "${it.tag.quoted} ${it.days}" }}",
        )
    }

    /** La moyenne avec un tag et sans lui. Seulement si `Chance` a écarté le hasard. */
    protected fun versus(tag: TagEntity, dates: List<LocalDate>, with: Int, without: Int, others: Int, asTopic: Boolean) {
        find(key("tag.${tag.id}"), "Avec ${tag.quoted} : ${Score.format(with)} de moyenne sur ${days(dates.size)} ; sans : ${Score.format(without)} sur ${days(others)}.", dates, "avec ${tag.quoted}", with, Fact(Score.format(with), "de moyenne avec ${tag.quoted}", ReportPart.TAGS), ReportPart.TAGS)
        if (!asTopic) return
        val best = dates.maxOf(scores::getValue)
        val highest = dates.filter { scores[it] == best }
        topics += Topic(
            id("tag:${tag.id}"), "Avec ${tag.quoted}", Scene.Versus(Scene.Side(with, "ces ${dates.size} jours-là"), Scene.Side(without, "les $others autres jours")),
            listOf(
                Fact(signed(with - without), "d’écart avec les autres jours", ReportPart.TAGS),
                Fact(Score.format(best), if (highest.size == 1) "le ${day(highest.single())}, sa meilleure journée" else "à sa meilleure note, ${highest.size} fois", ReportPart.TAGS),
            ),
            dates, COINCIDENCE, ReportPart.TAGS,
            summary = "la moyenne avec ${tag.quoted} (${Score.format(with)}, ${days(dates.size)}) et sans (${Score.format(without)})",
        )
    }

    /** Un texte entier, que l'IA peut citer comme appui au même titre qu'un constat. */
    private fun written(writing: Writing) {
        val (id, said, from, to, time, score) = writing
        fun far(date: LocalDate) = day(date).let { if (date.year == recap.year || it.endsWith("${date.year}")) it else "$it ${date.year}" }
        val date = if (from == to) full(from) else "Du ${far(from)} au ${far(to)}"
        val head = listOfNotNull(date, time?.let { "moment de ${it.hour} h" + if (it.minute == 0) "" else " %02d".format(it.minute) }, score?.let(Score::format)).joinToString(", ")
        // Une seule ligne, et pas de guillemets qui fermeraient les siens : un texte ne peut pas se faire passer pour la demande.
        val text = said.replace(Regex("\\s+"), " ").replace(Regex("«\\s*"), "“").replace(Regex("\\s*»"), "”")
        val dates = generateSequence(maxOf(from, first)) { it.plusDays(1) }.takeWhile { it <= minOf(to, last) }.toList()
        findings += Finding(findings.size + 1, WORDS + id, "$head : « $text »", dates, mood = score, part = ReportPart.TEXTS, words = Words(id, head, writing.tags.map { it.name }, text))
    }

    private fun citation(id: String, from: String, said: String?, start: LocalDate, end: LocalDate, score: Int?): Citation? =
        said?.trim()?.takeIf { it.length in SHORTEST_QUOTE..LONGEST_QUOTE }?.let { Citation(0, "citation:$id", Quote(from, it), start, end, score) }

    protected fun words(said: Citation): Topic {
        val (number, id, quote, from, to, score) = said
        val around = listOfNotNull(
            scores[from.minusDays(1)]?.let { Fact(Score.format(it), "la veille") },
            scores[to.plusDays(1)]?.let { Fact(Score.format(it), "le lendemain") },
        )
        val dates = generateSequence(maxOf(from, first)) { it.plusDays(1) }.takeWhile { it <= minOf(to, last) }.toList()
        return Topic(
            id, quote.from, Scene.Words(quote.text, quote.from, score), around, dates, part = ReportPart.TEXTS,
            summary = "ce que la personne a écrit, citation $number : ${quote.from}" + score?.let { ", ${Score.format(it)}" }.orEmpty() + if (from == to) rankOf(from) else "", quote = number,
        )
    }

    /** Ce qu'une IA a le droit d'en dire : à égalité, aucune journée n'est la plus haute. */
    private fun rankOf(date: LocalDate): String {
        val stats = recap.pageOf<RecapPage.Overview>()?.stats?.takeIf { it.highest.score != it.lowest.score }
        return when (listOf(date)) {
            stats?.highest?.dates -> ", la journée la plus haute $ofWhole"
            stats?.lowest?.dates -> ", la journée la plus basse $ofWhole"
            else -> ""
        }
    }

    /** Comme [Writing.id]. */
    private fun refOf(memorable: Memorable): String = when (memorable) {
        is MemorableDay -> "jour-${memorable.date}"
        is MemorableMoment -> "moment-${memorable.record.moment.id}"
        is MemorablePeriod -> "periode-${memorable.record.period.id}"
    }

    /** « 1er mai », avec son année quand la portée en a plusieurs. */
    protected open fun day(date: LocalDate): String = French.day(date)
    protected fun range(start: LocalDate, end: LocalDate) = "Du ${day(start)} au ${day(end)}"
    protected fun full(date: LocalDate) = "${French.sentence(French.weekday(date.dayOfWeek))} ${day(date)}"
    protected fun days(count: Int) = French.count(count, "jour")
    protected fun count(number: Int, one: String, many: String): Fact? = if (number == 0) null else Fact("$number", if (number == 1) one else many)
    protected fun signed(gap: Int) = (if (gap < 0) "−" else "+") + Score.format(abs(gap))
    protected val TagEntity.quoted get() = "« $name »"
}

internal const val COINCIDENCE = "Une coïncidence, pas forcément une cause."
private const val RUN = 12
private const val MIDDLE = 50

/** Ce qui commence la clé d'un texte de la personne : la même dans toutes les portées. */
private const val WORDS = "mots."

/** Un mot seul ne fait pas une story, et un très long texte n'y tient pas : il reste dans sa journée. */
private const val SHORTEST_QUOTE = 12
private const val LONGEST_QUOTE = 280
