package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableItem
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.story
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.SlicesRecap
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.TagPeak
import fr.timothesandt.pixelyear.domain.Trend
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.label
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.Thumbnail
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import fr.timothesandt.pixelyear.ui.year.PixelGrid
import fr.timothesandt.pixelyear.ui.year.YearMode
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** Les phrases de l'app sur une page. */
@Composable
internal fun Told(page: RecapPage) {
    val story = remember(page) { page.story() }
    if (story.sentences.isNotEmpty()) Text(story.sentences.joinToString(" "), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyLarge)
}

/** Les mots de la personne, bien séparés de ceux de l'app : on voit toujours qui parle. */
@Composable
internal fun Quoted(text: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Spacer(Modifier.width(3.dp).fillMaxHeight().background(PixelYearTheme.colors.line, PixelShape))
    Text("« ${text.trim()} »", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 12, overflow = TextOverflow.Ellipsis)
}

/** La moyenne de l'année et ce que l'app en dit, sur sa couleur. */
@Composable
internal fun Hero(page: RecapPage.Overview, recap: YearRecap) {
    val average = page.stats.average.roundToInt()
    val colors = scoreColors(average)
    val story = remember(page) { page.story() }
    Column(Modifier.fillMaxWidth().clip(ButtonShape).background(colors.background)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.recap_average), Modifier.semantics { heading() }, color = colors.ink, style = MaterialTheme.typography.titleMedium)
            BoxWithConstraints { BigScore(average, min(170.dp, maxWidth * 0.5f), colors.ink) }
            Text(moodWord(average), color = colors.ink, style = MaterialTheme.typography.titleLarge)
            Text(story.sentences.joinToString(" "), color = colors.ink, style = MaterialTheme.typography.bodyLarge)
        }
        if (page.counted > 1) {
            // Chaque jour noté est une tranche, du plus dur au meilleur.
            val sorted = remember(page) { page.scores.sorted().map(::scoreColor) }
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                val width = size.width / sorted.size
                sorted.forEachIndexed { i, color -> drawRect(color, Offset(i * width, 0f), Size(width + 1, size.height)) }
            }
        }
    }
    val counted = pluralStringResource(R.plurals.recap_counted_of, page.counted, page.counted, page.elapsed)
    Muted(listOfNotNull(counted, if (recap.ongoing) stringResource(R.string.recap_ongoing, recap.lastDay.dayAndMonth()) else null).joinToString(" "), Modifier.padding(top = 12.dp))
    // Sans meilleure journée, le seul texte à citer l'est ici.
    if (page.stats.highest.score == page.stats.lowest.score) page.quotes.forEach { Quoted(it.text, Modifier.padding(top = 12.dp)) }
}

/** L'année en pixels, comme dans son onglet. Un pixel est petit : le jour choisi s'écrit dessous, et s'ouvre de là. */
@Composable
internal fun Pixels(recap: YearRecap, actions: Actions, focus: Set<LocalDate>? = null) {
    val data = recap.data ?: return
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = chosen?.let(LocalDate::parse)
    fun open(date: LocalDate) = actions.day(date, recap.days[date]?.score != null)
    val spoken = if (focus == null) pluralStringResource(R.plurals.year_rated, data.ratedCount, data.ratedCount) else days(focus.size)
    PixelGrid(
        data = data,
        mode = YearMode.WEEKS,
        selected = selected,
        lastDay = recap.lastDay,
        description = stringResource(R.string.year_description, recap.year, spoken),
        selectedDescription = selected?.let { "${it.fullLabel()}, ${data.scoreOf(it)?.let(Score::format) ?: stringResource(R.string.day_not_rated)}" } ?: stringResource(R.string.year_pick),
        canScroll = { true },
        onSelect = { chosen = it.toString() },
        onOpen = { selected?.let(::open) },
        selection = null,
        keepSelection = false,
        highlight = null,
        focus = focus,
        selectionActions = emptyList(),
        onSelection = {},
        onSelectionEnd = {},
        onRateSeveral = {},
        readOnly = true,
    )
    if (selected == null) {
        Muted(stringResource(R.string.year_pick), Modifier.padding(top = 8.dp))
    } else {
        DayRow(selected, data.scoreOf(selected), recap.days[selected]?.reason) { open(selected) }
    }
}

@Composable
internal fun Levels(page: RecapPage.Overview, onOpen: (DayGroup) -> Unit) = Section(stringResource(R.string.recap_levels), stringResource(R.string.recap_counted_how)) {
    val levels = remember(page) { page.scores.groupingBy { MoodLevel.of(it) }.eachCount() }
    val most = levels.values.max()
    Column {
        MoodLevel.entries.reversed().forEach { level ->
            val count = levels[level] ?: return@forEach
            val (word, range, counted) = Triple(stringResource(level.label), level.range(), days(count))
            BarRow(word, counted, range, count.toFloat() / most, scoreColor((level.scores.first + level.scores.last) / 2), "$word, $range, $counted") { onOpen(DayGroup.AtLevel(level)) }
        }
    }
}

/** La journée la plus haute ou la plus basse, avec son texte et ses photos, puis ce qui revient dans celles qui l'entourent. */
@Composable
internal fun ExtremeDays(extreme: Extreme, peak: TagPeak?, peakTitle: Int, peakDays: DayGroup, recap: YearRecap, actions: Actions) {
    // À égalité, celle qui a un texte à relire, et les autres dessous.
    val shown = extreme.dates.firstOrNull { !recap.days[it]?.reason.isNullOrBlank() } ?: extreme.dates.first()
    fun open(date: LocalDate) = actions.day(date, recap.days[date]?.score != null)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FactRow(shown.fullLabel(), moodWord(extreme.score), { open(shown) }, R.string.recap_open_day) { ScoreTile(extreme.score, 60.dp, 38.dp) }
        recap.days[shown]?.reason?.takeIf { it.isNotBlank() }?.let { Quoted(it) }
        recap.photos[shown]?.let { photos -> PhotoStrip(photos.map { ShownPhoto(it) }) { open(shown) } }
        (extreme.dates - shown).take(DATES).forEach { date ->
            FactRow(date.fullLabel(), stringResource(R.string.recap_same_score), { open(date) }, R.string.recap_open_day) { ScoreTile(extreme.score, 44.dp, 28.dp) }
        }
        if (peak != null) PeakTags(peakTitle, peak, recap, { actions.group(peakDays) }, actions.group)
    }
}

private const val DATES = 2

@Composable
internal fun Months(page: RecapPage.Months, onOpen: (DayGroup) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Told(page)
        Column {
            page.recap.months.forEach { month ->
                val (name, value, count) = Triple(French.sentence(monthName(month.month)), Score.format(month.average), days(month.days))
                BarRow(name, value, count, month.average / 100f, scoreColor(month.average), "$name, $value, $count") { onOpen(DayGroup.InMonth(month.month)) }
            }
        }
        if (page.recap.months.any { it.days < RecapRules.MONTH_DAYS }) Muted(stringResource(R.string.recap_months_note, "${RecapRules.MONTH_DAYS}"))
    }
}

@Composable
internal fun Rhythm(page: RecapPage.Rhythm, year: Int, actions: Actions) {
    Told(page)
    page.weekdays?.let { week ->
        Slices(R.string.recap_weekdays, null, week, { French.sentence(French.weekday(it)) }) { actions.group(DayGroup.OnWeekday(it)) }
    }
    page.parts?.let { day ->
        Slices(R.string.recap_parts, R.string.recap_parts_note, day, { stringResource(it.label) }) { actions.group(DayGroup.InPart(it)) }
    }
    if (page.good != null || page.rated != null) {
        Section(stringResource(R.string.recap_streaks)) {
            page.good?.let { StreakRow(it, R.string.recap_streak_good) { actions.group(DayGroup.GoodStreak) } }
            page.rated?.let { StreakRow(it, R.string.recap_streak_rated) { actions.group(DayGroup.RatedStreak) } }
        }
    }
    if (page.periods.isNotEmpty()) {
        val shown = page.periods.take(PERIODS)
        Section(stringResource(R.string.recap_periods), stringResource(R.string.recap_periods_some, PERIODS, page.periods.size).takeIf { page.periods.size > PERIODS }) {
            shown.forEach { record ->
                val period = record.period
                val count = days(PeriodRules.length(period.start, period.end))
                FactRow(rangeLabel(period.start, period.end, year), count + period.text?.takeIf { it.isNotBlank() }?.let { " · « ${it.trim()} »" }.orEmpty(), { actions.period(record) }, R.string.recap_open_period) {
                    ScoreTile(record.value, 44.dp, 28.dp)
                }
            }
        }
    }
}

private const val PERIODS = 5

@Composable
private fun <K> Slices(title: Int, note: Int?, recap: SlicesRecap<K>, name: @Composable (K) -> String, onOpen: (K) -> Unit) {
    val around = stringResource(R.string.recap_around, Score.format(recap.average))
    Section(stringResource(title), listOfNotNull(note?.let { stringResource(it) }, around).joinToString(" ")) {
        // Au moins un point de chaque côté : un écart d'un dixième ne doit pas paraître immense.
        val reach = recap.slices.maxOf { abs(it.average - recap.average) }.coerceAtLeast(10)
        Column {
            recap.slices.forEach { slice ->
                val (word, value, count) = Triple(name(slice.key), Score.format(slice.average), days(slice.days))
                AroundRow(word, value, count, slice.average, recap.average, reach, "$word, $value, $count") { onOpen(slice.key) }
            }
        }
    }
}

@Composable
private fun StreakRow(streak: Streak, what: Int, onOpen: () -> Unit) {
    val dates = "${streak.first.dayAndMonth()} – ${streak.last.dayAndMonth()}"
    FactRow("${days(streak.days)} ${stringResource(what)}", dates, onOpen)
}

@Composable
internal fun Categories(page: RecapPage.Categories, onOpen: (DayGroup) -> Unit) {
    Told(page)
    page.evolutions.forEach { (category, evolution) ->
        val trend = stringResource(
            when (evolution.trend) {
                Trend.UP -> R.string.recap_trend_up
                Trend.STEADY -> R.string.recap_trend_steady
                Trend.DOWN -> R.string.recap_trend_down
            },
            Score.format(evolution.before), Score.format(evolution.after),
        )
        val months = evolution.months.joinToString { "${monthName(it.month)} ${Score.format(it.average)}" }
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FactRow(category.name, "${days(evolution.days)}. $trend", { onOpen(DayGroup.InCategory(category.id)) }) { ScoreTile(evolution.average, 48.dp, 30.dp) }
            Row(Modifier.fillMaxWidth().spoken(months), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..12).forEach { month ->
                    val average = evolution.months.find { it.month == month }?.average
                    Spacer(Modifier.weight(1f).height(22.dp).background(average?.let(::scoreColor) ?: PixelYearTheme.colors.futureDay, PixelShape))
                }
            }
        }
    }
    MonthLetters()
    Muted(stringResource(R.string.recap_categories_note, "${RecapRules.CATEGORY_DAYS}"), Modifier.padding(top = 12.dp))
}

@Composable
internal fun Places(page: RecapPage.Places, onOpen: (DayGroup) -> Unit) {
    Told(page)
    Column {
        page.cities.forEach { city ->
            FactRow(city.key, "${pluralStringResource(R.plurals.recap_days_rated, city.days, city.days)}, ${stringResource(R.string.recap_average_of, Score.format(city.average))}", { onOpen(DayGroup.NearCity(city.key)) }) {
                ScoreTile(city.average, 48.dp, 30.dp)
            }
        }
    }
    Muted(stringResource(R.string.recap_places_rule, "${RecapRules.SLICE_DAYS}"), Modifier.padding(top = 12.dp))
}

internal fun keyOf(memorable: Memorable): String = when (memorable) {
    is MemorableDay -> "${memorable.date}"
    is MemorableMoment -> "moment-${memorable.record.moment.id}"
    is MemorablePeriod -> "period-${memorable.record.period.id}"
}

@Composable
internal fun MemorableRow(item: MemorableItem, year: Int, onOpenDay: (LocalDate, Boolean) -> Unit, onOpenPeriod: (PeriodRecord) -> Unit) {
    val memorable = item.memorable
    val (date, text) = when (memorable) {
        is MemorableDay -> memorable.date.fullLabel() to memorable.day.reason
        is MemorableMoment -> memorable.record.moment.let { stringResource(R.string.memorable_moment_of, it.time.label(), it.date.dayAndMonth()) to it.reason }
        is MemorablePeriod -> memorable.record.period.let { rangeLabel(it.start, it.end, year) to it.text }
    }
    fun open() = when (memorable) {
        is MemorableDay -> onOpenDay(memorable.date, memorable.score != null)
        // Sa journée, qui le montre avec le reste.
        is MemorableMoment -> onOpenDay(memorable.date, true)
        is MemorablePeriod -> onOpenPeriod(memorable.record)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = openLabel(memorable is MemorablePeriod), onClick = ::open), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScoreTile(memorable.score, 60.dp, 38.dp)
            Column(Modifier.weight(1f)) {
                Muted(date)
                Text(
                    text?.takeIf { it.isNotBlank() }?.let { "« ${it.trim()} »" } ?: memorable.score?.let { moodWord(it) }
                        ?: stringResource(if (memorable is MemorablePeriod) R.string.period_without_score else R.string.day_not_rated),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.photos.isNotEmpty()) PhotoStrip(item.photos.map { ShownPhoto(it) }) { open() }
    }
}

@Composable
internal fun Photos(page: RecapPage.Photos, actions: Actions) {
    Told(page)
    var tagId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Un tag qui n'a plus assez de photos ramène à toutes.
    val album = page.byTag.find { it.tag.id == tagId }
    if (page.byTag.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.recap_all_photos), album == null) { tagId = null }
            page.byTag.forEach { Chip(stringResource(R.string.recap_album, it.tag.name, it.total), it == album) { tagId = it.tag.id } }
        }
    }
    val (shown, total) = if (album == null) page.photos to page.total else album.photos to album.total
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (photo, date, rated, period) ->
                    val label = stringResource(if (photo.duration != null) R.string.recap_video else R.string.recap_photo, date.dayAndMonth())
                    val open = openLabel(period != null)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        BoxWithConstraints {
                            Thumbnail(ShownPhoto(photo), maxWidth, Modifier.clickable(onClickLabel = open) {
                                if (period != null) actions.period(period) else actions.day(date, rated)
                            }.semantics { contentDescription = label })
                        }
                    }
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (total > shown.size) Muted(stringResource(R.string.recap_photos_some, "${shown.size}", "$total"))
    if (album != null) TextButton(onClick = { actions.group(DayGroup.WithTag(album.tag.id)) }) { Text(stringResource(R.string.recap_see_tag)) }
}

@Composable
private fun openLabel(period: Boolean) = stringResource(if (period) R.string.recap_open_period else R.string.recap_open_day)

private const val COLUMNS = 3
