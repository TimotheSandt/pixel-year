package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableItem
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.story
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.MonthAverage
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.Trend
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.ScoreTile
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
import fr.timothesandt.pixelyear.ui.year.yearViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * L'année racontée en pages à faire défiler. Seules celles qui ont assez de données existent.
 * [onOpenDay] reçoit le jour et s'il est noté.
 */
@Composable
fun RecapScreen(
    year: Int,
    today: LocalDate,
    onOpenDay: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onReport: () -> Unit,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val report by remember(year) { app.database.reportDao().observe(year) }.collectAsStateWithLifecycle(null)
    val recap = rememberRecap(year, today)

    // Avant le chargement : sinon perdue au retour.
    var current by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(
                stringResource(R.string.recap_title, "$year"),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            if (report != null || (writer != ReportWriter.NOBODY && recap?.pages?.isNotEmpty() == true)) {
                TextButton(onClick = onReport) { Text(stringResource(R.string.report_open)) }
            }
        }
        // Rien avant le calcul : une année pleine ne doit pas paraître vide.
        val shown = recap ?: return@Column
        if (shown.ongoing) {
            Muted(stringResource(R.string.recap_ongoing, shown.lastDay.dayAndMonth()), Modifier.padding(horizontal = 20.dp))
        }
        if (shown.pages.isEmpty()) {
            Muted(stringResource(R.string.recap_empty), Modifier.padding(20.dp))
            return@Column
        }
        val pages by rememberUpdatedState(shown.pages)
        // Au retour d'une journée corrigée, une page a pu apparaître ou disparaître : on retrouve la même, pas le même rang.
        val pager = remember { PagerState(pages.indexOfFirst { it.key == current }.coerceAtLeast(0)) { pages.size } }
        LaunchedEffect(pager) { snapshotFlow { pages.getOrNull(pager.settledPage)?.key }.collect { if (it != null) current = it } }
        HorizontalPager(pager, Modifier.weight(1f), key = { pages[it].key }, verticalAlignment = Alignment.Top) { index ->
            Page(pages[index], year, onOpenDay, onOpenPeriod)
        }
        PagerBar(pager, stringResource(pages[pager.currentPage.coerceAtMost(pages.lastIndex)].title))
    }
}

/** Nul tant que tout n'est pas lu et calculé. */
@Composable
fun rememberRecap(year: Int, today: LocalDate): YearRecap? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val source by yearViewModel(year).source.collectAsStateWithLifecycle()
    val photos by remember(year) {
        app.database.photoDao().observeBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
    }.collectAsStateWithLifecycle(null)
    val recap by produceState<YearRecap?>(null, source, photos, today) {
        val from = source?.copy(today = today) ?: return@produceState
        val own = photos ?: return@produceState
        value = withContext(Dispatchers.Default) { YearRecap.of(from, own) }
    }
    return recap
}

private val RecapPage.key: String get() = when (this) {
    is RecapPage.Overview -> "overview"
    is RecapPage.Months -> "months"
    is RecapPage.Categories -> "categories"
    is RecapPage.Tags -> "tags"
    is RecapPage.Memorables -> "memorables"
    is RecapPage.Photos -> "photos"
}

private val RecapPage.title: Int get() = when (this) {
    is RecapPage.Overview -> R.string.recap_average
    is RecapPage.Months -> R.string.recap_months
    is RecapPage.Categories -> R.string.recap_categories
    is RecapPage.Tags -> R.string.recap_tags
    is RecapPage.Memorables -> R.string.recap_memorables
    is RecapPage.Photos -> R.string.recap_photos
}

/** Où l'on est, et deux boutons pour qui ne peut pas glisser. */
@Composable
private fun PagerBar(pager: PagerState, title: String) {
    val scope = rememberCoroutineScope()
    if (pager.pageCount < 2) return
    val current = pager.currentPage
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }, enabled = current > 0) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.recap_previous))
        }
        val spoken = stringResource(R.string.recap_position_spoken, "${current + 1}", "${pager.pageCount}", title)
        Text(
            stringResource(R.string.recap_position, "${current + 1}", "${pager.pageCount}"),
            Modifier.clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodyMedium,
        )
        IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } }, enabled = current < pager.pageCount - 1) {
            Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.recap_next))
        }
    }
}

@Composable
private fun Page(page: RecapPage, year: Int, onOpenDay: (LocalDate, Boolean) -> Unit, onOpenPeriod: (PeriodRecord) -> Unit) {
    if (page is RecapPage.Memorables) {
        // Il peut y en avoir des dizaines, chacun avec ses photos.
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item { Title(page.title) }
            item { Told(page) }
            items(page.items, key = { keyOf(it.memorable) }) { MemorableRow(it, year, onOpenDay, onOpenPeriod) }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Title(page.title)
        Told(page)
        when (page) {
            is RecapPage.Overview -> Overview(page)
            is RecapPage.Months -> Months(page)
            is RecapPage.Categories -> Categories(page)
            is RecapPage.Tags -> Tags(page)
            is RecapPage.Photos -> Photos(page, onOpenDay, onOpenPeriod)
            is RecapPage.Memorables -> Unit
        }
    }
}

@Composable
private fun Title(title: Int) = Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

/** Les phrases de l'app, puis les mots de la personne, bien séparés : on voit toujours qui parle. */
@Composable
private fun Told(page: RecapPage) {
    val story = remember(page) { page.story() }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (story.sentences.isNotEmpty()) Text(story.sentences.joinToString(" "), style = MaterialTheme.typography.bodyLarge)
        story.quotes.forEach { quote ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.width(3.dp).fillMaxHeight().background(PixelYearTheme.colors.line, PixelShape))
                Column(Modifier.weight(1f)) {
                    Muted(quote.from)
                    Text("« ${quote.text.trim()} »", style = MaterialTheme.typography.bodyLarge, maxLines = 12, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Overview(page: RecapPage.Overview) {
    val average = page.stats.average.roundToInt()
    val colors = scoreColors(average)
    Column(Modifier.fillMaxWidth().background(colors.background, ButtonShape).padding(20.dp)) {
        BoxWithConstraints { BigScore(average, min(190.dp, maxWidth * 0.55f), colors.ink) }
        Text(moodWord(average), color = colors.ink, style = MaterialTheme.typography.titleLarge)
    }
    Muted(pluralStringResource(R.plurals.recap_counted_of, page.counted, page.counted, page.elapsed) + " " + stringResource(R.string.recap_counted_how))
    if (page.counted > 1) {
        // Chaque jour noté est une tranche, du plus dur au meilleur.
        val sorted = remember(page) { page.scores.sorted().map { Color(MoodGradient.colorOf(it)) } }
        Canvas(Modifier.fillMaxWidth().height(36.dp).clip(PixelShape)) {
            val width = size.width / sorted.size
            sorted.forEachIndexed { i, color -> drawRect(color, Offset(i * width, 0f), Size(width + 1, size.height)) }
        }
        Muted(stringResource(R.string.recap_spread))
    }
    if (page.stats.highest.score != page.stats.lowest.score) {
        ExtremeRow(R.string.recap_highest, page.stats.highest)
        ExtremeRow(R.string.recap_lowest, page.stats.lowest)
    }
}

@Composable
private fun ExtremeRow(label: Int, extreme: Extreme) {
    val shown = extreme.dates.take(DATES).joinToString { it.dayAndMonth() }
    val more = extreme.dates.size - DATES
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(extreme.score, 52.dp, 32.dp)
        Column(Modifier.weight(1f)) {
            Muted(stringResource(label))
            Text(if (more > 0) pluralStringResource(R.plurals.recap_more_dates, more, shown, more) else shown, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private const val DATES = 3

private fun monthName(month: Int, style: TextStyle = TextStyle.FULL): String = Month.of(month).getDisplayName(style, Locale.FRENCH)

@Composable
private fun Months(page: RecapPage.Months) {
    val recap = page.recap
    Peak(pluralStringResource(R.plurals.recap_best_month, recap.best.size), recap.best)
    Peak(pluralStringResource(R.plurals.recap_worst_month, recap.worst.size), recap.worst)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..12).forEach { month -> MonthBar(month, recap.months.find { it.month == month }) }
    }
    Muted(pluralStringResource(R.plurals.recap_counted, page.counted, page.counted) + " " + stringResource(R.string.recap_months_rule, "${RecapRules.MONTH_DAYS}"))
}

@Composable
private fun Peak(label: String, months: List<MonthAverage>) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(months.first().average, 52.dp, 32.dp)
        Column(Modifier.weight(1f)) {
            Muted(label)
            Text(
                months.joinToString { monthName(it.month) }.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun MonthBar(month: Int, average: MonthAverage?) {
    val days = average?.let { pluralStringResource(R.plurals.recap_days, it.days, it.days) }
    val description = if (average == null) {
        stringResource(R.string.recap_month_none, monthName(month))
    } else {
        "${monthName(month)}, ${Score.format(average.average)}, $days"
    }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(monthName(month, TextStyle.SHORT), Modifier.weight(0.24f), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(0.56f).height(22.dp).background(PixelYearTheme.colors.surface, PixelShape)) {
            if (average != null) {
                // Une moyenne de zéro garde un trait visible.
                val share = (average.average / 100f).coerceAtLeast(0.03f)
                Spacer(Modifier.fillMaxWidth(share).fillMaxHeight().background(scoreColors(average.average).background, PixelShape))
            }
        }
        Text(
            average?.let { Score.format(it.average) } ?: stringResource(R.string.score_none),
            Modifier.weight(0.2f),
            maxLines = 1,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun Categories(page: RecapPage.Categories) {
    page.evolutions.forEach { (category, evolution) ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ScoreTile(evolution.average, 44.dp, 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(category.name, style = MaterialTheme.typography.titleMedium)
                    Muted(pluralStringResource(R.plurals.recap_days, evolution.days, evolution.days))
                }
            }
            val description = evolution.months.joinToString { "${monthName(it.month)} ${Score.format(it.average)}" }
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (1..12).forEach { month ->
                    val average = evolution.months.find { it.month == month }?.average
                    Spacer(
                        Modifier.weight(1f).height(26.dp)
                            .background(average?.let { scoreColors(it).background } ?: PixelYearTheme.colors.futureDay, PixelShape),
                    )
                }
            }
            val trend = when (evolution.trend) {
                Trend.UP -> R.string.recap_trend_up
                Trend.STEADY -> R.string.recap_trend_steady
                Trend.DOWN -> R.string.recap_trend_down
            }
            Text(stringResource(trend, Score.format(evolution.before), Score.format(evolution.after)), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Muted(stringResource(R.string.recap_categories_rule, "${RecapRules.CATEGORY_DAYS}"))
}

@Composable
private fun Tags(page: RecapPage.Tags) {
    TagGaps(R.string.recap_tags_better, page.better)
    TagGaps(R.string.recap_tags_worse, page.worse)
    Muted(stringResource(R.string.recap_tags_rule, "${RecapRules.TAG_DAYS}"))
}

@Composable
private fun TagGaps(title: Int, gaps: List<Pair<TagEntity, TagGap>>) {
    if (gaps.isEmpty()) return
    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    gaps.forEach { (tag, gap) ->
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScoreTile(gap.with, 48.dp, 30.dp)
            Column(Modifier.weight(1f)) {
                Text(tag.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Muted(pluralStringResource(R.plurals.recap_tag_gap, gap.days, gap.days, Score.format(gap.with), Score.format(gap.without)))
            }
        }
    }
}

private fun keyOf(memorable: Memorable): String = when (memorable) {
    is MemorableDay -> "${memorable.date}"
    is MemorableMoment -> "moment-${memorable.record.moment.id}"
    is MemorablePeriod -> "period-${memorable.record.period.id}"
}

@Composable
private fun MemorableRow(item: MemorableItem, year: Int, onOpenDay: (LocalDate, Boolean) -> Unit, onOpenPeriod: (PeriodRecord) -> Unit) {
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
private fun Photos(page: RecapPage.Photos, onOpenDay: (LocalDate, Boolean) -> Unit, onOpenPeriod: (PeriodRecord) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        page.photos.chunked(COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (photo, date, rated, period) ->
                    val label = stringResource(if (photo.duration != null) R.string.recap_video else R.string.recap_photo, date.dayAndMonth())
                    val open = openLabel(period != null)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        BoxWithConstraints {
                            Thumbnail(ShownPhoto(photo), maxWidth, Modifier.clickable(onClickLabel = open) {
                                if (period != null) onOpenPeriod(period) else onOpenDay(date, rated)
                            }.semantics { contentDescription = label })
                        }
                    }
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (page.total > page.photos.size) Muted(stringResource(R.string.recap_photos_some, "${page.photos.size}", "${page.total}"))
}

@Composable
private fun openLabel(period: Boolean) = stringResource(if (period) R.string.recap_open_period else R.string.recap_open_day)

private const val COLUMNS = 3
