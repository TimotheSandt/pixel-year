package fr.timothesandt.pixelyear.ui.year

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AppSettings
import fr.timothesandt.pixelyear.data.CriterionDao
import fr.timothesandt.pixelyear.data.DayTagEntity
import fr.timothesandt.pixelyear.data.JournalDao
import fr.timothesandt.pixelyear.data.MediaInfoEntity
import fr.timothesandt.pixelyear.data.MediaTagEntity
import fr.timothesandt.pixelyear.data.PeriodDao
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.data.decodeInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

class YearViewModel(
    year: Int,
    journal: JournalDao,
    criteria: CriterionDao,
    private val periods: PeriodDao,
    settings: Flow<AppSettings>,
    mediaTags: Flow<List<MediaTagEntity>>,
    dayTags: Flow<List<DayTagEntity>>,
    periodPhotos: Flow<List<MediaInfoEntity>>,
    today: () -> LocalDate,
    private val onPeriodChanged: (PeriodEntity) -> Unit,
) : ViewModel() {
    fun setPeriodDays(id: Long, start: LocalDate, end: LocalDate) = edit(id) { periods.setDays(id, start, end) }

    fun setPeriodMemorable(id: Long, memorable: Boolean) = edit(id) { periods.setManuallyMemorable(id, memorable) }

    private fun edit(id: Long, change: suspend () -> Unit) {
        viewModelScope.launch {
            change()
            periods.find(id)?.let(onPeriodChanged)
        }
    }

    /** Nul tant que la base n'a pas répondu. */
    val source: StateFlow<YearSource?> = combine(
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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun yearViewModel(year: Int): YearViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        key = "year-$year",
        factory = viewModelFactory {
            initializer {
                YearViewModel(
                    year = year,
                    journal = app.database.journalDao(),
                    criteria = app.database.criterionDao(),
                    periods = app.database.periodDao(),
                    settings = app.settings.settings,
                    mediaTags = app.database.tagDao().observeMediaTags(),
                    dayTags = app.database.tagDao().observeDayTags(),
                    periodPhotos = app.database.mediaInfoDao().observeTaggedInPeriods(),
                    today = app::today,
                    onPeriodChanged = app::onPeriodChanged,
                )
            }
        },
    )
}
