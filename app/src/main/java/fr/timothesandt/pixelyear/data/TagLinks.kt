package fr.timothesandt.pixelyear.data

import java.time.LocalDate

/**
 * Seul endroit où le récap apprend quels jours et quelles photos portent un tag. Un nouveau porteur de tags (photo,
 * texte, moment) se branche ici et dans [YearSource.daysTagged], sans toucher aux calculs ni aux écrans.
 */
class TagLinks(private val source: YearSource, photos: List<PhotoEntity>, private val data: YearData) {
    private val first = LocalDate.of(source.year, 1, 1)
    private val ofDays = photos.map { DatedPhoto(it, it.date, rated = data.hasNotes(it.date)) }
    private val ofPeriods = source.periods.associateWith { period ->
        period.photos.sortedBy { it.id }.map { DatedPhoto(it, maxOf(period.period.start, first), period = period) }
    }

    /** Toutes les photos de l'année, taguées ou non, dans l'ordre. */
    val photos: List<DatedPhoto> = (ofDays + ofPeriods.values.flatten()).sortedBy { it.date }

    val tags: List<TagEntity> = source.tags

    /** Les jours de l'année qui portent chaque tag. */
    val days: Map<Long, Set<LocalDate>> = tags.associate { it.id to source.daysTagged(it.id) }

    /** Les photos des journées de ce tag, et celles des périodes qui le portent. */
    fun photosOf(tagId: Long): List<DatedPhoto> {
        val dates = days[tagId].orEmpty()
        return (ofDays.filter { it.date in dates } + ofPeriods.filterKeys { it.hasTag(tagId) }.values.flatten()).sortedBy { it.date }
    }
}
