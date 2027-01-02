package fr.timothesandt.pixelyear.ui.year

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.ui.recap.MonthButtons
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.domain.DaySelection
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearCalendar
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.day.MemorableButton
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.period.PeriodCard
import fr.timothesandt.pixelyear.ui.tag.TagToggle
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.Jersey10
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.LocalDate
import kotlin.math.roundToInt

/** Un tag à montrer seul dans les pixels de [year]. */
data class TagInYear(val id: Long, val year: Int)

/** Jours d'une période en cours de saisie, à changer sur les pixels. [onDone] reçoit nul si rien ne doit changer. */
class DaysToChange(val current: DaySelection, val onDone: (DaySelection?) -> Unit)

/**
 * L'onglet Année. [onOpen] reçoit le jour choisi et s'il est déjà noté.
 * [onOpenPeriod] ouvre une période existante, [onNewPeriod] en propose une sur les jours choisis.
 * [show] : période à montrer dans son année ; [onShown] confirme que c'est fait.
 * [change] : l'écran ne sert alors qu'à changer les jours d'une période en cours de saisie.
 */
@Composable
fun YearScreen(
    today: LocalDate,
    onOpen: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onNewPeriod: (start: LocalDate, end: LocalDate) -> Unit,
    onListPeriods: () -> Unit,
    onListTags: () -> Unit,
    onOpenTag: (Long) -> Unit,
    onOpenRecap: (RecapScope) -> Unit,
    onListRecaps: () -> Unit,
    onOpenMap: () -> Unit,
    show: Long? = null,
    onShown: () -> Unit = {},
    change: DaysToChange? = null,
    /** Tag à montrer dans une année ; [onShown] confirme aussi. */
    showTag: TagInYear? = null,
) {
    var year by rememberSaveable { mutableIntStateOf(minOf(change?.current?.end ?: today, today).year) }
    var followedYear by rememberSaveable { mutableIntStateOf(today.year) }
    var mode by rememberSaveable { mutableStateOf(YearMode.WEEKS) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // Au nouvel an, l'écran resté sur l'année en cours passe à la nouvelle.
    LaunchedEffect(today.year) {
        if (year == followedYear) year = today.year
        followedYear = today.year
    }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Avant le chargement : changer d'année ne doit rien en perdre.
    val scroll = rememberScrollState()
    var held by rememberSaveable { mutableStateOf(change?.current.toText()) }
    // La période déjà enregistrée dont on change les jours.
    var edited by rememberSaveable { mutableStateOf<Long?>(null) }
    var shown by rememberSaveable { mutableStateOf<Long?>(null) }
    var tagId by rememberSaveable { mutableStateOf<Long?>(null) }
    val model = yearViewModel(year)
    val loaded by model.source.collectAsStateWithLifecycle()
    val source = loaded ?: return
    // Une catégorie disparue, après un import par exemple, ramène à la note globale.
    val category = source.categories.find { it.id == categoryId }
    val data = remember(source, category?.id) { source.data(category?.id) }
    val lastDay = minOf(today, LocalDate.of(year, 12, 31))
    val tag = source.tags.find { it.id == tagId }.takeIf { change == null }
    val tagged = remember(source, tag?.id) { tag?.let { source.daysTagged(it.id) } }
    val selected = chosen?.let(LocalDate::parse)?.takeIf { it.year == year }
        // Sans choix : aujourd'hui, ou la dernière journée notée d'une année passée.
        ?: if (year == today.year) today else data.days.keys.maxOrNull()
    // Reste active quand on change d'année : une période peut être à cheval sur deux.
    val selection = held.takeIf { it.isNotEmpty() }?.map(LocalDate::parse)?.let { (fixed, moving) -> DaySelection(fixed, moving) }
    fun select(new: DaySelection?) {
        held = new.toText()
        if (new == null) edited = null else shown = null
    }
    fun cancel() = if (change != null) change.onDone(null) else select(null)
    BackHandler(enabled = change == null && (selection != null || shown != null)) {
        if (selection != null) select(null) else shown = null
    }
    val card = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(showTag) {
        if (showTag != null) {
            year = showTag.year
            tagId = showTag.id
            shown = null
            select(null)
            onShown()
        }
    }
    LaunchedEffect(show) {
        val period = source.allPeriods.find { it.period.id == show }?.period
        if (period != null) {
            select(null)
            val day = minOf(period.end, today)
            year = day.year
            chosen = day.toString()
            shown = period.id
        }
        if (show != null) onShown()
    }
    val selectedPeriods = source.periods.filter { selected != null && selected in it }
        // Celle qu'on a demandé à voir d'abord, puis la plus récente.
        .sortedWith(compareByDescending<PeriodRecord> { it.period.id == shown }.thenByDescending { it.period.end })
    val highlight = selectedPeriods.find { it.period.id == shown }?.period?.let { DaySelection(it.start, it.end) }
    val adjustments = if (selection == null) emptyList() else adjustments(selection, today, ::select)

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
        YearHeader(data, today, mode, { mode = it }, { year = it }, oldest = selection?.start?.year, onOpenMap = onOpenMap.takeIf { change == null })
        CategoryChoice(source.categories, category?.id) { categoryId = it }
        if (change == null) TagChoice(source.tags, tag?.id) { tagId = it }
        PixelGrid(
            data = data,
            mode = mode,
            selected = selected,
            lastDay = lastDay,
            description = if (category == null) {
                stringResource(R.string.year_description, year, summary(data, today))
            } else {
                stringResource(R.string.year_description_category, year, category.name, summary(data, today))
            },
            selectedDescription = selected?.let { dayDescription(data, it, category?.name) + tagDescription(tag, tagged, it) } ?: stringResource(R.string.year_pick),
            canScroll = { scroll.maxValue > 0 },
            onSelect = {
                chosen = it.toString()
                shown = null
            },
            onOpen = { selected?.let { onOpen(it, data.hasNotes(it)) } },
            selection = selection,
            keepSelection = change != null || edited != null,
            highlight = highlight,
            focus = tagged,
            selectionActions = adjustments,
            onSelection = ::select,
            onSelectionEnd = { scope.launch { card.bringIntoView() } },
            onRateSeveral = {
                (selected ?: lastDay).let { select(DaySelection(it, it)) }
                scope.launch { card.bringIntoView() }
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        )
        if (tag != null && tagged != null && selection == null) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    pluralStringResource(R.plurals.tag_year_days, tagged.size, tag.name, tagged.size),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { onOpenTag(tag.id) }) { Text(stringResource(R.string.tag_see_list)) }
            }
        } else {
            Text(
                when {
                    selection == null -> stringResource(R.string.year_select_hint)
                    selection.leaves(year) -> stringResource(R.string.year_select_far, "$year")
                    else -> stringResource(R.string.year_select_adjust)
                },
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Column(Modifier.bringIntoViewRequester(card)) {
            if (selection == null) {
                SelectedDay(data, category?.name, selected, today) { onOpen(it, data.hasNotes(it)) }
                selectedPeriods.forEach { record ->
                    val id = record.period.id
                    DayPeriod(
                        record = record,
                        categories = source.allCategories,
                        today = today,
                        onMemorable = { model.setPeriodMemorable(id, it) },
                        onOpen = { onOpenPeriod(record) },
                        onChangeDays = {
                            select(DaySelection(record.period.start, record.period.end))
                            edited = id
                        },
                    )
                }
            } else {
                SelectedPeriod(
                    selection = selection,
                    year = year,
                    action = when {
                        change != null -> R.string.year_keep_days
                        edited != null -> R.string.save
                        else -> R.string.year_rate_these_days
                    },
                    adjustments = adjustments,
                    onDone = {
                        val id = edited
                        when {
                            change != null -> change.onDone(selection)
                            id != null -> {
                                model.setPeriodDays(id, selection.start, selection.end)
                                // Montre la période là où elle est maintenant.
                                listOf(selection.end, selection.start).find { it.year == year }?.let { chosen = it.toString() }
                                select(null)
                            }
                            else -> {
                                select(null)
                                onNewPeriod(selection.start, selection.end)
                            }
                        }
                    },
                    onCancel = ::cancel,
                )
            }
        }
        Legend()
        if (selection == null) {
            FlowRow(Modifier.padding(start = 8.dp, bottom = 12.dp)) {
                // Des photos ou une étoile sans note se racontent aussi.
                if (data.days.isNotEmpty() || source.periods.isNotEmpty()) {
                    TextButton(onClick = { onOpenRecap(RecapScope.Year(year)) }) { Text(stringResource(R.string.recap_open)) }
                }
                if (data.firstYear != null) TextButton(onClick = onListRecaps) { Text(stringResource(R.string.recaps_title)) }
                TextButton(onClick = onOpenMap) { Text(stringResource(R.string.map_open)) }
                if (source.allPeriods.isNotEmpty()) {
                    TextButton(onClick = onListPeriods) { Text(stringResource(R.string.period_see_all)) }
                }
                TextButton(onClick = onListTags) { Text(stringResource(R.string.tag_see_all)) }
            }
            val months = remember(data) {
                data.days.values.toList().scored().groupingBy { YearMonth.from(it.date) }.eachCount().filterValues { it >= StoryRules.YEAR_DAYS }.keys.sorted().map(RecapScope::Month)
            }
            if (months.isNotEmpty()) Column(Modifier.padding(start = 8.dp, bottom = 12.dp)) {
                Text(stringResource(R.string.recap_months_open), Modifier.padding(start = 12.dp), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
                MonthButtons(months, onOpenRecap)
            }
        }
    }
}

private fun DaySelection?.toText(): List<String> = this?.let { listOf(it.fixed.toString(), it.moving.toString()) }.orEmpty()

/** Avancer ou reculer chaque bout, pour qui ne peut pas glisser le doigt. Seulement ce qui est possible. */
@Composable
private fun adjustments(
    selection: DaySelection,
    today: LocalDate,
    onChange: (DaySelection) -> Unit,
): List<CustomAccessibilityAction> = listOf(
    Triple(R.string.year_end_day_after, 0L, 1L),
    Triple(R.string.year_end_day_before, 0L, -1L),
    Triple(R.string.year_end_week_after, 0L, 7L),
    Triple(R.string.year_end_week_before, 0L, -7L),
    Triple(R.string.year_start_day_before, -1L, 0L),
    Triple(R.string.year_start_day_after, 1L, 0L),
    Triple(R.string.year_start_week_before, -7L, 0L),
    Triple(R.string.year_start_week_after, 7L, 0L),
).mapNotNull { (label, startBy, endBy) ->
    val name = stringResource(label)
    selection.shift(startBy, endBy, today)?.let { CustomAccessibilityAction(name) { onChange(it); true } }
}

/** Une période du jour choisi, et ce qu'on peut en changer. */
@Composable
private fun DayPeriod(
    record: PeriodRecord,
    categories: List<CriterionEntity>,
    today: LocalDate,
    onMemorable: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onChangeDays: () -> Unit,
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        PeriodCard(
            record,
            categories,
            today.year,
            trailing = { MemorableButton(record.period.manuallyMemorable, R.string.period_memorable, onMemorable) },
            onOpen = onOpen,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.period_change)) }
            TextButton(onClick = onChangeDays) { Text(stringResource(R.string.period_change_days)) }
        }
    }
}

/** Les jours choisis au doigt, et ce qu'on peut en faire. */
@Composable
private fun SelectedPeriod(
    selection: DaySelection,
    year: Int,
    @StringRes action: Int,
    adjustments: List<CustomAccessibilityAction>,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = PixelYearTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = ButtonShape,
        color = colors.surface,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
            Text(
                selectionLabel(selection, year),
                Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    customActions = adjustments
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDone, enabled = selection.isPeriod, shape = ButtonShape) {
                    Text(stringResource(action))
                }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun YearHeader(
    data: YearData,
    today: LocalDate,
    mode: YearMode,
    onMode: (YearMode) -> Unit,
    onYear: (Int) -> Unit,
    /** Année où commence la sélection en cours : on peut remonter avant elle. */
    oldest: Int?,
    /** Nul quand l'écran ne sert qu'à changer les jours d'une période. */
    onOpenMap: (() -> Unit)?,
) {
    val size = with(LocalDensity.current) { 62.dp.toSp() }
    Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${data.year}",
                Modifier.semantics { heading() },
                style = TextStyle(fontFamily = Jersey10, fontSize = size, lineHeight = size * 0.9f),
                color = PixelYearTheme.colors.text,
            )
            ModeSwitch(mode, onMode)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                summary(data, today),
                Modifier.weight(1f),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (onOpenMap != null) {
                IconButton(onClick = onOpenMap) { Icon(painterResource(R.drawable.ic_map), stringResource(R.string.map_open)) }
            }
            // On peut remonter d'un an avant la première journée, pour rattraper des jours passés.
            val first = minOf(data.firstYear ?: today.year, oldest ?: today.year, today.year) - 1
            IconButton(onClick = { onYear(data.year - 1) }, enabled = data.year > first) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.year_previous))
            }
            IconButton(onClick = { onYear(data.year + 1) }, enabled = data.year < today.year) {
                Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.year_next))
            }
        }
    }
}

@Composable
private fun summary(data: YearData, today: LocalDate): String {
    val start = if (data.year == today.year) {
        val left = YearCalendar.daysRemaining(today)
        if (left == 0) stringResource(R.string.year_last_day) else pluralStringResource(R.plurals.year_days_left, left, left)
    } else {
        pluralStringResource(R.plurals.year_rated, data.ratedCount, data.ratedCount)
    }
    val average = data.stats?.average ?: return stringResource(R.string.year_no_average, start)
    return stringResource(R.string.year_average, start, Score.format(average.roundToInt()))
}

@Composable
private fun ModeSwitch(mode: YearMode, onMode: (YearMode) -> Unit) {
    val colors = PixelYearTheme.colors
    Surface(shape = ButtonShape, color = colors.surface, border = BorderStroke(1.dp, colors.line)) {
        Row(Modifier.selectableGroup()) {
            YearMode.entries.forEach {
                val selected = it == mode
                Row(
                    Modifier
                        .selectable(selected, role = Role.RadioButton) { onMode(it) }
                        .background(if (selected) colors.text else Color.Transparent)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (it == YearMode.WEEKS) R.string.year_weeks else R.string.year_months),
                        color = if (selected) colors.background else colors.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun dayDescription(data: YearData, date: LocalDate, category: String?): String {
    val score = data.scoreOf(date)
    val state = if (score == null) {
        stringResource(if (category == null) R.string.day_not_rated else R.string.score_state_none)
    } else {
        stringResource(R.string.score_state, Score.format(score), moodWord(score))
    }
    val estimated = when {
        data.periodsOf(date).isNotEmpty() -> ", " + stringResource(R.string.period_from)
        !data.isEstimated(date) -> ""
        category == null -> ", " + stringResource(R.string.estimated)
        else -> ", " + stringResource(R.string.year_from_moments)
    }
    val subject = category?.let { "$it, " }.orEmpty()
    val memorable = when {
        data.memorable(date).isNotEmpty() -> ", " + stringResource(R.string.day_memorable)
        data.isMarked(date) -> ", " + stringResource(R.string.period_memorable)
        else -> ""
    }
    return "${date.fullLabel()}, $subject$state$estimated$memorable"
}

@Composable
private fun SelectedDay(
    data: YearData,
    category: String?,
    selected: LocalDate?,
    today: LocalDate,
    onOpen: (LocalDate) -> Unit,
) {
    val colors = PixelYearTheme.colors
    if (selected == null) {
        Text(
            stringResource(R.string.year_pick),
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            color = colors.mutedText,
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    val score = data.scoreOf(selected)
    Surface(
        onClick = { onOpen(selected) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = ButtonShape,
        color = colors.surface,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Row(
            Modifier.heightIn(min = 90.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScoreTile(score, 62.dp, 38.dp)
            Column {
                Text(
                    if (selected == today) stringResource(R.string.year_today, selected.fullLabel()) else selected.fullLabel(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    selectedText(data, category, selected),
                    color = colors.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun selectedText(data: YearData, category: String?, date: LocalDate): String {
    val score = data.scoreOf(date)
    val reason = data.days[date]?.reason
    val fromPeriod = data.periodsOf(date).isNotEmpty()
    if (category != null) {
        val state = when {
            !data.hasNotes(date) -> return stringResource(R.string.year_rate)
            score == null -> stringResource(R.string.year_category_none, category)
            fromPeriod -> "$category, " + stringResource(R.string.period_from)
            data.isEstimated(date) -> "$category, " + stringResource(R.string.year_from_moments)
            else -> category
        }
        return listOfNotNull(state, reason).joinToString(" · ")
    }
    return listOfNotNull(
        stringResource(R.string.period_from).replaceFirstChar { it.uppercase() }.takeIf { fromPeriod },
        stringResource(R.string.estimated_detail).takeIf { data.isEstimated(date) && !fromPeriod },
        reason ?: score?.let { moodWord(it) } ?: stringResource(R.string.year_rate),
    ).joinToString(" · ")
}

/** Note globale ou une seule catégorie. Défile à l'horizontale s'il y en a beaucoup. */
@Composable
private fun CategoryChoice(categories: List<CriterionEntity>, selected: Long?, onSelect: (Long?) -> Unit) {
    if (categories.isEmpty()) return
    val label = stringResource(R.string.year_show)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .selectableGroup()
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(stringResource(R.string.moment_global), selected == null) { onSelect(null) }
        categories.forEach { Chip(it.name, selected == it.id) { onSelect(it.id) } }
    }
}

/** Les tags de l'année. En toucher un efface un peu les autres jours ; le retoucher les rend. */
@Composable
private fun TagChoice(tags: List<TagEntity>, selected: Long?, onSelect: (Long?) -> Unit) {
    if (tags.isEmpty()) return
    val label = stringResource(R.string.tag_year_filter)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { TagToggle(it.name, selected == it.id) { onSelect(it.id.takeIf { id -> id != selected }) } }
    }
}

@Composable
private fun tagDescription(tag: TagEntity?, tagged: Set<LocalDate>?, date: LocalDate): String =
    if (tag != null && tagged != null && date in tagged) ", ${tag.name}" else ""

@Composable
private fun Legend() {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelSmall
        val color = PixelYearTheme.colors.mutedText
        Text(stringResource(R.string.mood_hard), color = color, style = style)
        Spacer(
            Modifier
                .weight(1f)
                .height(8.dp)
                .background(Brush.horizontalGradient(MoodGradient.stops.map(::Color)), MaterialTheme.shapes.extraSmall),
        )
        Text(stringResource(R.string.mood_exceptional), color = color, style = style)
    }
}
