package fr.timothesandt.pixelyear.ui.map

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import fr.timothesandt.pixelyear.domain.PointSize
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.domain.Trace
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.place.PlaceUndo
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.DarkPixelYearColors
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
    var searching by rememberSaveable { mutableStateOf(false) }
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
    if (searching) {
        SearchPlaces(camera.view.center.takeIf { camera.placed && camera.view.zoom > FAR }, { searching = false }) { place, zoom ->
            searching = false
            asList = false
            opened = null
            held = place
            camera.move(MapView(place, closest(zoom, listOf(place), regions.orEmpty())))
        }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // Une année qui n'a plus rien, après un import par exemple, ramène à toutes.
        val year = chosenYear?.takeIf { it in loaded?.years.orEmpty() }
        MapHeader(loaded?.years.orEmpty(), year, onBack, { searching = true }) { chosenYear = it }
        val content = loaded ?: return@Column
        val traces = remember(content, year) { content.tracesOf(year) }
        // Le panneau garde le regroupement du moment où il s'est ouvert, même si on zoome ensuite.
        val around = opened?.let { groups(traces, content, MapRules.levelOf(it)) }
        val shown = around?.all?.find { it.key == opened }
        // Disparu avec l'année choisie, ou retiré entre-temps.
        LaunchedEffect(around, opened) { if (around != null && around.isCurrent && shown == null) opened = null }
        BackHandler(shown != null) { opened = null }
        BackHandler(held != null) { held = null }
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
            asList -> Column {
                val all = groups(traces, content, MapRules.LIST_LEVEL)?.all.orEmpty()
                PlaceList(all, today, Modifier.weight(1f)) { opened = it }
                BottomBar(all, R.string.map_open) { asList = false }
            }
            else -> MapWithPanel(
                camera, traces, content, regions, shown, held, onBackground,
                onList = {
                    asList = true
                    held = null
                },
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
        value = asked to withContext(Dispatchers.Default) { MapRules.groups(traces, content.values, level, content.names.keys.toList(), size) }
    }
    return ready?.let { (of, all) -> remember(ready, asked) { Groups(all, of == asked) } }
}

/** Retour, recherche et année : tout ce qui choisit quoi montrer. */
@Composable
private fun MapHeader(years: List<Int>, year: Int?, onBack: () -> Unit, onSearch: () -> Unit, onYear: (Int?) -> Unit) {
    val colors = PixelYearTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack)
        Surface(onClick = onSearch, modifier = Modifier.weight(1f), shape = ButtonShape, color = colors.surface, border = BorderStroke(1.dp, colors.line)) {
            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = colors.mutedText)
                Text(stringResource(R.string.map_search), color = colors.mutedText, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (years.size > 1) YearMenu(years, year, onYear)
    }
}

@Composable
private fun YearMenu(years: List<Int>, year: Int?, onYear: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.map_years)
    val all = stringResource(R.string.map_all_years)
    Box {
        TextButton(onClick = { open = true }, Modifier.semantics { stateDescription = label }) { Text(year?.toString() ?: all, maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            (listOf(null) + years).forEach { choice ->
                DropdownMenuItem({ Text(choice?.toString() ?: all, fontWeight = if (choice == year) FontWeight.Bold else FontWeight.Normal) }, {
                    open = false
                    onYear(choice)
                })
            }
        }
    }
}

/** « 19 endroits, 289 jours placés », et de quoi passer de la carte à la liste. */
@Composable
private fun BottomBar(places: List<PlaceGroup>, @StringRes other: Int, onOther: () -> Unit) {
    val days = remember(places) { places.flatMap { group -> group.days.map { it.date } }.distinct().size }
    Surface(color = PixelYearTheme.colors.background) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.map_places, places.size, places.size) + ", " + pluralStringResource(R.plurals.map_placed_days, days, days),
                Modifier.weight(1f),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onOther) { Text(stringResource(other)) }
        }
    }
}

/** Un bouton posé sur la carte. */
@Composable
private fun MapButton(@DrawableRes icon: Int, @StringRes text: Int, onClick: () -> Unit) =
    Surface(shape = ButtonShape, color = PixelYearTheme.colors.surface, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        IconButton(onClick = onClick) { Icon(painterResource(icon), stringResource(text), Modifier.size(22.dp)) }
    }

@Composable
private fun MapWithPanel(
    camera: MapCamera,
    traces: List<Trace>,
    content: MapContent,
    regions: List<Region>?,
    shown: PlaceGroup?,
    held: Place?,
    onBackground: () -> Unit,
    onList: () -> Unit,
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
        val labels = labels(groups, content, MapRules.levelOf(camera.view.zoom))
        val markers = markers(groups, labels, shown) + listOfNotNull(held?.let { heldMarker(it) })
        // Rien avant d'avoir lu les régions et cadré les lieux : la carte ne se dessine qu'une fois.
        if (regions != null && camera.placed) {
            Described(R.string.map_description) {
                app.mapSurface.Show(
                    camera = camera,
                    markers = markers,
                    // Un nom déjà écrit à côté d'un point ne s'écrit pas deux fois.
                    towns = townsIn(camera, width, height, regions).let { all -> remember(all, labels) { all.filter { it.name !in labels.values } } },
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
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            if (shown == null && held == null) {
                Column(Modifier.align(Alignment.End).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapButton(R.drawable.ic_layers, R.string.map_background, onBackground)
                    MapButton(R.drawable.ic_fit, R.string.map_see_all, ::fit)
                }
            }
            if (!regions.isNullOrEmpty()) Attribution(Modifier.align(Alignment.End))
            if (shown == null && held == null) {
                BottomBar(groups(traces, content, MapRules.LIST_LEVEL)?.all.orEmpty(), R.string.map_as_list, onList)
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
    return Marker(HELD, place, 0, "", "", PointSize.side(PointSize.BIG), colors.background.toArgb(), colors.text.toArgb(), open = true)
}

private const val HELD = "held"

/**
 * Les noms à écrire à côté des points, par leur clé : celui que la personne a donné, sinon, vu de loin, la ville, une
 * seule fois et pour l'endroit le plus fréquenté. De près, dix points d'une même ville n'en portent pas dix fois le nom.
 */
@Composable
private fun labels(groups: List<PlaceGroup>, content: MapContent, level: Int): Map<String, String> {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val labels by produceState(emptyMap<String, String>(), groups, content) {
        val used = HashSet<String>()
        value = buildMap {
            groups.sortedByDescending { it.days.size }.forEach { group ->
                val own = content.names[group.place]
                val name = own ?: if (level < MapRules.levelOf(SCORE_ZOOM)) app.places.cityNear(group.place)?.name else null
                if (name != null && isWritable(name) && (used.add(name) || own != null)) put(group.key, name)
            }
        }
    }
    return labels
}

@Composable
private fun markers(groups: List<PlaceGroup>, labels: Map<String, String>, shown: PlaceGroup?): List<Marker> {
    val colors = PixelYearTheme.colors
    // Le contraire du fond : blanc la nuit, presque noir le jour.
    val edge = if (isSystemInDarkTheme()) Color.White.toArgb() else DarkPixelYearColors.background.toArgb()
    val neutral = colors.mutedText.toArgb()
    val size = markerSize()
    return remember(groups, labels, shown?.key, edge, size) {
        groups.map { group ->
            Marker(
                key = group.key,
                place = group.marker,
                days = group.days.size,
                name = labels[group.key].orEmpty(),
                score = group.average?.let(Score::format).orEmpty(),
                side = PointSize.side(group.days.size) * size,
                color = group.average?.let(MoodGradient::colorOf) ?: neutral,
                edge = edge,
                open = group.key == shown?.key,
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
private fun PlaceList(groups: List<PlaceGroup>, today: LocalDate, modifier: Modifier, onOpen: (String) -> Unit) {
    val sorted = remember(groups) { groups.sortedWith(compareByDescending<PlaceGroup> { it.days.size }.thenByDescending { it.days.firstOrNull()?.date }) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        items(sorted, key = { it.key }) { group -> PlaceRow(group, today) { onOpen(group.key) } }
    }
}
