package fr.timothesandt.pixelyear.ui.year

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.domain.DaySelection
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearCalendar
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.period.PeriodCard
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.Jersey10
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * L'onglet Année. [onOpen] reçoit le jour choisi et s'il est déjà noté.
 * [onOpenPeriod] ouvre une période existante, [onNewPeriod] en propose une sur les jours choisis.
 */
@Composable
fun YearScreen(
    today: LocalDate,
    onOpen: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onNewPeriod: (start: LocalDate, end: LocalDate) -> Unit,
) {
    var year by rememberSaveable { mutableIntStateOf(today.year) }
    var followedYear by rememberSaveable { mutableIntStateOf(today.year) }
    var mode by rememberSaveable { mutableStateOf(YearMode.WEEKS) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // Au nouvel an, l'écran resté sur l'année en cours passe à la nouvelle.
    LaunchedEffect(today.year) {
        if (year == followedYear) year = today.year
        followedYear = today.year
    }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    val loaded by yearViewModel(year).source.collectAsStateWithLifecycle()
    val source = loaded ?: return
    // Une catégorie disparue, après un import par exemple, ramène à la note globale.
    val category = source.categories.find { it.id == categoryId }
    val data = remember(source, category?.id) { source.data(category?.id) }
    val lastDay = minOf(today, LocalDate.of(year, 12, 31))
    val selected = chosen?.let(LocalDate::parse)?.takeIf { it.year == year }
        // Sans choix : aujourd'hui, ou la dernière journée notée d'une année passée.
        ?: if (year == today.year) today else data.days.keys.maxOrNull()
    val scroll = rememberScrollState()
    var held by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    // Une sélection ne vaut que pour l'année où elle a été faite.
    val selection = held.map(LocalDate::parse).takeIf { it.size == 2 && it.all { day -> day.year == year } }
        ?.let { (fixed, moving) -> DaySelection(fixed, moving) }
    fun change(new: DaySelection?) {
        held = new?.let { listOf(it.fixed.toString(), it.moving.toString()) }.orEmpty()
    }
    BackHandler(enabled = selection != null) { change(null) }
    val card = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
        YearHeader(data, today, mode, { mode = it }, { year = it })
        CategoryChoice(source.categories, category?.id) { categoryId = it }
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
            selectedDescription = selected?.let { dayDescription(data, it, category?.name) } ?: stringResource(R.string.year_pick),
            canScroll = { scroll.maxValue > 0 },
            onSelect = { chosen = it.toString() },
            onOpen = { selected?.let { onOpen(it, data.hasNotes(it)) } },
            selection = selection,
            onSelection = ::change,
            onSelectionEnd = { scope.launch { card.bringIntoView() } },
            onRateSeveral = { (selected ?: lastDay).let { onNewPeriod(it, it) } },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        )
        Text(
            stringResource(if (selection == null) R.string.year_select_hint else R.string.year_select_adjust),
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodySmall,
        )
        Box(Modifier.bringIntoViewRequester(card)) {
            if (selection == null) {
                val texts = source.periods.filter { selected != null && selected in it }.mapNotNull { it.period.text }
                SelectedDay(data, category?.name, selected, today, texts.joinToString(" · ").ifEmpty { null }) {
                    onOpen(it, data.hasNotes(it))
                }
            } else {
                SelectedPeriod(
                    selection = selection,
                    onRate = {
                        change(null)
                        onNewPeriod(selection.start, selection.end)
                    },
                    onCancel = { change(null) },
                )
            }
        }
        Legend()
        PeriodList(source.periods, source.allCategories, today) { onOpenPeriod(it) }
    }
}

/** Les jours choisis au doigt, et ce qu'on peut en faire. */
@Composable
private fun SelectedPeriod(selection: DaySelection, onRate: () -> Unit, onCancel: () -> Unit) {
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
                selectionLabel(selection, selection.start.year),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRate, enabled = selection.isPeriod, shape = ButtonShape) {
                    Text(stringResource(R.string.year_rate_these_days))
                }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

/** Les périodes de l'année : celles qui n'ont qu'un texte ne se voient pas dans les pixels. */
@Composable
private fun PeriodList(periods: List<PeriodRecord>, categories: List<CriterionEntity>, today: LocalDate, onOpen: (PeriodRecord) -> Unit) {
    if (periods.isEmpty()) return
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
        Text(
            stringResource(R.string.period_list),
            Modifier.padding(top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        periods.asReversed().forEach { PeriodCard(it, categories, today.year) { onOpen(it) } }
    }
}

@Composable
private fun YearHeader(
    data: YearData,
    today: LocalDate,
    mode: YearMode,
    onMode: (YearMode) -> Unit,
    onYear: (Int) -> Unit,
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
            // On peut remonter d'un an avant la première journée, pour rattraper des jours passés.
            val oldest = (data.firstYear ?: today.year).coerceAtMost(today.year) - 1
            IconButton(onClick = { onYear(data.year - 1) }, enabled = data.year > oldest) {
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
    val memorable = if (data.memorable(date).isEmpty()) "" else ", " + stringResource(R.string.day_memorable)
    return "${date.fullLabel()}, $subject$state$estimated$memorable"
}

@Composable
private fun SelectedDay(
    data: YearData,
    category: String?,
    selected: LocalDate?,
    today: LocalDate,
    periodText: String?,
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
                    selectedText(data, category, selected, periodText),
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
private fun selectedText(data: YearData, category: String?, date: LocalDate, periodText: String?): String {
    val score = data.scoreOf(date)
    val reason = data.days[date]?.reason ?: periodText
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
