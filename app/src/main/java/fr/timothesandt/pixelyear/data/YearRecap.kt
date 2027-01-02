package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.DayPart
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.Evolution
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MonthsRecap
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Slice
import fr.timothesandt.pixelyear.domain.SlicesRecap
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.TagEffect
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.TagInsights
import fr.timothesandt.pixelyear.domain.TagPair
import fr.timothesandt.pixelyear.domain.TagPeak
import fr.timothesandt.pixelyear.domain.TagShift
import fr.timothesandt.pixelyear.domain.TagsRecap
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.spread
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Une page du récap. Elle n'existe que s'il y a assez de données pour elle. */
sealed interface RecapPage {
    /** [elapsed] : jours de l'année déjà passés, aujourd'hui compris. */
    data class Overview(
        val stats: YearStats,
        val counted: Int,
        val elapsed: Int,
        val scores: List<Int>,
        val streak: Streak? = null,
        /** Ce qui a été écrit pour la meilleure journée et la plus dure. */
        val quotes: List<Quote> = emptyList(),
    ) : RecapPage
    data class Months(val recap: MonthsRecap, val counted: Int) : RecapPage

    /** Ce qui revient d'une semaine à l'autre ou d'une heure à l'autre, et les suites. Jamais vide. */
    data class Rhythm(
        val weekdays: SlicesRecap<DayOfWeek>? = null,
        val parts: SlicesRecap<DayPart>? = null,
        val good: Streak? = null,
        /** La plus longue suite de jours notés. */
        val rated: Streak? = null,
        /** Les périodes notées, de la plus longue à la plus courte. */
        val periods: List<PeriodRecord> = emptyList(),
    ) : RecapPage

    /** [days] : les jours où chaque catégorie est notée, par son identifiant. */
    data class Categories(val evolutions: List<Pair<CriterionEntity, Evolution>>, val days: Map<Long, List<ScoredDay>> = emptyMap()) : RecapPage

    /** Les tags et la note globale : seulement les écarts assez grands pour n'être qu'un hasard. */
    data class Tags(val better: List<Pair<TagEntity, TagGap>>, val worse: List<Pair<TagEntity, TagGap>>) : RecapPage

    /** Les tags eux-mêmes, du plus présent au moins présent. Jamais vide. */
    data class TagPortraits(
        val portraits: List<TagPortrait>,
        val pairs: List<NamedPair> = emptyList(),
        val best: TagPeak? = null,
        val worst: TagPeak? = null,
    ) : RecapPage {
        fun of(tagId: Long): TagPortrait? = portraits.find { it.tag.id == tagId }

        /** Les écarts solides sur une catégorie, du plus grand au plus petit. */
        val onCategories: List<Pair<TagEntity, NamedEffect>> =
            portraits.flatMap { portrait -> portrait.effects.filter { it.solid && it.category != null }.map { portrait.tag to it } }.sortedByDescending { it.second.gap.size }
    }

    /** Les villes près desquelles des journées notées se sont passées, de la plus fréquente à la moins fréquente. */
    data class Places(val cities: List<Slice<String>>) : RecapPage
    data class Memorables(val items: List<MemorableItem>) : RecapPage

    /** [byTag] : les photos des tags qui en ont assez, chacune répartie sur l'année de la même façon, et leur nombre. */
    data class Photos(val photos: List<DatedPhoto>, val total: Int, val byTag: List<TagAlbum> = emptyList()) : RecapPage
}

data class TagAlbum(val tag: TagEntity, val photos: List<DatedPhoto>, val total: Int)

/** [category] nulle : la note globale. */
data class NamedEffect(val category: CriterionEntity?, val gap: TagGap, val solid: Boolean)

data class NamedPair(val first: TagEntity, val second: TagEntity, val dates: List<LocalDate>)

/** Tout ce que l'année dit d'un tag. */
data class TagPortrait(
    val tag: TagEntity,
    val dates: List<LocalDate>,
    /** Jours de chaque mois, de janvier à décembre. */
    val months: List<Int>,
    val shift: TagShift? = null,
    /** La note globale d'abord, puis les catégories du plus grand écart au plus petit. */
    val effects: List<NamedEffect> = emptyList(),
    /** Ceux qui vont souvent avec lui, et leurs jours communs. */
    val with: List<Pair<TagEntity, List<LocalDate>>> = emptyList(),
    val photos: List<DatedPhoto> = emptyList(),
) {
    val days: Int get() = dates.size
}

data class MemorableItem(val memorable: Memorable, val photos: List<StoredPhoto>)

/** [date] : celle de la journée, ou le premier jour de la période dans l'année. [rated] : la journée a une note à relire. */
data class DatedPhoto(val photo: StoredPhoto, val date: LocalDate, val rated: Boolean = false, val period: PeriodRecord? = null)

/**
 * Un texte de la personne, en entier. [id] : sa journée, son moment ou sa période, comme dans une citation. [from] et [to] : ses
 * jours. [tags] : ceux posés au même endroit.
 */
data class Writing(val id: String, val text: String, val from: LocalDate, val to: LocalDate, val time: LocalTime?, val score: Int?, val tags: List<TagEntity>)

/**
 * Ce que les pages résument, en entier et sans seuil : de quoi refaire les mêmes calculs sur un mois, ou sur plusieurs années. Un
 * tag posé deux jours par an ne fait pas une page de l'année, mais compte sur dix ans.
 */
data class RecapMaterial(
    val tagged: Map<TagEntity, Set<LocalDate>> = emptyMap(),
    val cities: Map<String, Set<LocalDate>> = emptyMap(),
    val categories: Map<CriterionEntity, List<ScoredDay>> = emptyMap(),
    val photos: List<DatedPhoto> = emptyList(),
)

/** L'année racontée avec les mêmes calculs que l'écran Année. [ongoing] : elle n'est pas finie, le 31 décembre compris. */
data class YearRecap(
    val year: Int,
    val lastDay: LocalDate,
    val ongoing: Boolean,
    val pages: List<RecapPage>,
    /** Chaque journée de l'année, pour montrer celles qui sont derrière un chiffre. */
    val days: Map<LocalDate, DaySummary> = emptyMap(),
    /** La même année que l'écran Année, pour la dessiner en pixels. */
    val data: YearData? = null,
    val photos: Map<LocalDate, List<StoredPhoto>> = emptyMap(),
    /** Tout ce que la personne a écrit, dans l'ordre. */
    val writings: List<Writing> = emptyList(),
    val material: RecapMaterial = RecapMaterial(),
    /** Montré en attendant les villes, dont la première lecture est longue. À ne pas confier à une IA. */
    val partial: Boolean = false,
) {
    /** Change dès qu'une note, un texte ou un tag de l'année change. Pour savoir si un récap gardé est encore à jour. */
    val fingerprint: Int by lazy {
        (
            days.values.sortedBy { it.date }.map { "${it.date} ${it.score} ${it.reason}" } + writings.map { "${it.id} ${it.score} ${it.text} ${it.tags.map { tag -> tag.name }}" } +
                pageOf<RecapPage.TagPortraits>()?.portraits.orEmpty().map { "${it.tag.name} ${it.dates}" }
            ).hashCode()
    }

    inline fun <reified P : RecapPage> pageOf(): P? = pages.firstNotNullOfOrNull { it as? P }

    companion object {
        /** Assez pour remplir un écran sans tout montrer. */
        const val PHOTOS = 12
        const val FEWEST_PHOTOS = 3

        /** Une suite de jours notés se remarque à partir d'une semaine. */
        private const val RATED_STREAK = 7

        /** [photos] : celles des journées de l'année, dans l'ordre. [cities] : les jours passés près de chaque ville. */
        fun of(source: YearSource, photos: List<PhotoEntity>, cities: Map<String, Set<LocalDate>> = emptyMap()): YearRecap {
            val year = source.year
            val first = LocalDate.of(year, 1, 1)
            val lastDay = minOf(source.today, LocalDate.of(year, 12, 31))
            val data = source.data(null)
            val scored = data.days.values.toList().scored().sortedBy { it.date }
            val links = TagLinks(source, photos, data)
            val byCategory = source.categories.associateWith { category ->
                source.data(category.id).categoryValues.orEmpty().map { (date, value) -> ScoredDay(date, value.score, fromPeriod = value.periods.isNotEmpty()) }
            }
            val insights = TagInsights.of(scored, links.days, byCategory.mapKeys { it.key.id })
            val pages = listOfNotNull(
                data.stats?.let {
                    RecapPage.Overview(it, scored.size, ChronoUnit.DAYS.between(first, lastDay).toInt() + 1, scored.map { day -> day.score }, Streak.longest(scored), quotes(it, data))
                },
                MonthsRecap.of(scored)?.let { RecapPage.Months(it, scored.size) },
                rhythm(source, scored),
                categories(byCategory),
                portraits(links, insights, source.categories),
                tags(links, scored, insights.effects),
                places(scored, cities),
                memorables(source, data, photos),
                photos(links),
            )
            return YearRecap(year, lastDay, ongoing = source.today.year == year, pages, data.days, data, photos.groupBy { it.date }, writings(source, data, first, lastDay), RecapMaterial(links.tags.associateWith { links.days.getValue(it.id) }, cities, byCategory, links.photos))
        }

        private fun writings(source: YearSource, data: YearData, first: LocalDate, lastDay: LocalDate): List<Writing> {
            val periods = source.periods.filter { it.period.start <= lastDay }.map { record ->
                record.period.let { writing("periode-${it.id}", it.text, it.start, it.end, null, record.value, record.tags) }
            }
            val days = source.records.filter { it.day.date in first..lastDay }.flatMap { record ->
                val date = record.day.date
                val moments = record.moments.sortedWith(compareBy({ it.moment.afterMidnight }, { it.moment.time }))
                moments.map { writing("moment-${it.moment.id}", it.moment.reason, date, date, it.moment.time, it.value, it.tags) } +
                    writing("jour-$date", record.day.reason, date, date, null, data.days[date]?.score, record.tags)
            }
            return (periods + days).filterNotNull().sortedBy { it.from }
        }

        private fun writing(id: String, text: String?, from: LocalDate, to: LocalDate, time: LocalTime?, score: Int?, tags: List<TagEntity>): Writing? =
            text?.trim()?.takeIf { it.isNotEmpty() }?.let { Writing(id, it, from, to, time, score, tags) }

        private fun quotes(stats: YearStats, data: YearData): List<Quote> {
            fun said(extreme: Extreme, title: String): Quote? = extreme.dates.firstNotNullOfOrNull { date ->
                data.days[date]?.reason?.takeIf { it.isNotBlank() }?.let { Quote("$title, le ${French.day(date)} : ${Score.format(extreme.score)}", it) }
            }
            if (stats.highest.score == stats.lowest.score) return listOfNotNull(said(stats.highest, "Une journée"))
            return listOfNotNull(said(stats.highest, "La meilleure"), said(stats.lowest, "La plus dure"))
        }

        private fun rhythm(source: YearSource, scored: List<ScoredDay>): RecapPage? {
            // Une période donne la même note à tous ses jours : elle ne dit rien d'un jour de la semaine.
            val own = scored.filterNot { it.fromPeriod }
            val moments = source.records.filter { it.day.date <= source.today }.flatMap { record ->
                record.moments.mapNotNull { moment -> moment.value?.let { DayPart.of(moment.moment.time.hour, moment.moment.afterMidnight) to it } }
                    .groupBy({ it.first }, { it.second }).map { (part, values) -> part to ScoredDay(record.day.date, checkNotNull(DayRules.mean(values))) }
            }
            val page = RecapPage.Rhythm(
                SlicesRecap.of(own.map { it.date.dayOfWeek to it }),
                SlicesRecap.of(moments),
                Streak.longest(scored),
                Streak.longestOf(scored.map { it.date }, RATED_STREAK),
                source.periods.filter { it.value != null && it.period.start <= source.today }.sortedByDescending { ChronoUnit.DAYS.between(it.period.start, it.period.end) },
            )
            return page.takeIf { it != RecapPage.Rhythm() }
        }

        private fun categories(byCategory: Map<CriterionEntity, List<ScoredDay>>): RecapPage? = byCategory.mapNotNull { (category, days) ->
            Evolution.of(days)?.let { category to it }
        }.takeIf { it.isNotEmpty() }?.let { shown -> RecapPage.Categories(shown, byCategory.mapKeys { it.key.id }) }

        private fun portraits(links: TagLinks, insights: TagInsights, categories: List<CriterionEntity>): RecapPage? {
            val tags = links.tags.associateBy { it.id }
            val names = categories.associateBy { it.id }
            val effects = insights.effects.groupBy { it.gap.tag }
            val shifts = insights.shifts.associateBy { it.tag }
            val portraits = insights.uses.map { use ->
                TagPortrait(
                    tags.getValue(use.tag),
                    use.dates,
                    use.months,
                    shifts[use.tag],
                    effects[use.tag].orEmpty().sortedBy { it.category != null }.map { NamedEffect(it.category?.let(names::getValue), it.gap, it.solid) },
                    insights.pairs.mapNotNull { pair ->
                        when (use.tag) {
                            pair.first -> tags.getValue(pair.second) to pair.dates
                            pair.second -> tags.getValue(pair.first) to pair.dates
                            else -> null
                        }
                    },
                    links.photosOf(use.tag),
                )
            }
            if (portraits.isEmpty()) return null
            return RecapPage.TagPortraits(portraits, insights.pairs.map { it.named(tags) }, insights.best, insights.worst)
        }

        private fun TagPair.named(tags: Map<Long, TagEntity>) = NamedPair(tags.getValue(first), tags.getValue(second), dates)

        private fun tags(links: TagLinks, scored: List<ScoredDay>, effects: List<TagEffect>): RecapPage? {
            val byId = links.tags.associateBy { it.id }
            val solid = effects.filter { it.category == null && it.solid }.map { it.gap.tag }.toSet()
            val recap = TagsRecap.of(scored, links.days.filterKeys { it in solid }) ?: return null
            fun List<TagGap>.named() = map { byId.getValue(it.tag) to it }
            return RecapPage.Tags(recap.better.named(), recap.worse.named())
        }

        internal fun places(scored: List<ScoredDay>, cities: Map<String, Set<LocalDate>>): RecapPage? {
            val shown = cities.mapNotNull { (city, dates) ->
                val there = scored.filter { it.date in dates }
                if (there.size < RecapRules.SLICE_DAYS) null else Slice(city, checkNotNull(DayRules.mean(there.map { it.score })), there.map { it.date })
            }
            // Une seule ville n'apprend rien : c'est chez soi.
            return if (shown.size < 2) null else RecapPage.Places(shown.sortedByDescending { it.days })
        }

        private fun memorables(source: YearSource, data: YearData, photos: List<PhotoEntity>): RecapPage? {
            val ofDay = photos.groupBy { it.date }
            return memorables(data.days.values.toList(), source.periods.filter { it.period.start <= source.today }, source.thresholds)
                .sorted(MemorableSort.OLDEST)
                .map { item ->
                    MemorableItem(
                        item,
                        when (item) {
                            is MemorableDay -> ofDay[item.date].orEmpty()
                            is MemorableMoment -> ofDay[item.date].orEmpty().filter { it.momentId == item.record.moment.id }
                            is MemorablePeriod -> item.record.photos.sortedBy { it.id }
                        },
                    )
                }
                .takeIf { it.isNotEmpty() }?.let(RecapPage::Memorables)
        }

        private fun photos(links: TagLinks): RecapPage? {
            val all = links.photos
            if (all.size < FEWEST_PHOTOS) return null
            val albums = links.tags.map { it to links.photosOf(it.id) }.filter { it.second.size >= FEWEST_PHOTOS }
                .map { (tag, photos) -> TagAlbum(tag, photos.spread(PHOTOS), photos.size) }.sortedByDescending { it.total }
            return RecapPage.Photos(all.spread(PHOTOS), all.size, albums)
        }
    }
}
