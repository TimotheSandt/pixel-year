package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.Quote
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.TagPortrait
import fr.timothesandt.pixelyear.data.Writing
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.domain.Chance
import fr.timothesandt.pixelyear.domain.Contrast
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MonthAverage
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Recoveries
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Season
import fr.timothesandt.pixelyear.domain.Slice
import fr.timothesandt.pixelyear.domain.SlicesRecap
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.Together
import fr.timothesandt.pixelyear.domain.Trend
import fr.timothesandt.pixelyear.domain.TwoYears
import fr.timothesandt.pixelyear.domain.biggestChange
import fr.timothesandt.pixelyear.domain.categoriesTogether
import fr.timothesandt.pixelyear.domain.dates
import fr.timothesandt.pixelyear.domain.isWeekend
import fr.timothesandt.pixelyear.domain.longestStreaks
import fr.timothesandt.pixelyear.domain.mean
import fr.timothesandt.pixelyear.domain.seasons
import fr.timothesandt.pixelyear.domain.spread
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Des mots de la personne qu'une story peut citer. [number] : son rang dans la demande. [id] : sa journée, son moment ou sa
 * période, qui ne change pas quand une autre prend son rang. [from] et [to] : ses jours.
 */
data class Citation(val number: Int, val id: String, val quote: Quote, val from: LocalDate, val to: LocalDate, val score: Int?)

/**
 * Tout ce dont une année peut parler : [topics], les stories que l'app sait montrer, et [findings], les constats qu'une IA peut
 * interpréter. Les phrases sont écrites ici, comme celles du récap, parce qu'elles s'accordent.
 */
class StoryTopics private constructor(
    val recap: YearRecap,
    val topics: List<Topic>,
    val findings: List<Finding>,
    val quotes: List<Citation>,
    /** Les citations qui ne sont plus proposées : un récap gardé peut encore les montrer. */
    private val others: List<Topic>,
) {
    val year: Int get() = recap.year

    /** Assez de jours pour jouer cette année en stories. */
    val isEnough: Boolean get() = topics.isNotEmpty()

    /** Par son identifiant, ou son rang pour une citation ([StoryRequest.keys] dit mieux laquelle c'était). */
    fun topic(id: String): Topic? = (topics + others).find { it.id.equals(id, ignoreCase = true) } ?: if (StoryRequest.isRank(id)) topics.find { it.quote == id.substringAfter(':').toIntOrNull() } else null

    /** Par son numéro dans la demande, ou par sa clé dans un récap enregistré. */
    fun finding(reference: String): Finding? = findings.find { it.key == reference } ?: reference.toIntOrNull()?.let { number -> findings.find { it.number == number } }

    companion object {
        /**
         * [sleepCategory] : la catégorie qui reçoit la note de la nuit, si la personne en a choisi une. [before] : les journées
         * notées de l'année d'avant.
         */
        fun of(recap: YearRecap, sleepCategory: Long? = null, before: List<ScoredDay> = emptyList()): StoryTopics =
            Builder(recap, sleepCategory, before).build()

        private fun make(recap: YearRecap, topics: List<Topic>, findings: List<Finding>, quotes: List<Citation>, others: List<Topic>) = StoryTopics(recap, topics, findings, quotes, others)
    }

    private class Builder(private val recap: YearRecap, private val sleepCategory: Long?, private val before: List<ScoredDay>) {
        private val scored = recap.days.values.toList().scored().sortedBy { it.date }
        private val scores = scored.associate { it.date to it.score }
        private val own = scored.filterNot { it.fromPeriod }
        private val topics = mutableListOf<Topic>()
        private val findings = mutableListOf<Finding>()
        private val portraits = recap.pageOf<RecapPage.TagPortraits>()?.portraits.orEmpty()
        private val solid = recap.pageOf<RecapPage.Tags>()?.let { it.better + it.worse }.orEmpty().sortedByDescending { it.second.size }
        private val average = if (scored.isEmpty()) 0 else mean(scored)
        private lateinit var quotes: List<Citation>

        private fun find(
            key: String, text: String, dates: List<LocalDate>, about: String? = null, mood: Int? = null, fact: Fact? = null, part: ReportPart = ReportPart.FIGURES,
        ) {
            findings += Finding(findings.size + 1, key, text, dates.sorted(), about, mood, fact, part)
        }

        fun build(): StoryTopics {
            val all = citations()
            quotes = all.filter { it.id in offeredIds }.distinctBy { it.quote.text }.take(StoryRules.MOST_QUOTES).mapIndexed { i, it -> it.copy(number = i + 1) }
            if (scored.size >= StoryRules.YEAR_DAYS) {
                year()
                months()
                bestMonth()
                streak()
                tags()
                pairs()
                week()
                parts()
                places()
                photos()
                comparisons()
                categories()
                periods()
                recoveries()
                memorables()
                topics += quotes.map(::words)
                yearBefore()
                recap.writings.forEach(::written)
            }
            return make(recap, topics, findings, quotes, all.filter { one -> quotes.none { it.id == one.id } }.map { words(it).copy(quote = null) })
        }

        private fun averageOf(dates: Collection<LocalDate>): Int? = dates.mapNotNull { date -> scores[date]?.let { ScoredDay(date, it) } }.takeIf { it.isNotEmpty() }?.let(::mean)

        private fun year() {
            val good = scored.filter { it.score >= Streak.GOOD }.map { it.date }
            val hard = scored.filter { it.score < StoryRules.LOW }.map { it.date }
            val elapsed = ChronoUnit.DAYS.between(LocalDate.of(recap.year, 1, 1), recap.lastDay).toInt() + 1
            val middle = scored.size - good.size - hard.size
            val facts = listOfNotNull(
                count(good.size, "journée à 7 ou plus", "journées à 7 ou plus"),
                count(middle, "journée entre 3,5 et 6,9", "journées entre 3,5 et 6,9"),
                count(hard.size, "journée sous 3,5", "journées sous 3,5"),
                if (scored.size < elapsed) Fact("${scored.size}", "jours notés sur $elapsed") else null,
            ).take(3)
            topics += Topic(
                "graphique:annee", "${scored.size} jours, un par un", Scene.Pixels(average), facts, scored.map { it.date },
                "Peu de jours pour l’instant : ces chiffres peuvent vite changer.".takeIf { scored.size < StoryRules.FEW_DAYS },
                summary = "l’année en pixels, sa moyenne (${Score.format(average)}) et la répartition des notes",
            )
            find("annee", "Moyenne de l’année : ${Score.format(average)}, sur ${days(scored.size)} notés.", scored.map { it.date }, "notés", average, Fact(Score.format(average), "de moyenne sur l’année"))
            if (good.isNotEmpty()) find("annee.bons", "${French.count(good.size, "journée")} à 7 ou plus.", good, "à 7 ou plus", mood = averageOf(good), fact = count(good.size, "journée à 7 ou plus", "journées à 7 ou plus"))
            if (hard.isNotEmpty()) find("annee.durs", "${French.count(hard.size, "journée")} sous 3,5.", hard, "sous 3,5", mood = averageOf(hard), fact = count(hard.size, "journée sous 3,5", "journées sous 3,5"))
            longestStreaks(scored.filter { it.score < 50 }.map { it.date }).singleOrNull()?.let {
                find("creux", "Plus longue suite de journées sous 5,0 : ${days(it.days)}, du ${French.day(it.first)} au ${French.day(it.last)}.", it.dates(), "de suite sous 5,0", averageOf(it.dates()), Fact("${it.days}", "jours de suite sous 5,0"))
            }
        }

        private fun months() {
            val recapped = recap.pageOf<RecapPage.Months>()?.recap ?: return
            val (best, worst) = recapped.best to recapped.worst
            val change = recapped.biggestChange()
            topics += Topic(
                "graphique:mois", "Mois après mois", Scene.Months(recapped.months, seasons(scored)),
                listOfNotNull(
                    Fact(Score.format(best.first().average), "en ${months(best)}, ${if (best.size == 1) "ton meilleur mois" else "tes meilleurs mois"}"),
                    Fact(Score.format(worst.first().average), "en ${months(worst)}, ${if (worst.size == 1) "le plus dur" else "les plus durs"}"),
                    change?.let { (from, to) -> Fact((if (to.average > from.average) "+" else "−") + Score.format(abs(to.average - from.average)), "de ${French.month(from.month)} à ${French.month(to.month)}, le plus grand changement") },
                ),
                scored.map { it.date },
                "Un mois de moins de ${RecapRules.MONTH_DAYS} jours notés n’est ni le meilleur ni le plus dur.".takeIf { recapped.months.any { it.days < RecapRules.MONTH_DAYS } },
                summary = "la moyenne de chaque mois et de chaque saison, du meilleur mois (${months(best)}) au plus dur (${months(worst)})",
            )
            val compared = recapped.months.filter { it.days >= RecapRules.MONTH_DAYS }
            compared.forEach { month ->
                val rank = when {
                    best == listOf(month) -> ", le meilleur mois"
                    worst == listOf(month) -> ", le mois le plus dur"
                    month in best -> ", parmi les meilleurs mois"
                    month in worst -> ", parmi les mois les plus durs"
                    else -> ""
                }
                find("mois.${month.month}", "${name(month)} : ${Score.format(month.average)} de moyenne sur ${days(month.days)}$rank.", inMonth(month.month), French.of(French.month(month.month)), month.average, Fact(Score.format(month.average), "de moyenne en ${French.month(month.month)}"))
            }
            (listOfNotNull(best.singleOrNull(), worst.singleOrNull())).forEach { month -> inThatMonth(month, compared).forEach { (key, text, dates) -> find(key, text, dates, mood = month.average, part = ReportPart.TAGS) } }
            seasons(scored).forEach { find("saison.${it.key.name.lowercase()}", "${label(it.key)} : ${Score.format(it.average)} de moyenne sur ${days(it.days)}.", it.dates, seasonDays(it.key), it.average, Fact(Score.format(it.average), "de moyenne ${inSeason(it.key)}")) }
            change?.let { (from, to) ->
                find("mois.changement", "Plus grand changement d’un mois au suivant : de ${French.month(from.month)} (${Score.format(from.average)}) à ${French.month(to.month)} (${Score.format(to.average)}).", inMonth(from.month) + inMonth(to.month), "${French.of(French.month(from.month))} et ${French.of(French.month(to.month))}", to.average)
            }
        }

        private fun inMonth(month: Int) = scored.filter { it.date.monthValue == month }.map { it.date }

        /** Les tags plus présents ce mois-là que dans tout autre, ou absents de lui seul. */
        private fun inThatMonth(month: MonthAverage, compared: List<MonthAverage>): List<Triple<String, String, List<LocalDate>>> {
            val most = portraits.filter { it.peakMonth == month.month && it.months[month.month - 1] >= StoryRules.STREAK_DAYS }.sortedByDescending { it.months[month.month - 1] }.take(2).map {
                Triple("mois.${month.month}.tag.${it.tag.id}", "En ${French.month(month.month)}, ${days(it.months[month.month - 1])} avec ${it.tag.quoted}, plus que tout autre mois.", it.dates.filter { date -> date.monthValue == month.month })
            }
            val none = portraits.filter { portrait -> compared.size >= StoryRules.COMPARED_MONTHS && (1..recap.lastDay.monthValue).filter { portrait.months[it - 1] == 0 } == listOf(month.month) }.take(1).map {
                Triple("mois.${month.month}.sans.${it.tag.id}", "${name(month)} est le seul mois sans ${it.tag.quoted}.", inMonth(month.month))
            }
            return most + none
        }

        /** Le mois où un tag est le plus présent, s'il n'y en a qu'un. */
        private val TagPortrait.peakMonth: Int? get() = months.max().let { most -> months.indices.filter { months[it] == most }.singleOrNull()?.plus(1) }

        private fun bestMonth() {
            val recapped = recap.pageOf<RecapPage.Months>()?.recap ?: return
            if (recapped.months.count { it.days >= RecapRules.MONTH_DAYS } < StoryRules.COMPARED_MONTHS) return
            val best = recapped.best
            val dates = best.flatMap { inMonth(it.month) }
            val high = dates.maxOf(scores::getValue)
            val highest = dates.filter { scores[it] == high }
            val tag = best.singleOrNull()?.let { month -> portraits.filter { it.peakMonth == month.month && it.months[month.month - 1] >= StoryRules.STREAK_DAYS }.maxByOrNull { it.months[month.month - 1] } }
            topics += Topic(
                "graphique:meilleur-mois",
                if (best.size == 1) "${name(best.single())}, ton meilleur mois" else "${French.sentence(months(best))}, à égalité",
                Scene.Big(Score.format(best.first().average), "de moyenne\n${if (best.size == 1) "sur ${days(best.single().days)}" else "chacun"}", score = true),
                listOfNotNull(
                    count(dates.count { scores.getValue(it) >= Streak.GOOD }, "journée à 7 ou plus", "journées à 7 ou plus"),
                    Fact(Score.format(high), if (highest.size == 1) "le ${French.day(highest.single())}, sa plus haute note" else "sa plus haute note, ${highest.size} fois"),
                    tag?.let { Fact("${it.months[best.single().month - 1]}", "jours avec ${it.tag.quoted}, ton maximum en un mois", ReportPart.TAGS) },
                    Fact((if (best.first().average >= average) "+" else "−") + Score.format(abs(best.first().average - average)), "par rapport à ton année"),
                ),
                dates,
                summary = if (best.size == 1) "le meilleur mois, ${French.month(best.single().month)}" else "les meilleurs mois à égalité, ${months(best)}",
            )
        }

        private fun streak() {
            val all = longestStreaks(scored.filter { it.score >= Streak.GOOD }.map { it.date })
            val shown = all.firstOrNull() ?: return
            val days = shown.dates().map { ScoredDay(it, scores.getValue(it)) }
            val high = days.maxOf { it.score }
            val highest = days.filter { it.score == high }
            val text = "${days(shown.days)}, du ${French.day(shown.first)} au ${French.day(shown.last)}"
            topics += Topic(
                "graphique:serie", if (all.size == 1) "Ta plus belle série" else "Tes plus belles séries", Scene.Run(days.take(RUN), (days.size - RUN).coerceAtLeast(0)),
                listOfNotNull(
                    Fact(Score.format(mean(days)), "de moyenne sur ces jours-là"),
                    Fact(Score.format(high), if (highest.size == 1) "le ${French.day(highest.single().date)}, le sommet" else "au plus haut, ${highest.size} fois"),
                    if (all.size > 1) Fact("${all.size}", "séries aussi longues dans l’année, voici la première") else null,
                ),
                shown.dates(),
                summary = "la plus longue suite de journées à 7 ou plus : $text" + if (all.size > 1) ", une des ${all.size} à égalité" else "",
            )
            find("serie", "Plus longue suite de journées à 7 ou plus : $text." + if (all.size > 1) " ${all.size} suites sont aussi longues." else "", shown.dates(), "de suite à 7 ou plus", mean(days), Fact("${shown.days}", "jours de suite à 7 ou plus"))
        }

        private fun tags() {
            solid.forEachIndexed { rank, (tag, gap) ->
                val dates = portraits.find { it.tag.id == tag.id }?.dates.orEmpty().filter { it in scores }
                find("tag.${tag.id}", "Avec ${tag.quoted} : ${Score.format(gap.with)} de moyenne sur ${days(gap.days)} ; sans : ${Score.format(gap.without)} sur ${days(gap.others)}.", dates, "avec ${tag.quoted}", gap.with, Fact(Score.format(gap.with), "de moyenne avec ${tag.quoted}", ReportPart.TAGS), ReportPart.TAGS)
                // Un tag du week-end a de bonnes notes sans y être pour rien : les mêmes jours de la semaine le disent.
                Contrast.of(scored.filterNot { it.date.isWeekend }, dates.toSet())?.let {
                    find("tag.${tag.id}.semaine", "Du lundi au vendredi seulement, avec ${tag.quoted} : ${Score.format(it.withAverage)} sur ${days(it.with.size)} ; sans : ${Score.format(it.withoutAverage)} sur ${days(it.without.size)}.", it.with.map { day -> day.date }, "de semaine avec ${tag.quoted}", it.withAverage, Fact(Score.format(it.withAverage), "du lundi au vendredi avec ${tag.quoted}", ReportPart.TAGS), ReportPart.TAGS)
                }
                if (rank >= StoryRules.MOST_TAGS) return@forEachIndexed
                val portrait = portraits.find { it.tag.id == tag.id } ?: return@forEachIndexed
                topics += Topic(
                    "graphique:tag:${tag.id}", "Avec ${tag.quoted}",
                    Scene.Versus(Scene.Side(gap.with, if (gap.days == 1) "ce jour-là" else "ces ${gap.days} jours-là"), Scene.Side(gap.without, "les ${gap.others} autres jours")),
                    aboutTag(portrait), dates, COINCIDENCE, ReportPart.TAGS,
                    summary = "la moyenne avec ${tag.quoted} (${Score.format(gap.with)}, ${days(gap.days)}) et sans (${Score.format(gap.without)})",
                )
            }
            val most = portraits.take(5)
            if (portraits.size >= StoryRules.TAGS_SHOWN) {
                val top = portraits.filter { it.days == most.first().days }
                topics += Topic(
                    "graphique:tags", "Ce qui revient le plus", Scene.Bars(most.map { Scene.Bar(it.tag.name, "${it.days}", it.days / most.first().days.toFloat(), null) }),
                    listOfNotNull(
                        Fact("${portraits.size}", "tags sur au moins ${RecapRules.TAG_USE_DAYS} jours"),
                        most.first().peakMonth?.takeIf { top.size == 1 }?.let { month -> Fact("${most.first().months[month - 1]}", "jours avec ${most.first().tag.quoted} en ${French.month(month)}, son plus gros mois", ReportPart.TAGS) },
                        portraits.filter { it.shift != null }.maxByOrNull { abs(it.shift!!.after - it.shift.before) }?.let { Fact("${it.shift!!.before} → ${it.shift.after}", "jours avec ${it.tag.quoted}, d’une moitié de l’année à l’autre", ReportPart.TAGS) },
                    ),
                    most.flatMap { it.dates }.distinct().sorted(), "En nombre de jours.", ReportPart.TAGS,
                    summary = "les tags les plus présents, en nombre de jours : ${most.joinToString { "${it.tag.quoted} ${it.days}" }}",
                )
                portraits.mapNotNull { it.shift?.let { shift -> it to shift } }.take(3).forEach { (portrait, shift) ->
                    find("tag.${portrait.tag.id}.evolution", "${portrait.tag.quoted} : ${days(shift.before)} dans la première moitié des journées notées, puis ${shift.after} dans la seconde.", portrait.dates, "avec ${portrait.tag.quoted}", averageOf(portrait.dates), part = ReportPart.TAGS)
                }
            }
        }

        private fun aboutTag(portrait: TagPortrait): List<Fact> = listOfNotNull(
            portrait.effects.firstOrNull { it.solid && it.category != null }?.let { Fact(signed(it.gap.gap), "sur « ${it.category!!.name} » ces jours-là", ReportPart.TAGS) },
            portrait.with.maxByOrNull { it.second.size }?.let { (tag, dates) -> Fact("${dates.size}", "fois avec ${tag.quoted}", ReportPart.TAGS) },
            portrait.peakMonth?.let { Fact("${portrait.months[it - 1]}", "jours en ${French.month(it)}, son plus gros mois", ReportPart.TAGS) },
            averageOf(portrait.dates)?.let { portrait.dates.filter { date -> date in scores }.maxBy(scores::getValue) }?.let { best ->
                val times = portrait.dates.count { scores[it] == scores[best] }
                Fact(Score.format(scores.getValue(best)), if (times == 1) "le ${French.day(best)}, sa meilleure journée" else "à sa meilleure note, $times fois", ReportPart.TAGS)
            },
        ).take(4)

        private fun pairs() {
            val pairs = recap.pageOf<RecapPage.TagPortraits>()?.pairs.orEmpty().map { (first, second, dates) -> Triple(first, second, dates.filter { it in scores }) }
            pairs.filter { it.third.size >= StoryRules.AVERAGE_DAYS }.take(6).forEachIndexed { rank, (first, second, dates) ->
                val both = averageOf(dates) ?: return@forEachIndexed
                val key = "${first.id}-${second.id}"
                find("ensemble.$key", "${first.quoted} et ${second.quoted} ensemble : ${days(dates.size)} notés, ${Score.format(both)} de moyenne. Ils vont ensemble plus souvent que par hasard.", dates, "avec ${first.quoted} et ${second.quoted}", both, Fact(Score.format(both), "de moyenne avec ${first.quoted} et ${second.quoted}", ReportPart.TAGS), ReportPart.TAGS)
                if (rank >= StoryRules.MOST_PAIRS) return@forEachIndexed
                fun only(tag: TagEntity, other: TagEntity): Scene.Tile? {
                    val alone = (portraits.find { it.tag.id == tag.id }?.dates.orEmpty() - portraits.find { it.tag.id == other.id }?.dates.orEmpty().toSet()).filter { it in scores }
                    return averageOf(alone)?.takeIf { alone.size >= StoryRules.AVERAGE_DAYS }?.let { Scene.Tile(it, "${tag.quoted} sans ${other.quoted}", days(alone.size)) }
                }
                val either = (portraits.filter { it.tag.id == first.id || it.tag.id == second.id }.flatMap { it.dates }).toSet()
                val neither = scored.filterNot { it.date in either }
                topics += Topic(
                    "graphique:ensemble:$key", "${first.quoted} et ${second.quoted}",
                    Scene.Tiles(
                        listOfNotNull(
                            Scene.Tile(both, "Les deux ensemble", days(dates.size)),
                            only(first, second),
                            only(second, first),
                            if (neither.size >= StoryRules.AVERAGE_DAYS) Scene.Tile(mean(neither), "Ni l’un ni l’autre", days(neither.size)) else null,
                        ),
                    ),
                    dates = dates, note = COINCIDENCE, part = ReportPart.TAGS,
                    summary = "${first.quoted} et ${second.quoted} ensemble (${days(dates.size)}, ${Score.format(both)}), l’un sans l’autre, et sans les deux",
                )
            }
        }

        private fun week() {
            val week = recap.pageOf<RecapPage.Rhythm>()?.weekdays ?: return
            week.slices.forEach { find("semaine.${it.key.name.lowercase()}", "${French.sentence(French.weekday(it.key))} : ${Score.format(it.average)} de moyenne sur ${days(it.days)}${apart(week, it)}.", it.dates, "de ${French.weekday(it.key)}", it.average, Fact(Score.format(it.average), "de moyenne le ${French.weekday(it.key)}")) }
            val weekend = Contrast.of(own, own.map { it.date }.filter { it.isWeekend }.toSet())
            weekend?.let { find("semaine.weekend", "Samedi et dimanche : ${Score.format(it.withAverage)} sur ${days(it.with.size)} ; du lundi au vendredi : ${Score.format(it.withoutAverage)} sur ${days(it.without.size)}.", it.with.map { day -> day.date }, "de week-end", it.withAverage, Fact(Score.format(it.withAverage), "de moyenne le week-end")) }
            if (week.slices.size < StoryRules.WEEKDAYS) return
            topics += Topic(
                "graphique:semaine", "Ta semaine type", Scene.Bars(week.slices.map { Scene.Bar(French.sentence(French.weekday(it.key)), Score.format(it.average), it.average / 100f, it.average) }),
                listOfNotNull(
                    week.high?.let { Fact(Score.format(it.average), "le ${French.weekday(it.key)}, nettement au-dessus du reste") },
                    week.low?.let { Fact(Score.format(it.average), "le ${French.weekday(it.key)}, nettement en dessous du reste") },
                    weekend?.let { Fact(Score.format(it.withAverage), "le week-end") },
                    weekend?.let { Fact(Score.format(it.withoutAverage), "du lundi au vendredi") },
                ),
                own.map { it.date }, if (week.high == null && week.low == null) "Aucun jour ne se détache nettement des autres." else null,
                summary = "la moyenne de chaque jour de la semaine",
            )
        }

        private fun parts() {
            val parts = recap.pageOf<RecapPage.Rhythm>()?.parts ?: return
            parts.slices.forEach { find("heures.${it.key.name.lowercase()}", "Moments notés ${French.during(it.key)} : ${Score.format(it.average)} de moyenne sur ${days(it.days)}${apart(parts, it)}.", it.dates, "avec un moment ${French.during(it.key)}", it.average) }
            topics += Topic(
                "graphique:heures", "Au fil de la journée", Scene.Bars(parts.slices.map { Scene.Bar(French.sentence(French.part(it.key)), Score.format(it.average), it.average / 100f, it.average) }),
                parts.slices.map { Fact("${it.days}", "jours avec un moment ${French.during(it.key)}") },
                parts.slices.flatMap { it.dates }.distinct().sorted(), "D’après les notes de tes moments.",
                summary = "la moyenne des moments selon la partie de la journée",
            )
        }

        private fun <K> apart(all: SlicesRecap<K>, slice: Slice<K>) = when (slice) {
            all.high -> ", nettement mieux que le reste"
            all.low -> ", nettement moins bien que le reste"
            else -> ""
        }

        private fun places() {
            val cities = recap.pageOf<RecapPage.Places>()?.cities ?: return
            cities.take(8).forEach { find("ville.${it.key.replace(Regex("[^\\p{L}\\d]"), "_")}", "Près ${PlaceRules.of(it.key)} : ${Score.format(it.average)} de moyenne sur ${days(it.days)}.", it.dates, "près ${PlaceRules.of(it.key)}", it.average, Fact(Score.format(it.average), "de moyenne près ${PlaceRules.of(it.key)}", ReportPart.CITIES), ReportPart.CITIES) }
            val best = cities.filter { it.average == cities.maxOf { city -> city.average } }
            // Un jour passé dans deux villes n'est pas « loin » de la première.
            val elsewhere = cities.drop(1).flatMap { it.dates }.distinct() - cities.first().dates.toSet()
            topics += Topic(
                "graphique:endroits", "Là où tu étais", Scene.Tiles(cities.take(4).map { Scene.Tile(it.average, it.key, "${days(it.days)} notés") }),
                listOfNotNull(
                    Fact(Score.format(best.first().average), "près ${French.list(best.map { PlaceRules.of(it.key) })}, ta meilleure moyenne", ReportPart.CITIES),
                    averageOf(elsewhere)?.takeIf { elsewhere.size >= StoryRules.AVERAGE_DAYS }?.let { Fact(Score.format(it), "loin ${PlaceRules.of(cities.first().key)}, sur ${days(elsewhere.size)}", ReportPart.CITIES) },
                ),
                cities.flatMap { it.dates }.distinct().sorted(), "À partir de ${RecapRules.SLICE_DAYS} jours notés au même endroit.", ReportPart.CITIES,
                summary = "la moyenne près de chaque ville : ${cities.take(4).joinToString { "${it.key} ${Score.format(it.average)}" }}",
            )
        }

        private fun photos() {
            val page = recap.pageOf<RecapPage.Photos>() ?: return
            if (page.total < StoryRules.PHOTOS) return
            fun facts(dates: List<LocalDate>, total: Int, part: ReportPart): List<Fact> {
                val months = dates.groupingBy { it.monthValue }.eachCount()
                val most = months.filterValues { it == months.values.max() }.keys.singleOrNull()
                return listOfNotNull(Fact("$total", "photos et vidéos gardées", part), averageOf(dates.distinct())?.let { Fact(Score.format(it), "de moyenne ces jours-là, sur ${days(dates.distinct().count { date -> date in scores })}", part) }, most?.let { Fact(French.month(it), "le mois où tu en as gardé le plus", part) }.takeIf { total >= 10 })
            }
            val all = (recap.photos.flatMap { (date, photos) -> List(photos.size) { date } }).sorted().ifEmpty { page.photos.map { it.date } }
            topics += Topic("photos:annee", "En images", Scene.Photos(page.photos.filter { it.photo.duration == null }.ifEmpty { page.photos }.spread(3)), facts(all, page.total, ReportPart.FIGURES).take(2), all.distinct(), summary = "trois photos prises dans l’année, que tu ne vois pas (${page.total} en tout)")
            page.byTag.filter { it.total >= StoryRules.ALBUM_PHOTOS }.take(StoryRules.MOST_ALBUMS).forEach { album ->
                val dates = portraits.find { it.tag.id == album.tag.id }?.photos?.map { it.date } ?: album.photos.map { it.date }
                topics += Topic("photos:tag:${album.tag.id}", album.tag.name, Scene.Photos(album.photos.spread(3)), facts(dates, album.total, ReportPart.TAGS).take(2), dates.distinct().sorted(), part = ReportPart.TAGS, summary = "trois photos des jours avec ${album.tag.quoted}, que tu ne vois pas (${album.total} en tout)")
            }
        }

        /** Les écarts que le récap ne calcule pas : jugés ensemble, comme les siens le sont entre eux. */
        private fun comparisons() {
            val categories = recap.pageOf<RecapPage.Categories>()
            val names = categories?.evolutions.orEmpty().associate { it.first.id to it.first.name }
            // Une note estimée vient des catégories, sommeil compris : la comparer au sommeil la comparerait à elle-même.
            val chosen = scored.filter { day -> !day.fromPeriod && recap.days[day.date]?.estimated == false }
            val nights = sleepCategory?.let { categories?.days?.get(it) }.orEmpty().filterNot { it.fromPeriod }.associate { it.date to it.score }
            val night = Contrast.of(chosen.filter { it.date in nights }, nights.filterValues { it < StoryRules.BAD_NIGHT }.keys)
            val next = solid.mapNotNull { (tag) -> Contrast.nextDay(own, portraits.find { it.tag.id == tag.id }?.dates.orEmpty().toSet())?.let { tag to it } }
            val together = categoriesTogether(categories?.days.orEmpty().filterKeys { it in names })
            val kept = Chance.kept(listOfNotNull(night?.chance) + next.map { it.second.chance } + together.map { it.chance })
            val start = if (night == null) 0 else 1
            if (night != null && kept[0] && night.isWide) nights(night, names[sleepCategory] ?: return)
            next.forEachIndexed { i, (tag, it) ->
                if (kept[start + i] && it.isWide) find("tag.${tag.id}.lendemain", "Le lendemain d’un jour avec ${tag.quoted} : ${Score.format(it.withAverage)} sur ${days(it.with.size)} ; les autres lendemains : ${Score.format(it.withoutAverage)}.", it.with.map { day -> day.date }, "juste après ${tag.quoted}", it.withAverage, Fact(Score.format(it.withAverage), "de moyenne le lendemain", ReportPart.TAGS), ReportPart.TAGS)
            }
            moved = together.filterIndexed { i, it -> kept[start + next.size + i] && abs(it.link) >= StoryRules.TOGETHER_LINK }.sortedByDescending { abs(it.link) }
            moved.take(3).forEach {
                val (first, second) = names.getValue(it.first) to names.getValue(it.second)
                find("categories.${it.first}-${it.second}", "« $first » et « $second » ${if (it.link > 0) "montent et baissent souvent les mêmes jours" else "vont souvent en sens contraire"}, sur ${days(it.dates.size)} où les deux sont notées.", it.dates, "où « $first » et « $second » sont notées")
            }
        }

        private var moved: List<Together> = emptyList()

        private fun nights(night: Contrast, category: String) {
            val dates = night.with.map { it.date }
            val worse = portraits.filter { it.tag.id in solid.map { (tag) -> tag.id } }.map { it to it.dates.filter { date -> date in dates } }.filter { it.second.size in StoryRules.STREAK_DAYS until dates.size }
                .minByOrNull { (_, both) -> averageOf(both) ?: Score.MAX }
            topics += Topic(
                "graphique:nuits", "Après une mauvaise nuit",
                Scene.Versus(Scene.Side(night.withAverage, "ces ${dates.size} jours-là"), Scene.Side(night.withoutAverage, "les ${night.without.size} autres jours")),
                listOfNotNull(
                    Fact("${dates.size}", "nuits sous ${Score.format(StoryRules.BAD_NIGHT)} dans « $category »"),
                    Fact(signed(night.gap), "sur la note de la journée"),
                    worse?.let { (portrait, both) -> averageOf(both)?.let { Fact(Score.format(it), "avec ${portrait.tag.quoted} en plus, ${days(both.size)} seulement", ReportPart.TAGS) } },
                ),
                dates, COINCIDENCE, summary = "la moyenne après une mauvaise nuit (${Score.format(night.withAverage)}) et après les autres (${Score.format(night.withoutAverage)})",
            )
            find("nuits", "Après une nuit notée sous 5,0 : ${Score.format(night.withAverage)} de moyenne sur ${days(dates.size)} ; après les autres : ${Score.format(night.withoutAverage)} sur ${days(night.without.size)}.", dates, "après une mauvaise nuit", night.withAverage, Fact(Score.format(night.withAverage), "de moyenne après une mauvaise nuit"))
        }

        private fun categories() {
            val all = recap.pageOf<RecapPage.Categories>()?.evolutions.orEmpty().sortedByDescending { it.second.average }
            all.take(8).forEach { (category, it) ->
                val way = when (it.trend) {
                    Trend.UP -> "en hausse, de ${Score.format(it.before)} à ${Score.format(it.after)}"
                    Trend.DOWN -> "en baisse, de ${Score.format(it.before)} à ${Score.format(it.after)}"
                    Trend.STEADY -> "stable"
                }
                find("categorie.${category.id}", "« ${category.name} » : ${Score.format(it.average)} de moyenne sur ${days(it.days)}, $way entre les deux moitiés.", recap.pageOf<RecapPage.Categories>()?.days?.get(category.id).orEmpty().map { day -> day.date }, "où « ${category.name} » est notée", it.average, Fact(Score.format(it.average), "de moyenne pour « ${category.name} »"))
            }
            if (all.size < StoryRules.CATEGORIES) return
            val names = all.associate { it.first.id to it.first.name }
            val most = all.filter { it.second.trend != Trend.STEADY }.maxByOrNull { abs(it.second.after - it.second.before) }
            topics += Topic(
                "graphique:categories", "Tes catégories",
                Scene.Tiles(
                    all.take(5).map { (category, it) ->
                        val way = when (it.trend) {
                            Trend.UP -> "En hausse"
                            Trend.DOWN -> "En baisse"
                            Trend.STEADY -> "Stable"
                        }
                        Scene.Tile(it.average, category.name, "$way · ${days(it.days)}")
                    },
                ),
                listOfNotNull(
                    most?.let { (category, it) -> Fact(signed(it.after - it.before), "pour « ${category.name} », d’une moitié de l’année à l’autre") },
                    moved.firstOrNull()?.let { Fact("${it.dates.size}", "jours où « ${names.getValue(it.first)} » et « ${names.getValue(it.second)} » ${if (it.link > 0) "vont souvent de pair" else "s’opposent souvent"}") },
                ),
                recap.pageOf<RecapPage.Categories>()?.days.orEmpty().filterKeys { it in names }.values.flatten().map { it.date }.distinct().sorted(),
                summary = "la moyenne et l’évolution de chaque catégorie",
            )
        }

        private fun periods() {
            val all = recap.pageOf<RecapPage.Rhythm>()?.periods.orEmpty().filter { PeriodRules.length(it.period.start, it.period.end) >= StoryRules.PERIOD_DAYS }
            if (all.isEmpty()) return
            fun dates(record: PeriodRecord) = scored.map { it.date }.filter { it in record }
            val best = all.maxOf { it.value ?: 0 }
            topics += Topic(
                "graphique:periodes", if (all.size == 1) "Une période à part" else "Tes périodes",
                Scene.Tiles(all.take(4).map { Scene.Tile(it.value, range(it.period.start, it.period.end), days(PeriodRules.length(it.period.start, it.period.end))) }),
                listOfNotNull(
                    if (all.size > 1) Fact("${all.size}", "périodes notées") else null,
                    if (all.size > 1) Fact(Score.format(best), if (all.count { it.value == best } == 1) "pour la mieux notée" else "pour les ${all.count { it.value == best }} mieux notées") else null,
                    Fact(Score.format(average), "de moyenne sur l’année, pour comparer"),
                ),
                all.flatMap(::dates).distinct().sorted(), summary = "les périodes notées les plus longues",
            )
            all.take(4).forEach { find("periode.${it.period.id}", "Période du ${French.day(it.period.start)} au ${French.day(it.period.end)}, ${days(PeriodRules.length(it.period.start, it.period.end))} : ${Score.format(checkNotNull(it.value))}.", dates(it), "de cette période", it.value) }
        }

        private fun recoveries() {
            val found = Recoveries.of(scored, average) ?: return
            val longest = found.longest
            val usual = if (found.average % 10 == 0) "${found.average / 10}" else Score.format(found.average)
            val unit = French.days(found.average)
            val many = found.all.size
            topics += Topic(
                "graphique:remontee", "Le temps de remonter", Scene.Big("${found.lows.size}", "journées\nsous 3,5"),
                listOfNotNull(
                    Fact(usual, "$unit en moyenne pour revenir à ${Score.format(average)}, sur $many fois"),
                    Fact("${longest.days}", "jours la fois la plus longue, depuis le ${French.day(longest.low)}").takeIf { found.all.count { it.days == longest.days } == 1 },
                    count(found.all.count { it.days == 1 }, "fois dès le lendemain", "fois dès le lendemain"),
                ),
                found.lows, "La dernière fois n’est pas encore finie : elle n’est pas comptée.".takeIf { found.open },
                summary = "${found.lows.size} journées sous 3,5, et $usual $unit en moyenne avant de revenir à la moyenne de l’année",
            )
            find("remontee", "Après une journée sous 3,5, $usual $unit en moyenne avant de revenir à ${Score.format(average)} ou plus, sur $many fois. La plus longue : ${days(longest.days)}.", found.lows, "sous 3,5", average, Fact(usual, "$unit en moyenne pour remonter"))
        }

        private fun memorables() {
            val page = recap.pageOf<RecapPage.Memorables>() ?: return
            if (page.items.size < StoryRules.MEMORABLES) return
            // Ceux qui ont un texte d'abord : une note seule ne rappelle rien.
            val shown = page.items.map { it.memorable }.sortedWith(compareBy({ textOf(it).isNullOrBlank() }, { -abs((it.score ?: 50) - 50) })).take(4).sortedByDescending { it.score ?: -1 }
            val dates = page.items.flatMap { (memorable) ->
                if (memorable is MemorablePeriod) scored.map { it.date }.filter { it in memorable.record } else listOf(memorable.date)
            }.distinct().sorted()
            val high = page.items.count { (it.memorable.score ?: 0) >= Streak.GOOD }
            topics += Topic(
                // Une note très haute ou très basse suffit à en faire un jour mémorable : personne ne l'a choisi.
                "graphique:memorables", if (page.items.all { MemorableReason.MANUAL in it.memorable.reasons }) "Ce que tu as voulu garder" else "Ce qui sort du lot",
                Scene.Tiles(shown.map { Scene.Tile(it.score, textOf(it)?.trim()?.takeIf { text -> text.isNotEmpty() }?.let { text -> "« $text »" } ?: dateOf(it), if (textOf(it).isNullOrBlank()) "Sans texte" else dateOf(it)) }),
                listOfNotNull(count(page.items.size, "souvenir à part", "souvenirs à part"), count(high, "d’entre eux noté 7 ou plus", "d’entre eux notés 7 ou plus")),
                // Le détail ne peut rien ouvrir d'un jour jamais noté ni écrit.
                dates, summary = "quatre jours ou moments mémorables au plus, avec ce qui en a été écrit",
            )
            find("memorables", "${French.count(page.items.size, "jour, moment ou période mémorable", "jours, moments ou périodes mémorables")}, dont $high à 7 ou plus.", dates, if (dates.size == 1) "mémorable" else "mémorables", averageOf(dates), count(page.items.size, "souvenir à part", "souvenirs à part"))
        }

        private fun textOf(memorable: Memorable): String? = when (memorable) {
            is MemorableDay -> memorable.day.reason
            is MemorableMoment -> memorable.record.moment.reason
            is MemorablePeriod -> memorable.record.period.text
        }

        private fun dateOf(memorable: Memorable): String = when (memorable) {
            is MemorableDay -> full(memorable.date)
            is MemorableMoment -> "Moment du ${French.day(memorable.date)}"
            is MemorablePeriod -> range(memorable.record.period.start, memorable.record.period.end)
        }

        /** Les extrêmes d'abord, puis les mémorables, puis les autres journées qui ont un texte : elles ne sont que retrouvées. */
        private fun citations(): List<Citation> {
            val stats = recap.pageOf<RecapPage.Overview>()?.stats
            val (high, low) = stats?.highest?.dates.orEmpty() to stats?.lowest?.dates.orEmpty()
            // La plus haute, la plus basse, puis les autres à égalité : pas deux bonnes journées avant une dure.
            val extremes = (0 until maxOf(high.size, low.size)).flatMap { listOfNotNull(high.getOrNull(it), low.getOrNull(it)) }
            fun ofDay(date: LocalDate) = recap.days[date]?.let { citation("jour-$date", full(date), it.reason, date, date, it.score) }
            val marked = recap.pageOf<RecapPage.Memorables>()?.items.orEmpty().map { (memorable) ->
                when (memorable) {
                    is MemorableDay -> ofDay(memorable.date)
                    is MemorableMoment -> citation("moment-${memorable.record.moment.id}", dateOf(memorable), textOf(memorable), memorable.date, memorable.date, memorable.score)
                    is MemorablePeriod -> memorable.record.period.let { citation("periode-${it.id}", dateOf(memorable), it.text, it.start, it.end, memorable.score) }
                }
            }
            val offered = (extremes.map(::ofDay) + marked).filterNotNull().distinctBy { it.id }
            offeredIds = offered.map { it.id }.toSet()
            return offered + recap.days.keys.sorted().mapNotNull(::ofDay).filter { it.id !in offeredIds }
        }

        private var offeredIds: Set<String> = emptySet()

        /** Un texte entier, que l'IA peut citer comme appui au même titre qu'un constat. */
        private fun written(writing: Writing) {
            val (id, said, from, to, time, score) = writing
            fun far(date: LocalDate) = French.day(date) + if (date.year == recap.year) "" else " ${date.year}"
            val date = if (from == to) full(from) else "Du ${far(from)} au ${far(to)}"
            val head = listOfNotNull(date, time?.let { "moment de ${it.hour} h" + if (it.minute == 0) "" else " %02d".format(it.minute) }, score?.let(Score::format)).joinToString(", ")
            // Une seule ligne, et pas de guillemets qui fermeraient les siens : un texte ne peut pas se faire passer pour la demande.
            val text = said.replace(Regex("\\s+"), " ").replace(Regex("«\\s*"), "“").replace(Regex("\\s*»"), "”")
            val dates = generateSequence(maxOf(from, LocalDate.of(recap.year, 1, 1))) { it.plusDays(1) }.takeWhile { it <= minOf(to, recap.lastDay) }.toList()
            findings += Finding(findings.size + 1, WORDS + id, "$head : « $text »", dates, mood = score, part = ReportPart.TEXTS, words = Words(id, head, writing.tags.map { it.name }, text))
        }

        private fun citation(id: String, from: String, said: String?, start: LocalDate, end: LocalDate, score: Int?): Citation? =
            said?.trim()?.takeIf { it.length in SHORTEST_QUOTE..LONGEST_QUOTE }?.let { Citation(0, "citation:$id", Quote(from, it), start, end, score) }

        private fun words(said: Citation): Topic {
            val (number, id, quote, from, to, score) = said
            val around = listOfNotNull(
                scores[from.minusDays(1)]?.let { Fact(Score.format(it), "la veille") },
                scores[to.plusDays(1)]?.let { Fact(Score.format(it), "le lendemain") },
            )
            val dates = generateSequence(maxOf(from, LocalDate.of(recap.year, 1, 1))) { it.plusDays(1) }.takeWhile { it <= minOf(to, recap.lastDay) }.toList()
            return Topic(
                id, quote.from, Scene.Words(quote.text, quote.from, score), around, dates, part = ReportPart.TEXTS,
                summary = "ce que la personne a écrit, citation $number : ${quote.from}" + score?.let { ", ${Score.format(it)}" }.orEmpty() + if (from == to) rankOf(from) else "", quote = number,
            )
        }

        /** Ce qu'une IA a le droit d'en dire : à égalité, aucune journée n'est la plus haute. */
        private fun rankOf(date: LocalDate): String {
            val stats = recap.pageOf<RecapPage.Overview>()?.stats?.takeIf { it.highest.score != it.lowest.score }
            return when (listOf(date)) {
                stats?.highest?.dates -> ", la journée la plus haute de l’année"
                stats?.lowest?.dates -> ", la journée la plus basse de l’année"
                else -> ""
            }
        }

        private fun yearBefore() {
            val both = TwoYears.of(scored, before, recap.lastDay) ?: return
            val (now, then) = both.nowAverage to both.beforeAverage
            val last = recap.year - 1
            topics += Topic(
                "graphique:annee-avant", "$last, puis ${recap.year}", Scene.Versus(Scene.Side(then, "$last"), Scene.Side(now, "${recap.year}")),
                listOfNotNull(
                    Fact(signed(now - then), "d’une année à l’autre"),
                    if (both.months.size >= StoryRules.COMPARED_MONTHS) Fact("${both.better} sur ${both.months.size}", "${if (both.better < 2) "mois mieux noté" else "mois mieux notés"} qu’en $last") else null,
                    Fact("${both.before.size} → ${both.now.size}", "jours notés"),
                ),
                both.now.map { it.date }, "Les deux années sont comparées du ${French.day(both.from)} au ${French.day(both.to)}.",
                summary = "la moyenne de $last (${Score.format(then)}) et celle de ${recap.year} (${Score.format(now)})",
            )
            find("annee.avant", "Du ${French.day(both.from)} au ${French.day(both.to)}, moyenne de $last : ${Score.format(then)} sur ${days(both.before.size)} ; de ${recap.year} : ${Score.format(now)} sur ${days(both.now.size)}.", both.now.map { it.date }, "notés", now, Fact(signed(now - then), "par rapport à $last"))
        }

        private fun range(start: LocalDate, end: LocalDate) = "Du ${French.day(start)} au ${French.day(end)}"
        private fun full(date: LocalDate) = "${French.sentence(French.weekday(date.dayOfWeek))} ${French.day(date)}"
        private fun days(count: Int) = French.count(count, "jour")
        private fun count(number: Int, one: String, many: String): Fact? = if (number == 0) null else Fact("$number", if (number == 1) one else many)
        private fun signed(gap: Int) = (if (gap < 0) "−" else "+") + Score.format(abs(gap))
        private fun name(month: MonthAverage) = French.sentence(French.month(month.month))
        private fun months(months: List<MonthAverage>) = French.list(months.map { French.month(it.month) })
        private val TagEntity.quoted get() = "« $name »"
        private fun inSeason(season: Season) = if (season == Season.SPRING) "au printemps" else "en ${label(season).lowercase()}"
        private fun seasonDays(season: Season) = if (season == Season.SPRING) "de printemps" else French.of(label(season).lowercase())
    }
}

internal fun label(season: Season): String = when (season) {
    Season.WINTER -> "Hiver"
    Season.SPRING -> "Printemps"
    Season.SUMMER -> "Été"
    Season.AUTUMN -> "Automne"
}

private const val COINCIDENCE = "Une coïncidence, pas forcément une cause."
private const val RUN = 12

/** Ce qui commence la clé d'un texte de la personne. */
private const val WORDS = "mots."

/** Un mot seul ne fait pas une story, et un très long texte n'y tient pas : il reste dans sa journée. */
private const val SHORTEST_QUOTE = 12
private const val LONGEST_QUOTE = 280
