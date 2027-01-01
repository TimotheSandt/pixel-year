package fr.timothesandt.pixelyear.ui.map

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import fr.timothesandt.pixelyear.data.MapContent
import fr.timothesandt.pixelyear.data.MapMedia
import fr.timothesandt.pixelyear.data.decodeInfo
import fr.timothesandt.pixelyear.data.mapContent
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceGroup
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.domain.Trace
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.place.PlaceUndo
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

class MapViewModel(app: PixelYearApplication) : ViewModel() {
    private val media = combine(
        app.database.photoDao().observeAll(),
        app.database.placeDao().observeAllMedia(),
        combine(app.database.mediaInfoDao().observePlacedInPeriods(), app.database.placeDao().observeNames(), ::Pair),
        ::Triple,
    )

    /** Nul tant que la base n'a pas répondu. */
    val content: StateFlow<MapContent?> = combine(
        app.database.journalDao().observeAllRecords(),
        app.database.periodDao().observeAll(),
        media,
        app.settings.settings,
        app.days,
    ) { records, periods, (photos, places, others), settings, today ->
        val (infos, names) = others
        val read = infos.mapNotNull { info -> decodeInfo(info.fields)?.let { info.file to it } }.toMap()
        mapContent(records, periods, photos, places, read, settings.dayEnd, today, ZoneId.systemDefault(), names)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        app.regions.load()
    }
}

/**
 * Les endroits où la personne a vécu ses journées, sur une carte ou en liste. [onOpenDay] reçoit le jour et s'il est déjà
 * noté. Le retour depuis une journée rend la carte telle qu'elle était, panneau compris.
 */
@Composable
fun MapScreen(
    today: LocalDate,
    onOpenDay: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenMedia: (MapMedia) -> Unit,
    onApply: (Place) -> Unit,
    onBackground: () -> Unit,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model: MapViewModel = viewModel(factory = viewModelFactory { initializer { MapViewModel(app) } })
    val loaded by model.content.collectAsStateWithLifecycle()
    val regions by app.regions.all.collectAsStateWithLifecycle()
    // Tout ce qui doit survivre à un retour se déclare avant le chargement.
    val camera = rememberMapCamera(MapRules.WORLD_VIEW)
    var asList by rememberSaveable { mutableStateOf(false) }
    var chosenYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    // Un lieu montré d'un appui long, et un endroit dont on corrige le point.
    var held by rememberSaveable(stateSaver = HeldSaver) { mutableStateOf<Place?>(null) }
    var correcting by rememberSaveable { mutableStateOf<String?>(null) }
    val toCorrect = correcting?.let { key -> loaded?.let { content -> groups(remember(content, chosenYear) { content.tracesOf(chosenYear) }, content, MapRules.levelOf(key)) }?.all?.find { it.key == key } }
    if (toCorrect != null) {
        PickPlace(R.string.place_correct_title, { MapView(toCorrect.place, PRECISE_ZOOM) }, null, { correcting = null }) {
            app.places.moveAll(toCorrect.notes, it, toCorrect.place, keepName = toCorrect.files.isNotEmpty())
            correcting = null
            opened = null
        }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.map_title, onBack) {
            if (loaded?.traces?.isNotEmpty() == true) {
                TextButton(onClick = {
                    asList = !asList
                    opened = null
                    held = null
                }) { Text(stringResource(if (asList) R.string.map_open else R.string.map_as_list)) }
            }
            IconButton(onClick = onBackground) { Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.map_background)) }
        }
        val content = loaded ?: return@Column
        // Une année qui n'a plus rien, après un import par exemple, ramène à toutes.
        val year = chosenYear?.takeIf { it in content.years }
        val traces = remember(content, year) { content.tracesOf(year) }
        // Le panneau garde le regroupement du moment où il s'est ouvert, même si on zoome ensuite.
        val around = opened?.let { groups(traces, content, MapRules.levelOf(it)) }
        val shown = around?.all?.find { it.key == opened }
        // Disparu avec l'année choisie, ou retiré entre-temps.
        LaunchedEffect(around, opened) { if (around != null && around.isCurrent && shown == null) opened = null }
        BackHandler(shown != null) { opened = null }
        BackHandler(held != null) { held = null }
        Years(content.years, year) { chosenYear = it }
        PlaceUndo(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        val edit = PlaceEdit(onCorrect = { correcting = opened }, others = { rememberOthers(shown, traces, content) }) { to ->
            shown?.let { app.places.moveAll(it.notes, to, it.place, keepName = it.files.isNotEmpty()) }
            opened = null
        }
        when {
            content.traces.isEmpty() -> Text(
                stringResource(R.string.map_empty),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            asList && shown != null -> PlacePanel(shown, content, today, edit, { opened = null }, onOpenDay, onOpenMedia, Modifier.fillMaxSize())
            asList -> PlaceList(groups(traces, content, MapRules.LIST_LEVEL)?.all.orEmpty(), today) { opened = it }
            else -> MapWithPanel(
                camera, traces, content, regions, shown, held,
                onOpen = {
                    opened = it
                    held = null
                },
                onHold = {
                    held = it
                    opened = null
                },
            ) {
                val place = held
                if (shown != null) PlacePanel(shown, content, today, edit, { opened = null }, onOpenDay, onOpenMedia, it) else if (place != null) HeldPanel(place, { onApply(place) }, { held = null }, it)
            }
        }
    }
}

private val HeldSaver = listSaver<Place?, Double>(
    save = { if (it == null) emptyList() else listOf(it.latitude, it.longitude) },
    restore = { if (it.isEmpty()) null else Place(it[0], it[1]) },
)

/** Les autres endroits avec lesquels réunir [shown], les plus proches d'abord. */
@Composable
private fun rememberOthers(shown: PlaceGroup?, traces: List<Trace>, content: MapContent): List<PlaceGroup> {
    val all = groups(traces, content, MapRules.LIST_LEVEL)?.all.orEmpty()
    return remember(shown, all) {
        if (shown == null) return@remember emptyList()
        all.filter { it.place !in shown.traces.map { trace -> trace.place } && it.place != shown.place }.sortedBy { PlaceRules.distance(it.place, shown.place) }.take(MOST_OTHERS)
    }
}

private const val MOST_OTHERS = 30

/** [isCurrent] faux : ce sont encore ceux d'avant, montrés en attendant les nouveaux. */
private class Groups(val all: List<PlaceGroup>, val isCurrent: Boolean)

/** Les points grandissent avec le texte du téléphone, puisque leur nombre s'y écrit. */
@Composable
private fun markerSize(): Double = LocalDensity.current.fontScale.toDouble().coerceIn(1.0, MapRules.MOST_SIZE)

/** Les points de [level], calculés hors du fil de l'interface. Nul tant qu'ils ne sont pas prêts ; les anciens restent en attendant. */
@Composable
private fun groups(traces: List<Trace>, content: MapContent, level: Int): Groups? {
    val size = markerSize()
    val asked = listOf(traces, content, level, size)
    val ready by produceState<Pair<Any, List<PlaceGroup>>?>(null, traces, content, level, size) {
        value = asked to withContext(Dispatchers.Default) { MapRules.groups(traces, content.values, level, content.names, size) }
    }
    return ready?.let { (of, all) -> remember(ready, asked) { Groups(all, of == asked) } }
}

@Composable
private fun Years(years: List<Int>, year: Int?, onYear: (Int?) -> Unit) {
    if (years.size < 2) return
    val label = stringResource(R.string.map_years)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup()
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(stringResource(R.string.map_all_years), year == null) { onYear(null) }
        years.forEach { Chip("$it", it == year) { onYear(it) } }
    }
}

@Composable
private fun MapWithPanel(
    camera: MapCamera,
    traces: List<Trace>,
    content: MapContent,
    regions: List<Region>?,
    shown: PlaceGroup?,
    held: Place?,
    onOpen: (String?) -> Unit,
    onHold: (Place) -> Unit,
    panel: @Composable (Modifier) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val (width, height) = maxWidth.value.toDouble() to maxHeight.value.toDouble()
        val most = maxHeight * PANEL
        fun fit() {
            val places = traces.map { it.place }
            camera.move(MapRules.fit(places, width, height, closest = closest(13.0, places, regions.orEmpty())))
        }
        // Les régions d'abord : elles disent jusqu'où zoomer.
        LaunchedEffect(regions != null) { if (regions != null && !camera.placed) fit() }
        val groups = groups(traces, content, MapRules.levelOf(camera.view.zoom))?.all.orEmpty()
        val markers = markers(groups, shown) + listOfNotNull(held?.let { heldMarker(it) })
        // Rien avant d'avoir lu les régions et cadré les lieux : la carte ne se dessine qu'une fois.
        if (regions != null && camera.placed) {
            Described(R.string.map_description) {
                app.mapSurface.Show(
                    camera = camera,
                    markers = markers,
                    towns = townsIn(camera, width, height, regions),
                    regions = regions,
                    onTap = { key ->
                        if (key == HELD) return@Show
                        onOpen(key)
                        val touched = groups.find { it.key == key }
                        if (touched != null) MapRules.reveal(camera.view, touched.marker, height, most.value.toDouble()).let { if (it != camera.view) camera.move(it) }
                    },
                    onHold = {
                        onHold(it)
                        MapRules.reveal(camera.view, it, height, most.value.toDouble()).let { to -> if (to != camera.view) camera.move(to) }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Surface(Modifier.align(Alignment.TopEnd).padding(10.dp), shape = ButtonShape, color = PixelYearTheme.colors.surface, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
            TextButton(onClick = ::fit) { Text(stringResource(R.string.map_see_all)) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            // Au-dessus de la barre du téléphone, sauf si le panneau est déjà entre les deux.
            if (!regions.isNullOrEmpty()) Attribution(Modifier.align(Alignment.End).then(if (shown == null && held == null) Modifier.navigationBarsPadding() else Modifier))
            if (shown == null && held == null) {
                Legend(Modifier.padding(10.dp).navigationBarsPadding())
            } else {
                Surface(Modifier.fillMaxWidth().heightIn(max = most), color = PixelYearTheme.colors.background, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
                    panel(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * Jusqu'où zoomer sur [places] : [wanted] si une carte détaillée y montre des rues. Sans elle, le fond n'a que les côtes
 * et les villes, et de trop près l'écran serait vide.
 */
fun closest(wanted: Double, places: List<Place>, regions: List<Region>): Double =
    if (places.any { place -> regions.any { place in it.bounds } }) wanted else minOf(wanted, BASE_ZOOM)

/** De quoi voir quelques villes autour. */
private const val BASE_ZOOM = 10.0

/** Dit ce qu'est la carte au lecteur d'écran, qui ne voit rien de la vue native. */
@Composable
fun Described(@StringRes text: Int, map: @Composable () -> Unit) {
    val description = stringResource(text)
    Box(Modifier.fillMaxSize().semantics { contentDescription = description }) { map() }
}

/** Ce que disent la couleur d'un point et le nombre qu'il porte. */
@Composable
private fun Legend(modifier: Modifier) = Surface(modifier, shape = ButtonShape, color = PixelYearTheme.colors.background.copy(alpha = 0.92f), border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 7.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelSmall
        Text("0", style = style)
        Box(Modifier.size(72.dp, 10.dp).background(Brush.horizontalGradient(MoodGradient.stops.map { Color(it) }), RoundedCornerShape(5.dp)))
        Text("10", style = style)
        Text(stringResource(R.string.map_legend), Modifier.padding(start = 4.dp), color = PixelYearTheme.colors.mutedText, style = style)
    }
}

/** Mention exigée par la licence d'OpenStreetMap, dès qu'une carte détaillée peut se voir. */
@Composable
fun Attribution(modifier: Modifier = Modifier) = Surface(modifier, color = PixelYearTheme.colors.background.copy(alpha = 0.8f)) {
    Text(
        stringResource(R.string.map_osm),
        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        color = PixelYearTheme.colors.text,
        style = MaterialTheme.typography.labelSmall,
    )
}

/** Le point d'un appui long : sans couleur de note, puisqu'il n'y a encore rien ici. */
@Composable
private fun heldMarker(place: Place): Marker {
    val colors = PixelYearTheme.colors
    return Marker(HELD, place, "", "", MapRules.radius(2), colors.background.toArgb(), colors.text.toArgb(), colors.text.toArgb(), open = true)
}

private const val HELD = "held"

@Composable
private fun markers(groups: List<PlaceGroup>, shown: PlaceGroup?): List<Marker> {
    val edge = PixelYearTheme.colors.background.toArgb()
    val neutral = PixelYearTheme.colors.mutedText.toArgb()
    val openEdge = PixelYearTheme.colors.text.toArgb()
    val size = markerSize()
    val colors = groups.associate { it.key to it.average?.let { score -> scoreColors(score) } }
    return remember(groups, shown?.key, edge, size) {
        groups.map { group ->
            val color = colors[group.key]
            val open = group.key == shown?.key
            Marker(
                key = group.key,
                place = group.marker,
                count = if (group.days.size < 2) "" else "${group.days.size}",
                score = group.average?.let(Score::format).orEmpty(),
                radius = MapRules.radius(group.days.size) * size,
                color = color?.background?.toArgb() ?: neutral,
                ink = color?.ink?.toArgb() ?: edge,
                edge = if (open) openEdge else edge,
                open = open,
            )
        }
    }
}

/** Les villes à écrire, sauf là où une région détaillée donne déjà les siennes. */
@Composable
fun townsIn(camera: MapCamera, width: Double, height: Double, regions: List<Region>): List<Town> {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val view = camera.view
    val towns by produceState(emptyList<Town>(), view, width, height, regions) {
        val detailed = if (view.zoom >= REGION_TOWNS) regions.map { it.bounds } else emptyList()
        value = app.places.townsIn(MapRules.bounds(view, width, height), TOWN_COUNT) { town ->
            isWritable(town.name) && detailed.none { town.place in it }
        }
    }
    return towns
}

/** Part de l'écran que le panneau peut prendre : la carte reste visible au-dessus. */
private const val PANEL = 0.6f
private const val TOWN_COUNT = 60
private const val REGION_TOWNS = 8.0

@Composable
private fun PlaceList(groups: List<PlaceGroup>, today: LocalDate, onOpen: (String) -> Unit) {
    val sorted = remember(groups) { groups.sortedWith(compareByDescending<PlaceGroup> { it.days.size }.thenByDescending { it.days.firstOrNull()?.date }) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        items(sorted, key = { it.key }) { group -> PlaceRow(group, today) { onOpen(group.key) } }
        item { Box(Modifier.navigationBarsPadding()) }
    }
}
