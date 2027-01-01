package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Trace
import java.time.LocalDate
import java.time.ZoneId

/** Une photo ou une vidéo de la carte, et sa place parmi celles de sa journée ou de sa [period], pour l'ouvrir. */
data class MapMedia(val photo: StoredPhoto, val index: Int, val date: LocalDate?, val period: PeriodRecord? = null)

/** Tout ce que la carte peut montrer. */
class MapContent(
    val traces: List<Trace>,
    /** La valeur de chaque journée notée. */
    val values: Map<LocalDate, Int>,
    val records: Map<LocalDate, DayRecord>,
    val media: Map<String, MapMedia>,
    /** Les endroits que la personne a nommés : chacun fait un seul point. */
    val names: Map<Place, String> = emptyMap(),
) {
    /** Années où il y a quelque chose, de la plus récente à la plus ancienne. */
    val years: List<Int> = traces.flatMap { it.years }.distinct().sortedDescending()

    fun tracesOf(year: Int?): List<Trace> = if (year == null) traces else traces.filter { year in it.years }
}

/**
 * Les lieux des journées, des moments, des photos et des vidéos. Une photo place sa journée là où elle a été prise,
 * même si la note a été donnée ailleurs. [infos] : ce que disent les photos de périodes, qui n'appartiennent à aucun jour.
 */
fun mapContent(
    records: List<DayRecord>,
    periods: List<PeriodRecord>,
    photos: List<PhotoEntity>,
    places: List<MediaPlaceEntity>,
    infos: Map<String, MediaInfo>,
    dayEnd: DayEnd,
    today: LocalDate,
    zone: ZoneId,
    names: List<PlaceNameEntity> = emptyList(),
): MapContent {
    val known = places.associate { it.file to Place.of(it.latitude, it.longitude) }
    val lived = records.filter { it.day.date <= today }
    val media = photos.groupBy { it.date }.flatMap { (date, ofDay) ->
        ofDay.sortedBy { it.id }.mapIndexed { index, photo -> MapMedia(photo, index, date) }
    } + periods.flatMap { period ->
        period.photos.sortedBy { it.id }.mapIndexed { index, photo ->
            val taken = infos[photo.file]?.shownDate(zone)?.first?.let(dayEnd::dayOf)
            MapMedia(photo, index, taken?.takeIf { it <= today }, period)
        }
    }
    val traces = lived.flatMap { record ->
        val date = record.day.date
        listOfNotNull(record.place?.let { noted -> noted.place?.let { Trace(it, date, accuracy = noted.accuracy) } }) +
            record.moments.mapNotNull { moment ->
                val noted = moment.place ?: return@mapNotNull null
                noted.place?.let { Trace(it, date, moment.value, moment.moment.id, accuracy = noted.accuracy) }
            }
    } + media.mapNotNull { item ->
        val place = known[item.photo.file] ?: return@mapNotNull null
        val years = item.date?.let { it.year..it.year } ?: item.period?.period?.let { it.start.year..it.end.year } ?: IntRange.EMPTY
        Trace(place, item.date, file = item.photo.file, years = years)
    }
    return MapContent(
        traces = traces,
        values = daySummaries(records, periods, to = today).mapNotNull { day -> day.score?.let { day.date to it } }.toMap(),
        records = lived.associateBy { it.day.date },
        media = media.associateBy { it.photo.file },
        names = names.associate { Place(it.latitude, it.longitude) to it.name },
    )
}
