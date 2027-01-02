package fr.timothesandt.pixelyear.ui.recap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import fr.timothesandt.pixelyear.ui.story.AiPhrase
import fr.timothesandt.pixelyear.ui.story.Corrected
import fr.timothesandt.pixelyear.ui.story.StoryData
import fr.timothesandt.pixelyear.ui.story.rememberStories
import fr.timothesandt.pixelyear.ui.year.yearViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Les parties du récap, dans l'ordre de la page. Changer cet ordre suffit à changer la page ; ce que chacune montre est
 * dans [blocks].
 */
internal enum class Part(val title: Int) {
    YEAR(R.string.recap_average),
    MONTHS(R.string.recap_months),
    PIXELS(R.string.recap_pixels),
    TAG_GAPS(R.string.recap_tags_gaps),
    TAG_PAIRS(R.string.recap_tags_pairs),
    TAG_USES(R.string.recap_tags_most),
    RHYTHM(R.string.recap_rhythm),
    CATEGORIES(R.string.recap_categories),
    PLACES(R.string.recap_places),
    BEST(R.string.recap_best),
    WORST(R.string.recap_worst),
    MARKED(R.string.recap_memorables),
    PHOTOS(R.string.recap_photos),
}

/** Ce qu'une partie peut ouvrir. */
internal class Actions(
    val day: (LocalDate, Boolean) -> Unit,
    val period: (PeriodRecord) -> Unit,
    val group: (DayGroup) -> Unit,
)

/** Un morceau de la page, dessiné seulement quand il se voit. Le premier d'une [part] porte son titre. */
internal class Block(val key: String, val part: Part?, val content: @Composable () -> Unit)

/**
 * L'année racontée sur une page, l'essentiel d'abord. Seules les parties qui ont assez de données existent, et chaque
 * chiffre ouvre ses journées. [onOpenDay] reçoit le jour et s'il est noté.
 */
@Composable
fun RecapScreen(
    year: Int,
    today: LocalDate,
    onOpenDay: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    onOpenTag: (Long) -> Unit,
    onStories: () -> Unit,
    onReport: () -> Unit,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val report by remember(year) { app.database.reportDao().observe("$year") }.collectAsStateWithLifecycle(null)
    val recap = rememberRecap(year, today, withPlaces = true)
    val stories = rememberStories(recap)

    // Avant le chargement : sinon perdus au retour.
    val list = rememberLazyListState()
    // Le morceau en haut de l'écran : si une partie disparaît entre-temps, on retrouve le même, pas le même rang.
    var top by rememberSaveable { mutableStateOf<String?>(null) }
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
                    Actions(onOpenDay, onOpenPeriod) { opened = opened + it.key },
                    onOpenPhoto = { photo -> photo.period?.let(onOpenPeriod) ?: onOpenDay(photo.date, photo.rated) },
                    onOpenTag = onOpenTag,
                    onBack = ::close,
                )
            }
            return@Box
        }
        kept.SaveableStateProvider("page") {
            val actions = Actions(onOpenDay, onOpenPeriod) { opened = listOf(it.key) }
            var allMarked by rememberSaveable { mutableStateOf(false) }
            // Avec les stories d'un coup : une partie ajoutée après ferait sauter la page au retour d'une journée.
            val blocks = if (stories == null) null else remember(recap, stories, report != null, writer, allMarked) {
                recap?.blocks(
                    actions, allMarked, { allMarked = !allMarked },
                    // Caché si personne n'écrit de rapport et qu'il n'y en a pas.
                    reportLabel = if (report != null) R.string.recap_read_report else R.string.recap_write_report.takeIf { writer != ReportWriter.NOBODY },
                    onReport,
                    stories, onStories,
                )
            }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackButton(onBack)
                    Text(stringResource(R.string.recap_title, "$year"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (blocks != null) JumpMenu(blocks, list)
                }
                // Rien avant le calcul : une année pleine ne doit pas paraître vide.
                when {
                    recap == null || blocks == null -> Unit
                    recap.pages.isEmpty() -> Muted(stringResource(R.string.recap_empty), Modifier.padding(20.dp))
                    else -> {
                        LaunchedEffect(Unit) {
                            val wanted = blocks.indexOfFirst { it.key == top }
                            if (wanted >= 0 && wanted != list.firstVisibleItemIndex) list.scrollToItem(wanted, list.firstVisibleItemScrollOffset)
                            snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.offset + it.size > 0 }?.key as? String }.collect { if (it != null) top = it }
                        }
                        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp)) {
                            items(blocks, key = { it.key }) { block ->
                                Column(Modifier.fillMaxWidth().padding(top = if (block.part == null || block.part == Part.YEAR) 12.dp else 44.dp)) {
                                    if (block.part != null && block.part != Part.YEAR) {
                                        Text(stringResource(block.part.title), Modifier.padding(bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                    }
                                    stories?.phrasesOn(block.part)?.forEach { AiPhrase(it, PixelYearTheme.colors.text, MaterialTheme.typography.bodyLarge.fontSize.value, Modifier.padding(bottom = 14.dp)) }
                                    block.content()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Jouer l'année en stories, et montrer ou non ce qu'une IA en a écrit. */
@Composable
private fun StoriesPart(stories: StoryData, onOpen: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as PixelYearApplication).settings
    val shown by settings.aiPhrases.collectAsStateWithLifecycle()
    val writer by (LocalContext.current.applicationContext as PixelYearApplication).reports.writer.collectAsStateWithLifecycle()
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton(stringResource(R.string.story_open), onOpen)
        // IA coupée dans les réglages : c'est là que ça se rallume.
        if (!stories.written || writer == ReportWriter.NOBODY) return@Column
        if (stories.telling.unusable != null) Muted(stringResource(R.string.story_unusable))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(shown, role = Role.Switch, onValueChange = settings::saveAiPhrases),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.story_phrases), style = MaterialTheme.typography.bodyLarge)
                Muted(stringResource(R.string.story_phrases_detail))
            }
            Switch(shown, null)
        }
        stories.correctedFrom?.let { Corrected(it, PixelYearTheme.colors.mutedText) }
    }
}

/** Les phrases de l'IA sous le titre d'une partie. Celle d'un seul tag dit lequel. */
private fun StoryData.phrasesOn(part: Part?): List<String> {
    fun named(prefix: String) = telling.phrases.filterKeys { it.startsWith(prefix) }.map { (id, phrase) -> "${topics.topic(id)?.title?.removePrefix("Avec ").orEmpty()} : $phrase" }
    return when (part) {
        Part.MONTHS -> listOfNotNull(telling.phrases["graphique:mois"], telling.phrases["graphique:meilleur-mois"])
        Part.PIXELS -> listOfNotNull(telling.phrases["graphique:annee"])
        Part.TAG_GAPS -> named("graphique:tag:")
        Part.TAG_PAIRS -> named("graphique:ensemble:")
        Part.TAG_USES -> listOfNotNull(telling.phrases["graphique:tags"])
        Part.RHYTHM -> listOfNotNull(telling.phrases["graphique:semaine"], telling.phrases["graphique:heures"], telling.phrases["graphique:serie"])
        Part.CATEGORIES -> listOfNotNull(telling.phrases["graphique:categories"], telling.phrases["graphique:nuits"])
        Part.PLACES -> listOfNotNull(telling.phrases["graphique:endroits"])
        Part.MARKED -> listOfNotNull(telling.phrases["graphique:memorables"])
        Part.PHOTOS -> listOfNotNull(telling.phrases["photos:annee"])
        Part.YEAR, Part.BEST, Part.WORST, null -> emptyList()
    }
}

/** Va droit à une partie : la page est longue. */
@Composable
private fun JumpMenu(blocks: List<Block>, list: LazyListState) {
    val parts = blocks.withIndex().filter { it.value.part != null }
    if (parts.size < 3) return
    var shown by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box {
        TextButton(onClick = { shown = true }) { Text(stringResource(R.string.recap_jump)) }
        DropdownMenu(shown, { shown = false }, containerColor = PixelYearTheme.colors.surface) {
            parts.forEach { (index, block) ->
                DropdownMenuItem(
                    text = { Text(stringResource(checkNotNull(block.part).title), style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        shown = false
                        scope.launch { list.scrollToItem(index) }
                    },
                )
            }
        }
    }
}

/** Nul tant que tout n'est pas lu et calculé. [withPlaces] : avec les villes, qui demandent de lire leur liste. */
@Composable
fun rememberRecap(year: Int, today: LocalDate, withPlaces: Boolean = false): YearRecap? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val source by yearViewModel(year).source.collectAsStateWithLifecycle()
    val photos by remember(year) {
        app.database.photoDao().observeBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
    }.collectAsStateWithLifecycle(null)
    val recap by produceState<YearRecap?>(null, source, photos, today) {
        val from = source?.copy(today = today) ?: return@produceState
        val own = photos ?: return@produceState
        if (!withPlaces) {
            value = withContext(Dispatchers.Default) { YearRecap.of(from, own) }
            return@produceState
        }
        // La première lecture des villes est longue : le récap s'affiche sans elles, puis les reçoit.
        if (value == null && !app.places.isReady) value = withContext(Dispatchers.Default) { YearRecap.of(from, own).copy(partial = true) }
        val cities = app.places.daysByCity(year)
        value = withContext(Dispatchers.Default) { YearRecap.of(from, own, cities) }
    }
    return recap
}

/** La page entière, de haut en bas, dans l'ordre de [Part]. */
private fun YearRecap.blocks(actions: Actions, allMarked: Boolean, onAllMarked: () -> Unit, reportLabel: Int?, onReport: () -> Unit, stories: StoryData, onStories: () -> Unit): List<Block> = buildList {
    val recap = this@blocks
    val overview = pageOf<RecapPage.Overview>()
    val tags = pageOf<RecapPage.TagPortraits>()
    // Une seule note, ou toutes égales : aucune journée n'est la meilleure.
    val extremes = overview?.stats?.takeIf { it.highest.score != it.lowest.score }
    fun add(part: Part, key: String = part.name, content: @Composable () -> Unit) = add(Block(key, part, content))
    Part.entries.forEach { part ->
        when (part) {
            Part.YEAR -> {
                overview?.let { add(part) { Hero(it, recap) } }
                if (stories.telling.stories.isNotEmpty()) add(Block("stories", null) { StoriesPart(stories, onStories) })
            }
            Part.MONTHS -> pageOf<RecapPage.Months>()?.let { add(part) { Months(it, actions.group) } }
            Part.PIXELS -> if (overview != null && overview.counted > 1) {
                add(part) { Pixels(recap, actions) }
                add(Block("levels", null) { Levels(overview, actions.group) })
            }
            Part.TAG_GAPS -> if (tags != null && tags.portraits.any { it.effects.isNotEmpty() }) add(part) { TagGaps(tags, pageOf(), actions.group) }
            Part.TAG_PAIRS -> if (tags != null && tags.pairs.isNotEmpty()) add(part) { TagPairs(tags, actions.group) }
            Part.TAG_USES -> tags?.let { add(part) { TagUses(it, actions.group) } }
            Part.RHYTHM -> pageOf<RecapPage.Rhythm>()?.let { add(part) { Rhythm(it, year, actions) } }
            Part.CATEGORIES -> pageOf<RecapPage.Categories>()?.let { add(part) { Categories(it, actions.group) } }
            Part.PLACES -> pageOf<RecapPage.Places>()?.let { add(part) { Places(it, actions.group) } }
            Part.BEST -> extremes?.let { add(part) { ExtremeDays(it.highest, tags?.best, R.string.recap_peak_best, DayGroup.Best, recap, actions) } }
            Part.WORST -> extremes?.let { add(part) { ExtremeDays(it.lowest, tags?.worst, R.string.recap_peak_worst, DayGroup.Worst, recap, actions) } }
            Part.MARKED -> pageOf<RecapPage.Memorables>()?.let { page ->
                add(part) { Told(page) }
                val shown = if (allMarked) page.items else page.items.take(SHOWN)
                shown.forEach { item -> add(Block("marked-${keyOf(item.memorable)}", null) { MemorableRow(item, year, actions.day, actions.period) }) }
                if (page.items.size > SHOWN) add(Block("marked-more", null) { MoreButton(allMarked, page.items.size - SHOWN, onAllMarked) })
            }
            Part.PHOTOS -> pageOf<RecapPage.Photos>()?.let { add(part) { Photos(it, actions) } }
        }
    }
    if (reportLabel != null && pages.isNotEmpty()) add(Block("report", null) { BigButton(stringResource(reportLabel), onReport, Modifier.padding(top = 32.dp)) })
}
