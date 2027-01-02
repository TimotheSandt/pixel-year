package fr.timothesandt.pixelyear.ui.map

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.MapContent
import fr.timothesandt.pixelyear.domain.Zone
import fr.timothesandt.pixelyear.domain.ZoneEntry
import fr.timothesandt.pixelyear.domain.ZoneKind
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.mediaCount
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Où le panneau s'arrête, en part de l'écran. */
enum class ZoneStop(val part: Float) { LOW(0.34f), HALF(0.58f), HIGH(0.94f) }

/** Ce que la personne a fait du panneau, gardé quand elle revient d'une journée. */
@Stable
class ZoneState(stop: ZoneStop = ZoneStop.LOW, filter: ZoneKind? = null, item: Int = 0, offset: Int = 0) {
    var stop by mutableStateOf(stop)

    /** Nul : tout. */
    var filter by mutableStateOf(filter)
    val list = LazyListState(item, offset)
}

@Composable
fun rememberZoneState(): ZoneState = rememberSaveable(
    saver = listSaver(
        save = { listOf(it.stop.ordinal, it.filter?.ordinal ?: -1, it.list.firstVisibleItemIndex, it.list.firstVisibleItemScrollOffset) },
        restore = { (stop, filter, item, offset) -> ZoneState(ZoneStop.entries[stop], ZoneKind.entries.getOrNull(filter), item, offset) },
    ),
) { ZoneState() }

/** Tout ce qui s'est passé dans la partie visible de la carte. Se tire vers le haut ; suit la carte quand elle s'arrête. */
@Composable
fun ZonePanel(
    zone: Zone?,
    content: MapContent,
    state: ZoneState,
    stops: List<Dp>,
    today: LocalDate,
    links: MapLinks,
    onPlaces: () -> Unit,
    onSeeAll: () -> Unit,
) {
    Pulled(state, stops) { grip ->
        Header(zone, state, grip, onPlaces)
        // Rien avant la première réponse : la position de défilement se perdrait.
        val known = zone ?: return@Pulled
        if (known.entries.isEmpty()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                Muted(stringResource(R.string.zone_empty))
                TextButton(onClick = onSeeAll) { Text(stringResource(R.string.map_see_all)) }
            }
            return@Pulled
        }
        Filters(state.filter) { state.filter = it }
        Entries(known, content, state, today, links)
    }
}

/** Un panneau qu'on tire par sa poignée ou par sa liste, et qui s'arrête à l'une des hauteurs [stops]. */
@Composable
private fun Pulled(state: ZoneState, stops: List<Dp>, panel: @Composable (grip: Modifier) -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val heights = remember(density, stops) { with(density) { stops.map { it.toPx() } } }
    val height = remember { Animatable(heights[state.stop.ordinal]) }
    LaunchedEffect(state.stop, heights) { height.animateTo(heights[state.stop.ordinal]) }
    val pull = remember(heights) {
        object : NestedScrollConnection {
            fun by(down: Float): Float {
                val to = (height.value - down).coerceIn(heights.first(), heights.last())
                val used = height.value - to
                scope.launch { height.snapTo(to) }
                return used
            }

            /** S'arrête à la hauteur la plus proche de là où le geste portait. */
            suspend fun settle(speed: Float) {
                val aim = height.value - speed * LOOK_AHEAD
                val nearest = heights.indices.minBy { abs(heights[it] - aim) }
                state.stop = ZoneStop.entries[nearest]
                height.animateTo(heights[nearest])
            }

            // Vers le haut, le panneau monte avant que la liste ne défile ; vers le bas, la liste revient d'abord à son début.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0 && source == NestedScrollSource.UserInput) Offset(0f, by(available.y)) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, by(available.y)) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (heights.any { abs(it - height.value) < 1 }) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }
    Surface(
        Modifier.fillMaxWidth().height(with(density) { height.value.toDp() }).nestedScroll(pull),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        color = PixelYearTheme.colors.background,
        border = BorderStroke(1.dp, PixelYearTheme.colors.line),
    ) {
        Column { panel(Modifier.draggable(rememberDraggableState { pull.by(it) }, Orientation.Vertical, onDragStopped = { pull.settle(it) })) }
    }
}

/** Jusqu'où un geste lancé porte le panneau, en secondes. */
private const val LOOK_AHEAD = 0.18f

@Composable
private fun Header(zone: Zone?, state: ZoneState, modifier: Modifier, onPlaces: () -> Unit) {
    val (larger, smaller) = stringResource(R.string.zone_larger) to stringResource(R.string.zone_smaller)
    fun go(by: Int): Boolean = ZoneStop.entries.getOrNull(state.stop.ordinal + by)?.also { state.stop = it } != null
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(36.dp, 4.dp).background(PixelYearTheme.colors.line, RoundedCornerShape(2.dp)))
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                    // Tirer du doigt ne se fait pas avec un lecteur d'écran.
                    customActions = listOf(CustomAccessibilityAction(larger) { go(1) }, CustomAccessibilityAction(smaller) { go(-1) })
                },
            ) {
                Text(stringResource(R.string.zone_title), style = MaterialTheme.typography.titleMedium)
                if (zone != null && zone.entries.isNotEmpty()) Muted(total(zone))
            }
            TextButton(onClick = onPlaces) { Text(stringResource(R.string.map_as_list)) }
        }
    }
}

/** « 29 jours, 63 photos ». */
@Composable
private fun total(zone: Zone): String {
    val (days, media) = zone.count(ZoneKind.DAY) to zone.count(ZoneKind.MEDIA)
    val videos = zone.entries.count { it.kind == ZoneKind.MEDIA && BackupArchive.isVideoName(it.id) }
    return listOfNotNull(pluralStringResource(R.plurals.map_days, days, days), if (media > 0) mediaCount(media - videos, videos) else null).joinToString(", ")
}

@Composable
private fun Filters(filter: ZoneKind?, onFilter: (ZoneKind?) -> Unit) {
    val label = stringResource(R.string.zone_filters)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(null to R.string.zone_all, ZoneKind.DAY to R.string.zone_days, ZoneKind.MOMENT to R.string.zone_moments, ZoneKind.PERIOD to R.string.zone_periods, ZoneKind.MEDIA to R.string.zone_media)
            .forEach { (kind, text) -> Chip(stringResource(text), filter == kind) { onFilter(kind) } }
    }
}

@Composable
private fun Entries(zone: Zone, content: MapContent, state: ZoneState, today: LocalDate, links: MapLinks) {
    val filter = state.filter
    val media = remember(zone, content, filter) {
        if (filter != null && filter != ZoneKind.MEDIA) emptyList() else zone.entries.filter { it.kind == ZoneKind.MEDIA }.mapNotNull { content.media[it.id] }
    }
    val rows = remember(zone, filter) { zone.entries.filter { it.kind != ZoneKind.MEDIA && (filter == null || it.kind == filter) } }
    LazyColumn(Modifier.fillMaxWidth(), state.list, contentPadding = PaddingValues(horizontal = 20.dp)) {
        // Toujours là : en haut de la liste, ce qui arrive se voit au lieu de pousser la lecture.
        item(key = "top") {
            when {
                media.isNotEmpty() -> Box(Modifier.padding(vertical = 8.dp)) { PhotoStrip(media.map { ShownPhoto(it.photo) }) { links.media(media[it]) } }
                rows.isEmpty() -> Muted(stringResource(R.string.zone_none), Modifier.padding(vertical = 12.dp))
                else -> Box(Modifier.height(1.dp))
            }
        }
        items(rows, key = { it.key }) { entry -> EntryRow(entry, content, today) { openEntry(entry, content, links) } }
        item(key = "bottom") { Box(Modifier.navigationBarsPadding().height(16.dp)) }
    }
}

private val ZoneKind.look: Pair<Int, Int>
    get() = when (this) {
        ZoneKind.PERIOD -> R.drawable.ic_period to R.string.zone_period
        ZoneKind.MOMENT -> R.drawable.ic_moment to R.string.zone_moment
        ZoneKind.DAY, ZoneKind.MEDIA -> R.drawable.ic_today to R.string.zone_day
    }

@Composable
private fun EntryRow(entry: ZoneEntry, content: MapContent, today: LocalDate, onOpen: () -> Unit) {
    val score = when (entry.kind) {
        ZoneKind.PERIOD -> content.periods[entry.id.toLong()]?.value
        ZoneKind.MOMENT -> content.moments[entry.id.toLong()]?.value
        else -> content.values[entry.date]
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 64.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(score, 44.dp, 28.dp)
        Column(Modifier.weight(1f)) {
            Text(title(entry, content, today), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            // Sa ligne est là avant son nom : la liste ne bouge pas quand il arrive.
            Muted(rememberPlaceLabel(entry.places.first(), null, keep = false).title ?: " ", maxLines = 1)
            val text = entry.text?.takeIf { it.isNotBlank() } ?: score?.let { moodWord(it) }
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (entry.memorable) Icon(painterResource(R.drawable.ic_memorable_filled), stringResource(R.string.map_memorable), Modifier.size(18.dp), tint = PixelYearTheme.colors.text)
        entry.kind.look.let { (icon, name) -> Icon(painterResource(icon), stringResource(name), Modifier.size(20.dp), tint = PixelYearTheme.colors.mutedText) }
    }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}

/** « 16 septembre », « 16 septembre, 12 h 30 » ou « 3 au 9 mars ». */
@Composable
internal fun title(entry: ZoneEntry, content: MapContent, today: LocalDate): String {
    if (entry.kind == ZoneKind.PERIOD) content.periods[entry.id.toLong()]?.let { return rangeLabel(it.period.start, it.period.end, today.year) }
    val date = entry.date ?: return ""
    val day = if (date.year == today.year) date.dayAndMonth() else "${date.dayAndMonth()} ${date.year}"
    if (entry.kind != ZoneKind.MOMENT) return day
    return content.moments[entry.id.toLong()]?.let { stringResource(R.string.zone_moment_at, day, it.moment.time.label()) } ?: day
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
