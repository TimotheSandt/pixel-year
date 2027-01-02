package fr.timothesandt.pixelyear.ui.memorable

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableFilter
import fr.timothesandt.pixelyear.data.MemorableKind
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.MemorableSort
import fr.timothesandt.pixelyear.data.daySummaries
import fr.timothesandt.pixelyear.data.memorables
import fr.timothesandt.pixelyear.data.sorted
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class MemorableViewModel(app: PixelYearApplication) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val memorables: StateFlow<List<Memorable>?> =
        combine(
            app.database.journalDao().observeAllRecords(),
            app.database.periodDao().observeAll(),
            app.settings.settings,
        ) { days, periods, settings ->
            val today = app.today()
            memorables(daySummaries(days, periods, to = today), periods.filter { it.period.start <= today }, settings.thresholds)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

/** L'onglet Mémorables. [onOpen] reçoit le jour et s'il est déjà noté, [onOpenPeriod] l'identifiant d'une période. */
@Composable
fun MemorableScreen(
    today: LocalDate,
    onOpen: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenMoment: (LocalDate, Long) -> Unit,
    onOpenPeriod: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model: MemorableViewModel = viewModel(factory = viewModelFactory { initializer { MemorableViewModel(app) } })
    val loaded by model.memorables.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(MemorableKind.ALL) }
    var filter by rememberSaveable { mutableStateOf(MemorableFilter.ALL) }
    val sort by app.settings.memorableSort.collectAsStateWithLifecycle()
    val all = loaded ?: return
    val shown = remember(all, kind, filter, sort) { all.filter { kind.accepts(it) && filter.accepts(it) }.sorted(sort) }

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
                MemorableKind.entries.forEach { Chip(stringResource(it.label), it == kind) { kind = it } }
            }
        }
        if (all.isNotEmpty()) {
            item {
                FlowRow(Modifier.padding(start = 8.dp)) {
                    MenuChoice(R.string.memorable_why, MemorableFilter.entries, filter, MemorableFilter::label) { filter = it }
                    MenuChoice(R.string.memorable_sort, MemorableSort.entries, sort, MemorableSort::label, app.settings::saveMemorableSort)
                }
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
        items(shown, key = ::keyOf) { memorable ->
            when (memorable) {
                is MemorableDay -> MemorableRow(memorable, today) { onOpen(memorable.date, memorable.score != null) }
                is MemorableMoment -> MemorableRow(memorable, today) { onOpenMoment(memorable.date, memorable.record.moment.id) }
                is MemorablePeriod -> MemorableRow(memorable, today) { onOpenPeriod(memorable.record.period.id) }
            }
        }
    }
}

private fun keyOf(memorable: Memorable): String = when (memorable) {
    is MemorableDay -> "${memorable.date}"
    is MemorableMoment -> "moment-${memorable.record.moment.id}"
    is MemorablePeriod -> "period-${memorable.record.period.id}"
}

/** « Trier : Plus récents », avec les autres choix dans un petit menu. */
@Composable
private fun <T> MenuChoice(@StringRes title: Int, choices: List<T>, chosen: T, label: (T) -> Int, onChoose: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(stringResource(title, stringResource(label(chosen)))) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            choices.forEach {
                DropdownMenuItem(
                    text = { Text(stringResource(label(it)), fontWeight = if (it == chosen) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        onChoose(it)
                        open = false
                    },
                    modifier = Modifier.semantics { selected = it == chosen },
                )
            }
        }
    }
}

private val MemorableKind.label: Int
    get() = when (this) {
        MemorableKind.ALL -> R.string.memorable_all
        MemorableKind.DAYS -> R.string.memorable_days
        MemorableKind.MOMENTS -> R.string.memorable_moments
        MemorableKind.PERIODS -> R.string.memorable_periods
    }

private val MemorableSort.label: Int
    get() = when (this) {
        MemorableSort.NEWEST -> R.string.memorable_newest
        MemorableSort.OLDEST -> R.string.memorable_oldest
        MemorableSort.BEST -> R.string.memorable_best
        MemorableSort.WORST -> R.string.memorable_worst
    }

private val MemorableFilter.label: Int
    get() = when (this) {
        MemorableFilter.ALL -> R.string.memorable_any_reason
        MemorableFilter.HIGH -> R.string.memorable_high
        MemorableFilter.LOW -> R.string.memorable_low
        MemorableFilter.MANUAL -> R.string.memorable_manual
    }

@Composable
private fun MemorableRow(memorable: Memorable, today: LocalDate, onOpen: () -> Unit) {
    val (heading, text) = when (memorable) {
        is MemorableDay -> {
            val day = memorable.day.date
            val date = if (day.year == today.year) day.dayAndMonth() else "${day.dayAndMonth()} ${day.year}"
            "$date · ${why(memorable)}" to (memorable.day.reason ?: memorable.score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated))
        }
        is MemorableMoment -> {
            val moment = memorable.record.moment
            val date = if (moment.date.year == today.year) moment.date.dayAndMonth() else "${moment.date.dayAndMonth()} ${moment.date.year}"
            stringResource(R.string.memorable_moment_of, moment.time.label(), date) to (moment.reason ?: memorable.score?.let { moodWord(it) }.orEmpty())
        }
        is MemorablePeriod -> {
            val period = memorable.record.period
            val dates = rangeLabel(period.start, period.end, today.year)
            "$dates · ${stringResource(R.string.period_of_day)}" to (period.text ?: memorable.score?.let { moodWord(it) } ?: stringResource(R.string.period_photos))
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScoreTile(memorable.score, 68.dp, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(heading, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
            Text(text, style = MaterialTheme.typography.bodyMedium)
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
