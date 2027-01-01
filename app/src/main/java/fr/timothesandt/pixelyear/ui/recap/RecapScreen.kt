package fr.timothesandt.pixelyear.ui.recap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.Memorable
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableItem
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
import fr.timothesandt.pixelyear.domain.Trend
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.label
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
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
import kotlin.math.abs
import kotlin.math.roundToInt

/** Une partie du récap : une ou plusieurs pages de la même famille. Elle n'existe que si l'une d'elles existe. */
private enum class Chapter(val label: Int, val title: Int, val accepts: (RecapPage) -> Boolean) {
    YEAR(R.string.recap_chapter_year, R.string.recap_average, { it is RecapPage.Overview }),
    TAGS(R.string.recap_chapter_tags, R.string.recap_tags, { it is RecapPage.TagPortraits || it is RecapPage.Tags }),
    RHYTHM(R.string.recap_chapter_rhythm, R.string.recap_rhythm, { it is RecapPage.Months || it is RecapPage.Rhythm }),
    CATEGORIES(R.string.recap_chapter_categories, R.string.recap_categories, { it is RecapPage.Categories }),
    PLACES(R.string.recap_chapter_places, R.string.recap_places, { it is RecapPage.Places }),
    MARKED(R.string.recap_chapter_marked, R.string.recap_memorables, { it is RecapPage.Memorables }),
    PHOTOS(R.string.recap_chapter_photos, R.string.recap_photos, { it is RecapPage.Photos }),
}

/** Ce qu'une page peut ouvrir. */
private class Actions(
    val day: (LocalDate, Boolean) -> Unit,
    val period: (PeriodRecord) -> Unit,
    val group: (DayGroup) -> Unit,
    val chapter: (Chapter) -> Unit,
)

/**
 * L'année racontée, une partie par onglet, l'essentiel d'abord. Seules celles qui ont assez de données existent, et
 * chaque chiffre ouvre ses journées. [onOpenDay] reçoit le jour et s'il est noté.
 */
@Composable
fun RecapScreen(
    year: Int,
    today: LocalDate,
    onOpenDay: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onOpenTag: (Long) -> Unit,
    onReport: () -> Unit,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val report by remember(year) { app.database.reportDao().observe(year) }.collectAsStateWithLifecycle(null)
    val recap = rememberRecap(year, today, withPlaces = true)

    // Avant le chargement : sinon perdus au retour.
    var current by rememberSaveable { mutableStateOf(Chapter.YEAR) }
    // Les journées ouvertes par-dessus, la dernière devant.
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val kept = rememberSaveableStateHolder()

    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val groups = opened.map(DayGroup::of)
        // Un groupe vidé par une correction laisse voir celui d'en dessous.
        val found = recap?.let { from -> groups.mapNotNull { group -> from.daysOf(group)?.let { group to it } }.lastOrNull() }
        fun close() {
            // Rouvert plus tard, il repart du haut.
            found?.let { kept.removeState(it.first.key) }
            opened = opened.take(groups.indexOf(found?.first).coerceAtLeast(0))
        }
        BackHandler(enabled = found != null, onBack = ::close)
        if (recap != null && found != null) {
            val (group, days) = found
            kept.SaveableStateProvider(group.key) {
                GroupScreen(
                    group, days, recap,
                    onOpenDay = onOpenDay,
                    onOpenPhoto = { photo -> photo.period?.let(onOpenPeriod) ?: onOpenDay(photo.date, photo.rated) },
                    onOpenTag = onOpenTag,
                    onOpen = { opened = opened + it.key },
                    onBack = ::close,
                )
            }
            return@Box
        }
        kept.SaveableStateProvider("chapters") {
            Column(Modifier.fillMaxSize()) {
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
                if (recap != null) Chapters(recap, current, { current = it }, onOpenDay, onOpenPeriod) { opened = listOf(it.key) }
            }
        }
    }
}

@Composable
private fun Chapters(
    recap: YearRecap,
    current: Chapter,
    onCurrent: (Chapter) -> Unit,
    onOpenDay: (LocalDate, Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onOpenGroup: (DayGroup) -> Unit,
) {
    if (recap.pages.isEmpty()) {
        Muted(stringResource(R.string.recap_empty), Modifier.padding(20.dp))
        return
    }
    val chapters by rememberUpdatedState(Chapter.entries.filter { chapter -> recap.pages.any(chapter.accepts) })
    // Au retour d'une journée corrigée, une partie a pu apparaître ou disparaître : on retrouve la même, pas le même rang.
    val pager = remember { PagerState(chapters.indexOf(current).coerceAtLeast(0)) { chapters.size } }
    LaunchedEffect(pager) { snapshotFlow { chapters.getOrNull(pager.settledPage) }.collect { if (it != null) onCurrent(it) } }
    val scope = rememberCoroutineScope()
    fun show(chapter: Chapter) {
        scope.launch { pager.animateScrollToPage(chapters.indexOf(chapter).coerceAtLeast(0)) }
    }
    if (chapters.size > 1) ChapterTabs(chapters, chapters[pager.currentPage.coerceAtMost(chapters.lastIndex)], ::show)
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { chapters[it] }, verticalAlignment = Alignment.Top) { index ->
        ChapterPage(chapters[index], recap, Actions(onOpenDay, onOpenPeriod, onOpenGroup, ::show))
    }
}

/** Nul tant que tout n'est pas lu et calculé. [withPlaces] : ajoute ensuite les villes, qui demandent de lire leur index. */
@Composable
fun rememberRecap(year: Int, today: LocalDate, withPlaces: Boolean = false): YearRecap? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val source by yearViewModel(year).source.collectAsStateWithLifecycle()
    val photos by remember(year) {
        app.database.photoDao().observeBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
    }.collectAsStateWithLifecycle(null)
    var cities by remember(year) { mutableStateOf(emptyMap<String, Set<LocalDate>>()) }
    val recap by produceState<YearRecap?>(null, source, photos, today) {
        val from = source?.copy(today = today) ?: return@produceState
        val own = photos ?: return@produceState
        value = withContext(Dispatchers.Default) { YearRecap.of(from, own, cities) }
        if (!withPlaces) return@produceState
        val found = app.places.daysByCity(year)
        if (found == cities) return@produceState
        cities = found
        value = withContext(Dispatchers.Default) { YearRecap.of(from, own, found) }
    }
    return recap
}

/** En pixels : à peu près un demi-nom d’onglet. */
private const val NEIGHBOUR = 160f

/** Toutes les parties, nommées : on voit ce que contient le récap, et on y va sans tout parcourir. */
@Composable
private fun ChapterTabs(chapters: List<Chapter>, current: Chapter, onSelect: (Chapter) -> Unit) {
    val colors = PixelYearTheme.colors
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).selectableGroup()) {
            chapters.forEach { chapter ->
                val selected = chapter == current
                val requester = remember { BringIntoViewRequester() }
                var size by remember { mutableStateOf(Size.Zero) }
                // Avec un peu de ses voisines : on voit qu’il y en a d’autres.
                LaunchedEffect(selected, size) { if (selected) requester.bringIntoView(Rect(-NEIGHBOUR, 0f, size.width + NEIGHBOUR, size.height)) }
                Column(
                    Modifier.bringIntoViewRequester(requester).onSizeChanged { size = it.toSize() }.selectable(selected, role = Role.Tab) { onSelect(chapter) }
                        .width(IntrinsicSize.Max).heightIn(min = 48.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(chapter.label),
                        Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        color = if (selected) colors.text else colors.mutedText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                    Spacer(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(3.dp).background(if (selected) colors.text else Color.Transparent, PixelShape))
                }
            }
        }
        HorizontalDivider(color = colors.line)
    }
}

@Composable
private fun ChapterPage(chapter: Chapter, recap: YearRecap, actions: Actions) {
    val pages = recap.pages.filter(chapter.accepts)
    if (chapter == Chapter.MARKED) {
        val page = pages.filterIsInstance<RecapPage.Memorables>().single()
        // Il peut y en avoir des dizaines, chacun avec ses photos.
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item { Title(chapter.title) }
            item { Told(pages) }
            items(page.items, key = { keyOf(it.memorable) }) { MemorableRow(it, recap.year, actions.day, actions.period) }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (chapter) {
            Chapter.YEAR -> Year(pages.filterIsInstance<RecapPage.Overview>().single(), recap, actions)
            else -> {
                Title(chapter.title)
                Told(pages)
            }
        }
        when (chapter) {
            Chapter.TAGS -> recap.pageOf<RecapPage.TagPortraits>()?.let { Tags(it, recap.pageOf(), recap.days.values.count { day -> day.score != null }, actions.group) }
            Chapter.RHYTHM -> {
                recap.pageOf<RecapPage.Months>()?.let { Months(it, actions.group) }
                recap.pageOf<RecapPage.Rhythm>()?.let { Rhythm(it, recap.year, actions) }
            }
            Chapter.CATEGORIES -> recap.pageOf<RecapPage.Categories>()?.let { Categories(it, actions.group) }
            Chapter.PLACES -> recap.pageOf<RecapPage.Places>()?.let { Places(it, actions.group) }
            Chapter.PHOTOS -> recap.pageOf<RecapPage.Photos>()?.let { Photos(it, actions) }
            Chapter.YEAR, Chapter.MARKED -> Unit
        }
    }
}

@Composable
private fun Title(title: Int) = Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

/** Les phrases de l'app, puis les mots de la personne, bien séparés : on voit toujours qui parle. */
@Composable
private fun Told(pages: List<RecapPage>) {
    val stories = remember(pages) { pages.map { it.story() } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        stories.filter { it.sentences.isNotEmpty() }.forEach { Text(it.sentences.joinToString(" "), style = MaterialTheme.typography.bodyLarge) }
        stories.flatMap { it.quotes }.forEach { quote ->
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

/** L'année d'un coup d'œil, puis un mot de chaque partie, puis comment les journées se répartissent. */
@Composable
private fun Year(page: RecapPage.Overview, recap: YearRecap, actions: Actions) {
    val average = page.stats.average.roundToInt()
    val colors = scoreColors(average)
    Column(Modifier.fillMaxWidth().clip(ButtonShape).background(colors.background)) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.recap_average), Modifier.semantics { heading() }, color = colors.ink, style = MaterialTheme.typography.titleMedium)
            BoxWithConstraints { BigScore(average, min(170.dp, maxWidth * 0.5f), colors.ink) }
            Text(moodWord(average), color = colors.ink, style = MaterialTheme.typography.titleLarge)
            Text(pluralStringResource(R.plurals.recap_counted_of, page.counted, page.counted, page.elapsed), color = colors.ink, style = MaterialTheme.typography.bodyMedium)
        }
        if (page.counted > 1) {
            // Chaque jour noté est une tranche, du plus dur au meilleur.
            val sorted = remember(page) { page.scores.sorted().map(::scoreColor) }
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                val width = size.width / sorted.size
                sorted.forEachIndexed { i, color -> drawRect(color, Offset(i * width, 0f), Size(width + 1, size.height)) }
            }
        }
    }
    if (recap.ongoing) Muted(stringResource(R.string.recap_ongoing, recap.lastDay.dayAndMonth()))
    Told(listOf(page))
    Brief(recap, actions.chapter)
    if (page.counted > 1) {
        Section(stringResource(R.string.recap_levels), stringResource(R.string.recap_counted_how)) {
            val levels = remember(page) { page.scores.groupingBy { MoodLevel.of(it) }.eachCount() }
            val most = levels.values.max()
            MoodLevel.entries.reversed().forEach { level ->
                val count = levels[level] ?: return@forEach
                val (word, range, counted) = Triple(stringResource(level.label), level.range(), days(count))
                BarRow(word, counted, range, count.toFloat() / most, scoreColor((level.scores.first + level.scores.last) / 2), "$word, $range, $counted") { actions.group(DayGroup.AtLevel(level)) }
            }
        }
    }
    if (page.stats.highest.score != page.stats.lowest.score) {
        Section(stringResource(R.string.recap_peaks)) {
            ExtremeRows(R.string.recap_highest, page.stats.highest, recap, actions.day)
            ExtremeRows(R.string.recap_lowest, page.stats.lowest, recap, actions.day)
        }
    }
}

/** À égalité, chaque date s'ouvre ; au-delà, la répartition les donne toutes. */
@Composable
private fun ExtremeRows(label: Int, extreme: Extreme, recap: YearRecap, onOpenDay: (LocalDate, Boolean) -> Unit) = extreme.dates.take(DATES).forEach { date ->
    FactRow(date.fullLabel(), "${stringResource(label)} : ${Score.format(extreme.score)}", { onOpenDay(date, recap.days[date]?.score != null) }, R.string.recap_open_day) {
        ScoreTile(extreme.score, 52.dp, 32.dp)
    }
}

private const val DATES = 3

/** Un chiffre par partie, qui y mène. */
@Composable
private fun Brief(recap: YearRecap, onOpen: (Chapter) -> Unit) {
    val facts = buildList {
        recap.pageOf<RecapPage.TagPortraits>()?.portraits?.first()?.let { add(Fact(R.string.recap_brief_most, it.tag.name, days(it.days), Chapter.TAGS)) }
        recap.pageOf<RecapPage.Tags>()?.better?.firstOrNull()?.let { (tag, gap) -> add(Fact(R.string.recap_brief_better, tag.name, gapDetail(gap), Chapter.TAGS)) }
        recap.pageOf<RecapPage.Months>()?.recap?.best?.singleOrNull()?.let {
            add(Fact(R.string.recap_brief_month, French.sentence(monthName(it.month)), stringResource(R.string.recap_score_days, Score.format(it.average), days(it.days)), Chapter.RHYTHM))
        }
        recap.pageOf<RecapPage.Categories>()?.evolutions?.takeIf { it.size > 1 }?.maxBy { it.second.average }?.let { (category, it) ->
            add(Fact(R.string.recap_brief_category, category.name, stringResource(R.string.recap_score_days, Score.format(it.average), days(it.days)), Chapter.CATEGORIES))
        }
        recap.pageOf<RecapPage.Places>()?.cities?.first()?.let { add(Fact(R.string.recap_brief_city, it.key, days(it.days), Chapter.PLACES)) }
    }
    if (facts.isEmpty()) return
    Section(stringResource(R.string.recap_brief)) {
        val columns = if (isLargeText) 1 else 2
        facts.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { fact ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(ButtonShape).background(PixelYearTheme.colors.surface)
                            .clickable(onClickLabel = stringResource(R.string.recap_see_chapter), role = Role.Button) { onOpen(fact.chapter) }.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(stringResource(fact.label), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
                        Text(fact.value, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(fact.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private data class Fact(val label: Int, val value: String, val detail: String, val chapter: Chapter)

@Composable
private fun Months(page: RecapPage.Months, onOpen: (DayGroup) -> Unit) {
    Section(stringResource(R.string.recap_months)) {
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
private fun Rhythm(page: RecapPage.Rhythm, year: Int, actions: Actions) {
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
private fun Categories(page: RecapPage.Categories, onOpen: (DayGroup) -> Unit) {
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
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
    Muted(stringResource(R.string.recap_categories_note, "${RecapRules.CATEGORY_DAYS}"))
}

@Composable
private fun Places(page: RecapPage.Places, onOpen: (DayGroup) -> Unit) {
    Column {
        page.cities.forEach { city ->
            FactRow(city.key, "${pluralStringResource(R.plurals.recap_days_rated, city.days, city.days)}, ${stringResource(R.string.recap_average_of, Score.format(city.average))}", { onOpen(DayGroup.NearCity(city.key)) }) {
                ScoreTile(city.average, 48.dp, 30.dp)
            }
        }
    }
    Muted(stringResource(R.string.recap_places_rule, "${RecapRules.SLICE_DAYS}"))
}

private fun keyOf(memorable: Memorable): String = when (memorable) {
    is MemorableDay -> "${memorable.date}"
    is MemorablePeriod -> "period-${memorable.record.period.id}"
}

@Composable
private fun MemorableRow(item: MemorableItem, year: Int, onOpenDay: (LocalDate, Boolean) -> Unit, onOpenPeriod: (PeriodRecord) -> Unit) {
    val memorable = item.memorable
    val (date, text) = when (memorable) {
        is MemorableDay -> memorable.date.fullLabel() to memorable.day.reason
        is MemorablePeriod -> memorable.record.period.let { rangeLabel(it.start, it.end, year) to it.text }
    }
    fun open() = when (memorable) {
        is MemorableDay -> onOpenDay(memorable.date, memorable.score != null)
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
private fun Photos(page: RecapPage.Photos, actions: Actions) {
    var tagId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Un tag qui n'a plus assez de photos ramène à toutes.
    val album = page.byTag.find { it.tag.id == tagId }
    if (page.byTag.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
