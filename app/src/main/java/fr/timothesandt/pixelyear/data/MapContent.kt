package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Trace
import fr.timothesandt.pixelyear.domain.ZoneEntry
import fr.timothesandt.pixelyear.domain.ZoneKind
import fr.timothesandt.pixelyear.domain.ZoneRules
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
    val periods: Map<Long, PeriodRecord> = emptyMap(),
    private val memorableDays: Set<LocalDate> = emptySet(),
    /** Tout ce qui a un lieu, du plus récent au plus ancien. */
    val entries: List<ZoneEntry> = emptyList(),
) {
    val moments: Map<Long, MomentRecord> = records.values.flatMap { it.moments }.associateBy { it.moment.id }

    /** Un jour, un moment ou une période à retenir est-il passé par là ? */
    fun isMemorable(trace: Trace): Boolean = trace.date in memorableDays ||
        trace.momentId?.let { moments[it] }?.isMemorable() == true ||
        periods.values.any { it.period.manuallyMemorable && (trace.date?.let(it::contains) == true || media[trace.file]?.period?.period?.id == it.period.id) }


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
    thresholds: MemorableThresholds = MemorableThresholds(),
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
    val summaries = daySummaries(records, periods, to = today)
    val memorable = memorableDays(summaries, thresholds).mapTo(HashSet()) { it.date }
    return MapContent(
        traces = traces,
        values = summaries.mapNotNull { day -> day.score?.let { day.date to it } }.toMap(),
        records = lived.associateBy { it.day.date },
        media = media.associateBy { it.photo.file },
        names = names.associate { Place(it.latitude, it.longitude) to it.name },
        periods = periods.associateBy { it.period.id },
        memorableDays = memorable,
        entries = entriesOf(traces, lived.associateBy { it.day.date }, periods, memorable),
    )
}

/** Une période est partout où sont ses photos, et où la personne était pendant ses jours. */
private fun entriesOf(traces: List<Trace>, records: Map<LocalDate, DayRecord>, periods: List<PeriodRecord>, memorable: Set<LocalDate>): List<ZoneEntry> {
    fun places(from: List<Trace>) = from.map { it.place }.distinct()
    val byDay = traces.filter { it.date != null }.groupBy { checkNotNull(it.date) }
    val byFile = traces.filter { it.file != null }.associateBy { checkNotNull(it.file) }
    val days = byDay.map { (date, here) ->
        ZoneEntry(ZoneKind.DAY, "$date", date, places(here), date.year..date.year, memorable = date in memorable, text = records[date]?.day?.reason)
    }
    val moments = traces.filter { it.momentId != null }.map { trace ->
        val date = checkNotNull(trace.date)
        val record = records.getValue(date).moments.first { it.moment.id == trace.momentId }
        val minute = record.moment.time.toSecondOfDay() / 60 + if (record.moment.afterMidnight) 24 * 60 else 0
        ZoneEntry(ZoneKind.MOMENT, "${trace.momentId}", date, listOf(trace.place), date.year..date.year, minute, record.isMemorable(), record.moment.reason)
    }
    val spans = periods.mapNotNull { record ->
        val period = record.period
        val here = places(record.photos.mapNotNull { byFile[it.file] } + byDay.filterKeys { it in record }.values.flatten())
        if (here.isEmpty()) null else ZoneEntry(ZoneKind.PERIOD, "${period.id}", period.end, here, period.start.year..period.end.year, memorable = period.manuallyMemorable, text = period.text)
    }
    val files = byFile.map { (file, trace) -> ZoneEntry(ZoneKind.MEDIA, file, trace.date, listOf(trace.place), trace.years) }
    return ZoneRules.sorted(days + moments + spans + files)
}
