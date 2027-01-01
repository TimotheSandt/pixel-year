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

    /**
     * Les photos qui portent ce tag, et toutes celles des journées et des périodes qui le portent autrement. Une journée qui ne
     * l'a que par une de ses photos ne montre que celle-là.
     */
    fun photosOf(tagId: Long): List<DatedPhoto> {
        val files = source.filesTagged(tagId)
        val throughPhotos = ofDays.filter { it.photo.file in files }.map { it.date }.toSet()
        val dates = days[tagId].orEmpty().filter { it !in throughPhotos || source.isTaggedItself(it, tagId) }.toSet()
        val periods = ofPeriods.flatMap { (period, photos) -> if (period.hasTag(tagId)) photos else photos.filter { it.photo.file in files } }
        return (ofDays.filter { it.date in dates || it.photo.file in files } + periods).sortedBy { it.date }
    }
}
