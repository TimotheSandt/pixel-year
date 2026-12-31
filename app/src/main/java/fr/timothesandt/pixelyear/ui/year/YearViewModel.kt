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
import fr.timothesandt.pixelyear.data.JournalDao
import fr.timothesandt.pixelyear.data.PeriodDao
import fr.timothesandt.pixelyear.data.YearSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class YearViewModel(
    year: Int,
    journal: JournalDao,
    criteria: CriterionDao,
    periods: PeriodDao,
    settings: Flow<AppSettings>,
    today: () -> LocalDate,
) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val source: StateFlow<YearSource?> = combine(
        journal.observeRecords(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)),
        journal.observeFirstDay(),
        criteria.observeAll(),
        settings,
        periods.observeAll(),
    ) { records, first, all, current, allPeriods ->
        YearSource(year, records, current.thresholds, first?.year, all, allPeriods, today())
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
                    today = { app.now().toLocalDate() },
                )
            }
        },
    )
}
