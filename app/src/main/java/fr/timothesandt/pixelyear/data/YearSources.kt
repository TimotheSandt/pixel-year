package fr.timothesandt.pixelyear.data

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** L'année [year] telle qu'elle est dans la base, et à chaque changement. Pour un écran comme pour un récap fait tout seul. */
fun yearSources(
    year: Int,
    journal: JournalDao,
    criteria: CriterionDao,
    periods: PeriodDao,
    settings: Flow<AppSettings>,
    mediaTags: Flow<List<MediaTagEntity>>,
    dayTags: Flow<List<DayTagEntity>>,
    periodPhotos: Flow<List<MediaInfoEntity>>,
    today: () -> LocalDate,
): Flow<YearSource> = combine(
    journal.observeRecords(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)),
    journal.observeFirstDay(),
    criteria.observeAll(),
    settings,
    periods.observeAll(),
) { records, first, all, current, allPeriods ->
    YearSource(year, records, current.thresholds, first?.year, all, allPeriods, today())
}.let { sources ->
    combine(sources, mediaTags, dayTags, periodPhotos, settings) { source, tags, own, infos, current ->
        val zone = ZoneId.systemDefault()
        val days = infos.mapNotNull { info -> decodeInfo(info.fields)?.shownDate(zone)?.first?.let { info.file to current.dayEnd.dayOf(it) } }
        source.copy(mediaTags = tags, periodPhotoDays = days.toMap(), dayTags = own)
    }
}
