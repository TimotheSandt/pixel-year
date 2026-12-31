package fr.timothesandt.pixelyear.ui.memorable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableFilter
import fr.timothesandt.pixelyear.data.daySummaries
import fr.timothesandt.pixelyear.data.memorableDays
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class MemorableViewModel(app: PixelYearApplication) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val days: StateFlow<List<MemorableDay>?> =
        combine(
            app.database.journalDao().observeAllRecords(),
            app.database.periodDao().observeAll(),
            app.settings.settings,
        ) { days, periods, settings ->
            memorableDays(daySummaries(days, periods, to = app.now().toLocalDate()), settings.thresholds)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

/** L'onglet Mémorables. [onOpen] reçoit le jour et s'il est déjà noté. */
@Composable
fun MemorableScreen(today: LocalDate, onOpen: (date: LocalDate, rated: Boolean) -> Unit, onSettings: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model: MemorableViewModel = viewModel(factory = viewModelFactory { initializer { MemorableViewModel(app) } })
    val loaded by model.days.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(MemorableFilter.ALL) }
    val all = loaded ?: return
    val shown = all.filter(filter::accepts)

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.memorable_title),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
                IconButton(onClick = onSettings) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title))
                }
            }
        }
        item {
            val label = stringResource(R.string.memorable_filter)
            FlowRow(
                Modifier
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)
                    .selectableGroup()
                    .semantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MemorableFilter.entries.forEach { Chip(stringResource(it.label), it == filter) { filter = it } }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    stringResource(if (all.isEmpty()) R.string.memorable_empty else R.string.memorable_empty_filter),
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    color = PixelYearTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(shown, key = { it.day.date.toString() }) { memorable ->
            MemorableRow(memorable, today) { onOpen(memorable.day.date, memorable.day.score != null) }
        }
    }
}

private val MemorableFilter.label: Int
    get() = when (this) {
        MemorableFilter.ALL -> R.string.memorable_all
        MemorableFilter.HIGH -> R.string.memorable_high
        MemorableFilter.LOW -> R.string.memorable_low
        MemorableFilter.MANUAL -> R.string.memorable_manual
    }

@Composable
private fun MemorableRow(memorable: MemorableDay, today: LocalDate, onOpen: () -> Unit) {
    val day = memorable.day
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScoreTile(day.score, 68.dp, 44.dp)
        Column(Modifier.weight(1f)) {
            val date = if (day.date.year == today.year) day.date.dayAndMonth() else "${day.date.dayAndMonth()} ${day.date.year}"
            Text(
                "$date · ${why(memorable)}",
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                day.reason ?: day.score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** « Record de l'année », « Note extrême, ajouté par toi »… */
@Composable
private fun why(memorable: MemorableDay): String {
    val automatic = when {
        memorable.record == YearRecord.HIGHEST -> stringResource(R.string.memorable_highest)
        memorable.record == YearRecord.LOWEST -> stringResource(R.string.memorable_lowest)
        memorable.reasons.any { it != MemorableReason.MANUAL } -> stringResource(R.string.memorable_extreme)
        else -> null
    }
    val byYou = stringResource(R.string.memorable_by_you).takeIf { MemorableReason.MANUAL in memorable.reasons }
    val estimated = stringResource(R.string.estimated).takeIf { memorable.day.estimated && memorable.day.score != null }
    val period = stringResource(R.string.period_from).takeIf { memorable.day.periods.isNotEmpty() }
    return listOfNotNull(automatic, byYou, estimated, period).joinToString().replaceFirstChar { it.uppercase() }
}
