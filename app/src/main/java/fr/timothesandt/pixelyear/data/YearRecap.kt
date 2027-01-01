package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.Evolution
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MonthsRecap
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.TagsRecap
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.spread
import java.time.LocalDate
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
    data class Categories(val evolutions: List<Pair<CriterionEntity, Evolution>>) : RecapPage
    data class Tags(val better: List<Pair<TagEntity, TagGap>>, val worse: List<Pair<TagEntity, TagGap>>) : RecapPage
    data class Memorables(val items: List<MemorableItem>) : RecapPage
    data class Photos(val photos: List<DatedPhoto>, val total: Int) : RecapPage
}

data class MemorableItem(val memorable: Memorable, val photos: List<StoredPhoto>)

/** [date] : celle de la journée, ou le premier jour de la période dans l'année. [rated] : la journée a une note à relire. */
data class DatedPhoto(val photo: StoredPhoto, val date: LocalDate, val rated: Boolean = false, val period: PeriodRecord? = null)

/** L'année racontée avec les mêmes calculs que l'écran Année. [ongoing] : elle n'est pas finie, le 31 décembre compris. */
data class YearRecap(val year: Int, val lastDay: LocalDate, val ongoing: Boolean, val pages: List<RecapPage>) {
    companion object {
        /** Assez pour remplir un écran sans tout montrer. */
        const val PHOTOS = 12
        const val FEWEST_PHOTOS = 3

        /** [photos] : celles des journées de l'année, dans l'ordre. */
        fun of(source: YearSource, photos: List<PhotoEntity>): YearRecap {
            val year = source.year
            val first = LocalDate.of(year, 1, 1)
            val lastDay = minOf(source.today, LocalDate.of(year, 12, 31))
            val data = source.data(null)
            val scored = data.days.values.toList().scored().sortedBy { it.date }
            val pages = listOfNotNull(
                data.stats?.let {
                    RecapPage.Overview(it, scored.size, ChronoUnit.DAYS.between(first, lastDay).toInt() + 1, scored.map { day -> day.score }, Streak.longest(scored), quotes(it, data))
                },
                MonthsRecap.of(scored)?.let { RecapPage.Months(it, scored.size) },
                categories(source),
                tags(source, scored),
                memorables(source, data, photos),
                photos(source, data, photos, first),
            )
            return YearRecap(year, lastDay, ongoing = source.today.year == year, pages)
        }

        private fun quotes(stats: YearStats, data: YearData): List<Quote> {
            fun said(extreme: Extreme, title: String): Quote? = extreme.dates.firstNotNullOfOrNull { date ->
                data.days[date]?.reason?.takeIf { it.isNotBlank() }?.let { Quote("$title, le ${French.day(date)} : ${Score.format(extreme.score)}", it) }
            }
            if (stats.highest.score == stats.lowest.score) return listOfNotNull(said(stats.highest, "Une journée"))
            return listOfNotNull(said(stats.highest, "La meilleure"), said(stats.lowest, "La plus dure"))
        }

        private fun categories(source: YearSource): RecapPage? = source.categories.mapNotNull { category ->
            val days = source.data(category.id).categoryValues.orEmpty().map { (date, value) -> ScoredDay(date, value.score) }
            Evolution.of(days)?.let { category to it }
        }.takeIf { it.isNotEmpty() }?.let(RecapPage::Categories)

        private fun tags(source: YearSource, scored: List<ScoredDay>): RecapPage? {
            val byId = source.tags.associateBy { it.id }
            val recap = TagsRecap.of(scored, byId.keys.associateWith(source::daysTagged)) ?: return null
            fun List<TagGap>.named() = map { byId.getValue(it.tag) to it }
            return RecapPage.Tags(recap.better.named(), recap.worse.named())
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

        private fun photos(source: YearSource, data: YearData, photos: List<PhotoEntity>, first: LocalDate): RecapPage? {
            val all = (photos.map { DatedPhoto(it, it.date, rated = data.hasNotes(it.date)) } +
                source.periods.flatMap { period -> period.photos.sortedBy { it.id }.map { DatedPhoto(it, maxOf(period.period.start, first), period = period) } })
                .sortedBy { it.date }
            return if (all.size < FEWEST_PHOTOS) null else RecapPage.Photos(all.spread(PHOTOS), all.size)
        }
    }
}
