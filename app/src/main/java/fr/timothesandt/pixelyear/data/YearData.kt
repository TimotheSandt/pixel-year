package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.YearStats
import java.time.LocalDate

/** Une année telle qu'on la montre : par la note globale, ou par une seule catégorie. */
data class YearData(
    val year: Int,
    val days: Map<LocalDate, DaySummary>,
    val thresholds: MemorableThresholds,
    /** Année de la plus ancienne journée enregistrée, toutes années confondues. */
    val firstYear: Int?,
    /** Valeurs de la catégorie montrée ; nul pour la note globale. */
    val categoryValues: Map<LocalDate, CategoryValue>? = null,
    /** Premier jour montré de chaque période marquée d'une étoile : elle n'a qu'un repère. */
    val periodStars: Set<LocalDate> = emptySet(),
) {
    private val scored: List<ScoredDay> =
        categoryValues?.map { (date, value) -> ScoredDay(date, value.score, fromPeriod = value.periods.isNotEmpty()) } ?: days.values.toList().scored()

    /** Moyenne et extrêmes de ce qui est montré. */
    val stats: YearStats? = YearStats.of(year, scored)
    val ratedCount: Int = scored.size

    fun scoreOf(date: LocalDate): Int? =
        if (categoryValues != null) categoryValues[date]?.score else days[date]?.score

    /** La valeur montrée vient-elle d'une estimation, ou des moments pour une catégorie ? */
    fun isEstimated(date: LocalDate): Boolean = if (categoryValues != null) {
        categoryValues[date]?.fromMoments == true
    } else {
        days[date]?.run { score != null && estimated } == true
    }

    /** Les périodes dont [date] prend la couleur, pour ce qui est montré. */
    fun periodsOf(date: LocalDate): Set<Long> =
        (if (categoryValues != null) categoryValues[date]?.periods else days[date]?.periods).orEmpty()

    /** La journée a-t-elle quelque chose à relire, même si la catégorie montrée n'y est pas notée ? */
    fun hasNotes(date: LocalDate): Boolean = days[date]?.score != null

    /** Mémorable est une propriété de la journée : la catégorie montrée n'y change rien. */
    fun memorable(date: LocalDate): Set<MemorableReason> =
        days[date]?.let { it.memorableReasons(thresholds) }.orEmpty()

    /** Ce jour porte-t-il un repère dans les pixels ? */
    fun isMarked(date: LocalDate): Boolean = date in periodStars || memorable(date).isNotEmpty()

    companion object {
        fun of(year: Int, days: List<DaySummary>, thresholds: MemorableThresholds, firstYear: Int?) =
            YearData(year, days.associateBy { it.date }, thresholds, firstYear)
    }
}

/** Tout ce qu'il faut pour montrer une année sous n'importe quel angle. */
data class YearSource(
    val year: Int,
    val records: List<DayRecord>,
    val thresholds: MemorableThresholds,
    val firstYear: Int?,
    val allCategories: List<CriterionEntity>,
    /** Toutes les périodes, avec ou sans note. */
    val allPeriods: List<PeriodRecord> = emptyList(),
    /** Aucune journée n'est remplie après ce jour. */
    val today: LocalDate = LocalDate.MAX,
    /** Les tags des photos et vidéos, toutes années confondues : voir [filesTagged]. */
    val mediaTags: List<MediaTagEntity> = emptyList(),
    /** Jour où a été prise une photo de période, quand on le connaît. */
    val periodPhotoDays: Map<String, LocalDate> = emptyMap(),
    /** Les tags posés sur les journées elles-mêmes : voir [isTaggedItself]. */
    val dayTags: List<DayTagEntity> = emptyList(),
) {
    private val own: Set<Pair<LocalDate, Long>> = (
        dayTags.map { it.date to it.tagId } + records.flatMap { record -> record.moments.flatMap { moment -> moment.tags.map { record.day.date to it.id } } }
    ).toSet()
    private val files: Map<Long, Set<String>> = mediaTags.groupBy({ it.tagId }, { it.file }).mapValues { it.value.toSet() }

    /** Catégories à proposer : les actives, et les archivées notées cette année-là. */
    val categories: List<CriterionEntity> = run {
        val used = records.flatMap { record ->
            record.scores.map { it.criterionId } + record.moments.flatMap { moment -> moment.scores.map { it.criterionId } }
        }.toSet() + allPeriods.filter { it.period.start.year <= year && it.period.end.year >= year }
            .flatMap { period -> period.scores.map { it.criterionId } }
        allCategories.filter { !it.archived || it.id in used }
    }

    /** Celles qui touchent cette année, dans l'ordre. */
    val periods: List<PeriodRecord> = allPeriods.filter { it.period.start.year <= year && it.period.end.year >= year }

    /** Les tags posés cette année, sur une journée, un moment, une photo de journée ou une période. */
    val tags: List<TagEntity> =
        (records.flatMap { it.tags } + periods.flatMap { it.tags + it.mediaTags.filter { tag -> daysOfPhotos(it, tag.id).isNotEmpty() } }).distinctBy { it.id }.sortedBy { it.key }

    /** LE point d'entrée « quelles photos pour quel tag » : noms de fichiers, à croiser avec les photos qu'on montre. */
    fun filesTagged(tagId: Long): Set<String> = files[tagId].orEmpty()

    /** LE point d'entrée « quels jours pour quel tag » : par eux-mêmes, un moment, une photo ou une période qui les couvre. */
    fun daysTagged(tagId: Long): Set<LocalDate> {
        val last = minOf(today, LocalDate.of(year, 12, 31))
        val fromPeriods = periods.filter { it.hasTag(tagId) }.flatMap { (period) ->
            generateSequence(maxOf(period.start, LocalDate.of(year, 1, 1))) { it.plusDays(1) }.takeWhile { it <= minOf(period.end, last) }
        }
        return records.filter { it.hasTag(tagId) }.map { it.day.date }.toSet() + fromPeriods + periods.flatMap { daysOfPhotos(it, tagId) }
    }

    /** Par elle-même, un de ses moments ou une période, et pas seulement par une photo. */
    fun isTaggedItself(date: LocalDate, tagId: Long): Boolean = (date to tagId) in own || periods.any { date in it && it.hasTag(tagId) }

    /** Une photo de période ne compte que pour le jour où elle a été prise, et pour aucun si on ne le sait pas. */
    private fun daysOfPhotos(period: PeriodRecord, tagId: Long): List<LocalDate> = period.photos.filter { it.file in filesTagged(tagId) }
        .mapNotNull { periodPhotoDays[it.file] }.filter { it.year == year && it <= today && it in period }

    /** [categoryId] nul : la note globale, estimée quand elle manque. */
    fun data(categoryId: Long?): YearData {
        val first = LocalDate.of(year, 1, 1)
        val last = minOf(today, LocalDate.of(year, 12, 31))
        val days = completedDays(records, periods, first, last)
        val general = YearData.of(
            year,
            days.map { it.summary() },
            thresholds,
            listOfNotNull(firstYear, allPeriods.minOfOrNull { it.period.start.year }).minOrNull(),
        ).copy(
            periodStars = periods.filter { it.period.manuallyMemorable }
                .map { maxOf(it.period.start, first) }.filter { it <= last }.toSet(),
        )
        if (categoryId == null) return general
        return general.copy(
            categoryValues = days.mapNotNull { day ->
                day.categoryValue(categoryId)?.let { day.record.day.date to it }
            }.toMap(),
        )
    }
}

fun List<DaySummary>.scored(): List<ScoredDay> =
    mapNotNull { day -> day.score?.let { ScoredDay(day.date, it, fromPeriod = day.periods.isNotEmpty()) } }
