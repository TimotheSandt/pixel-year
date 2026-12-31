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
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.JournalDao
import fr.timothesandt.pixelyear.domain.ClosedDay
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.memorableReasons
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/** Une année telle qu'on la montre. */
data class YearData(
    val year: Int,
    val days: Map<LocalDate, DayEntity>,
    val stats: YearStats?,
    val thresholds: MemorableThresholds,
    /** Année de la plus ancienne journée enregistrée, toutes années confondues. */
    val firstYear: Int?,
) {
    val ratedCount: Int = days.values.count { it.globalScore != null }

    fun scoreOf(date: LocalDate): Int? = days[date]?.globalScore

    fun memorable(date: LocalDate): Set<MemorableReason> =
        days[date]?.let { memorableReasons(it.globalScore, it.manuallyMemorable, thresholds) }.orEmpty()

    companion object {
        fun of(year: Int, days: List<DayEntity>, thresholds: MemorableThresholds, firstYear: Int?) = YearData(
            year = year,
            days = days.associateBy { it.date },
            stats = YearStats.of(year, days.closed()),
            thresholds = thresholds,
            firstYear = firstYear,
        )
    }
}

fun List<DayEntity>.closed(): List<ClosedDay> =
    mapNotNull { day -> day.globalScore?.let { ClosedDay(day.date, it) } }

class YearViewModel(year: Int, journal: JournalDao, settings: Flow<AppSettings>) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val data: StateFlow<YearData?> = combine(
        journal.observeDays(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)),
        journal.observeFirstDay(),
        settings,
    ) { days, first, current -> YearData.of(year, days, current.thresholds, first?.year) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun yearViewModel(year: Int): YearViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        key = "year-$year",
        factory = viewModelFactory {
            initializer { YearViewModel(year, app.database.journalDao(), app.settings.settings) }
        },
    )
}
