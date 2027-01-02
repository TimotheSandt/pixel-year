package fr.timothesandt.pixelyear.ui.map

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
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
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.decodeInfo
import fr.timothesandt.pixelyear.data.mapContent
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.NameLayout
import fr.timothesandt.pixelyear.domain.NameToPlace
import fr.timothesandt.pixelyear.domain.Obstacles
import fr.timothesandt.pixelyear.domain.PaintSpots
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceGroup
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScreenBox
import fr.timothesandt.pixelyear.domain.ScreenPoint
import fr.timothesandt.pixelyear.domain.Side
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.domain.Zone
import fr.timothesandt.pixelyear.domain.ZoneEntry
import fr.timothesandt.pixelyear.domain.ZoneKind
import fr.timothesandt.pixelyear.domain.ZoneRules
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.place.PlaceUndo
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.min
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
        mapContent(records, periods, photos, places, read, settings.dayEnd, today, ZoneId.systemDefault(), names, settings.thresholds)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        app.regions.load()
    }
}

/** Ce que la carte ouvre ailleurs. [day] reçoit le jour et s'il est déjà noté. */
class MapLinks(
    val day: (date: LocalDate, rated: Boolean) -> Unit,
    val moment: (date: LocalDate, id: Long) -> Unit,
    val period: (PeriodRecord) -> Unit,
    val media: (MapMedia) -> Unit,
    /** Mettre plusieurs journées à ce lieu. */
    val apply: (Place) -> Unit,
    val background: () -> Unit,
)

/**
 * Les endroits où la personne a vécu ses journées, en taches de peinture, et dessous ce qui s'est passé dans la partie
 * visible. Le retour depuis une journée rend la carte telle qu'elle était, panneau compris.
 */
@Composable
fun MapScreen(today: LocalDate, links: MapLinks, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model: MapViewModel = viewModel(factory = viewModelFactory { initializer { MapViewModel(app) } })
    val loaded by model.content.collectAsStateWithLifecycle()
    val regions by app.regions.all.collectAsStateWithLifecycle()
    // Tout ce qui doit survivre à un retour se déclare avant le chargement.
    val camera = rememberMapCamera(MapRules.WORLD_VIEW)
    val zoneState = rememberZoneState()
    var asList by rememberSaveable { mutableStateOf(false) }
    var chosenYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    // Un lieu montré d'un appui long ou par la recherche, et un endroit dont on corrige le point.
    var held by rememberSaveable(stateSaver = HeldSaver) { mutableStateOf<Place?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var correcting by rememberSaveable { mutableStateOf(false) }

    // Une année qui n'a plus rien, après un import par exemple, ramène à toutes.
    val year = chosenYear?.takeIf { it in loaded?.years.orEmpty() }
    val places = loaded?.let { places(it, year) }
    val shown = places?.all?.find { it.key == opened }
    // Disparu avec l'année choisie, ou retiré entre-temps.
    LaunchedEffect(places, opened) { if (places != null && places.isCurrent && shown == null) opened = null }
    fun move(to: Place) {
        shown?.let { app.places.moveAll(it.notes, to, it.place, keepName = it.files.isNotEmpty()) }
        opened = null
        correcting = false
    }
    if (correcting && shown != null) {
        PickPlace(R.string.place_correct_title, { MapView(shown.place, PRECISE_ZOOM) }, null, { correcting = false }, ::move)
        return
    }
    if (searching) {
        SearchPlaces(camera.view.center.takeIf { camera.placed && camera.view.zoom > FAR }, { searching = false }) { place, zoom ->
            searching = false
            asList = false
            opened = null
            held = place
            camera.move(MapView(place, closest(zoom, listOf(place), regions.orEmpty(), app.onlineMap.state.value.isLive)))
        }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        MapHeader(loaded?.years.orEmpty(), year, onBack, { searching = true }) { chosenYear = it }
        val content = loaded ?: return@Column
        BackHandler(shown != null) { opened = null }
        BackHandler(held != null) { held = null }
        PlaceUndo(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        val all = places?.all.orEmpty()
        val edit = PlaceEdit({ correcting = true }, all, ::move)
        when {
            content.traces.isEmpty() -> Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(stringResource(R.string.map_empty), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = links.background) { Text(stringResource(R.string.map_background)) }
            }
            asList && shown != null -> PlacePanel(shown, content, today, edit, { opened = null }, links.day, links.media, Modifier.fillMaxSize())
            asList -> Column {
                PlaceList(all, today, Modifier.weight(1f)) { opened = it }
                BottomBar(all) { asList = false }
            }
            else -> MapWithPanels(
                camera, content, all, year, regions, MapChoice(shown, held), zoneState, today, links,
                onList = { asList = true },
                onOpen = {
                    opened = it
                    held = null
                },
                onHold = {
                    held = it
                    opened = null
                },
            ) { PlacePanel(checkNotNull(shown), content, today, edit, { opened = null }, links.day, links.media, it) }
        }
    }
}

private val HeldSaver = listSaver<Place?, Double>(
    save = { if (it == null) emptyList() else listOf(it.latitude, it.longitude) },
    restore = { if (it.isEmpty()) null else Place(it[0], it[1]) },
)

/** [isCurrent] faux : ce sont encore ceux d'avant, montrés en attendant les nouveaux. */
private class Places(val all: List<PlaceGroup>, val isCurrent: Boolean)

/** Les endroits de [year], calculés hors du fil de l'interface. Nul tant qu'ils ne sont pas prêts. */
@Composable
private fun places(content: MapContent, year: Int?): Places? {
    val asked = content to year
    val ready by produceState<Pair<Any, List<PlaceGroup>>?>(null, content, year) {
        value = asked to withContext(Dispatchers.Default) { MapRules.places(content.tracesOf(year), content.values, content.names.keys, content::isMemorable) }
    }
    return ready?.let { (of, all) -> remember(ready, asked) { Places(all, of == asked) } }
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

/** « 19 endroits, 289 jours placés », et de quoi revenir à la carte. */
@Composable
private fun BottomBar(places: List<PlaceGroup>, onMap: () -> Unit) {
    val days = remember(places) { places.flatMap { group -> group.days.map { it.date } }.distinct().size }
    Surface(color = PixelYearTheme.colors.background) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.map_places, places.size, places.size) + ", " + pluralStringResource(R.plurals.map_placed_days, days, days),
                Modifier.weight(1f),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onMap) { Text(stringResource(R.string.map_open)) }
        }
    }
}

/** Un bouton posé sur la carte. */
@Composable
private fun MapButton(@DrawableRes icon: Int, @StringRes text: Int, onClick: () -> Unit) =
    Surface(shape = ButtonShape, color = PixelYearTheme.colors.surface, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        IconButton(onClick = onClick) { Icon(painterResource(icon), stringResource(text), Modifier.size(22.dp)) }
    }

/** Ce que la personne regarde de près : un endroit, ou un lieu où il n'y a encore rien. */
private data class MapChoice(val shown: PlaceGroup?, val held: Place?)

@Composable
private fun MapWithPanels(
    camera: MapCamera,
    content: MapContent,
    all: List<PlaceGroup>,
    year: Int?,
    regions: List<Region>?,
    choice: MapChoice,
    zoneState: ZoneState,
    today: LocalDate,
    links: MapLinks,
    onList: () -> Unit,
    onOpen: (String?) -> Unit,
    onHold: (Place) -> Unit,
    placePanel: @Composable (Modifier) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val (shown, held) = choice
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val (width, height) = maxWidth.value.toDouble() to maxHeight.value.toDouble()
        val most = maxHeight * PANEL
        val stops = ZoneStop.entries.map { maxHeight * it.part }
        // Tiré jusqu'en haut, le panneau sert à lire : la liste ne se vide pas parce qu'il cache la carte.
        val hidden = (if (zoneState.stop == ZoneStop.LOW) stops[0] else stops[1]).value.toDouble()
        fun fit() {
            val known = content.tracesOf(year).map { it.place }
            val low = stops[0].value.toDouble()
            // Cadré au-dessus du panneau.
            zoneState.stop = ZoneStop.LOW
            camera.move(MapRules.shift(MapRules.fit(known, width, height - low, NAME_ROOM, SPOT_ROOM, MapRules.farthest(height), closest(13.0, known, regions.orEmpty(), app.onlineMap.state.value.isLive)), low / 2))
        }
        // Les régions d'abord : elles disent jusqu'où zoomer.
        LaunchedEffect(regions != null) { if (regions != null && !camera.placed) fit() }
        // Rien avant d'avoir lu les régions et cadré les lieux : la carte ne se dessine qu'une fois.
        if (regions == null || !camera.placed) return@BoxWithConstraints
        val bounds = remember(camera.view, width, height, hidden) { MapRules.bounds(camera.view, width, height, hidden) }
        val zone by produceState<Zone?>(null, content, year, bounds) { value = withContext(Dispatchers.Default) { ZoneRules.inside(content.entries, bounds, year) } }
        val names = names(all, content, camera.view.zoom)
        val quotes = if (shown != null || held != null) Quotes() else quotes(zone, all, content, camera.view, width, height, hidden, today)
        val sides = sides(all, names, quotes, camera.view, width, height)
        val spots = spots(all, names, sides, shown)
        val picture = remember(spots, quotes, held) { MapPicture(spots, quotes.drawn, held) }
        fun reveal(place: Place) = MapRules.reveal(camera.view, place, height, most.value.toDouble()).let { if (it != camera.view) camera.move(it) }
        fun openSpot(key: String?) {
            onOpen(key)
            all.find { it.key == key }?.let { reveal(it.place) }
        }
        Described(R.string.map_description) {
            app.mapSurface.Show(
                camera = camera,
                picture = picture,
                towns = freeTowns(townsIn(camera, width, height, regions), names, sides, quotes, held, camera.view, width, height),
                regions = regions,
                touch = MapTouch(
                    onSpot = ::openSpot,
                    onQuote = { key -> zone?.entries?.find { it.key == key }?.let { openEntry(it, content, links) } },
                    onHold = {
                        onHold(it)
                        reveal(it)
                    },
                ),
                modifier = Modifier.fillMaxSize(),
            )
        }
        SpokenSpots(all, names, camera.view, width, height, hidden, ::openSpot)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            if (shown == null && held == null && zoneState.stop != ZoneStop.HIGH) {
                Column(Modifier.align(Alignment.End).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapButton(R.drawable.ic_layers, R.string.map_background, links.background)
                    MapButton(R.drawable.ic_fit, R.string.map_see_all, ::fit)
                }
            }
            if (regions.isNotEmpty()) Attribution(Modifier.align(Alignment.End))
            OnlineMention(Modifier.align(Alignment.End))
            if (shown == null && held == null) {
                ZonePanel(zone, content, zoneState, stops, today, links, onList, ::fit)
            } else {
                Surface(Modifier.fillMaxWidth().heightIn(max = most), color = PixelYearTheme.colors.background, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
                    if (held != null) HeldPanel(held, { links.apply(held) }, { onOpen(null) }, Modifier.fillMaxWidth()) else placePanel(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Ouvre ce qui s'est passé : la journée, le moment, la période ou la photo elle-même. */
internal fun openEntry(entry: ZoneEntry, content: MapContent, links: MapLinks) {
    when (entry.kind) {
        ZoneKind.DAY -> LocalDate.parse(entry.id).let { links.day(it, content.values[it] != null) }
        ZoneKind.MOMENT -> links.moment(checkNotNull(entry.date), entry.id.toLong())
        ZoneKind.PERIOD -> content.periods[entry.id.toLong()]?.let(links.period)
        ZoneKind.MEDIA -> content.media[entry.id]?.let(links.media)
    }
}

/**
 * Chaque tache de l'écran, pour un lecteur d'écran : la carte native ne lui dit rien. Ne prend aucun toucher, qui va à la
 * carte dessous.
 */
@Composable
private fun SpokenSpots(all: List<PlaceGroup>, names: SpotNames, view: MapView, width: Double, height: Double, hidden: Double, onOpen: (String) -> Unit) {
    val near = remember(all, view, width, height, hidden) {
        all.map { it to MapRules.onScreen(view, it.place, width, height) }
            .filter { (_, at) -> at.first in 0.0..width && at.second in 0.0..height - hidden }.sortedByDescending { it.first.days.size }.take(MOST_SPOKEN)
    }
    val side = PaintSpots.TOUCH.dp
    near.forEach { (group, at) ->
        val days = pluralStringResource(R.plurals.map_days, group.days.size, group.days.size)
        val mean = group.average?.let { stringResource(R.string.map_spoken_average, Score.format(it)) } ?: stringResource(R.string.map_no_score)
        val description = listOfNotNull(names.spoken[group.key] ?: group.place.format(), mean, days, if (group.memorable) stringResource(R.string.map_memorable) else null).joinToString(", ")
        Box(
            Modifier.offset(at.first.dp - side / 2, at.second.dp - side / 2).size(side).semantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    onOpen(group.key)
                    true
                }
            },
        )
    }
}

/** Autour de tous les endroits, en dp : une tache entière, et son nom sur le côté. */
private const val NAME_ROOM = 68.0
private const val SPOT_ROOM = 44.0

private const val MOST_SPOKEN = 30

/**
 * Jusqu'où zoomer sur [places] : [wanted] si une carte détaillée ou [online] y montre des rues. Sans elles, le fond n'a que les côtes
 * et les villes, et de trop près l'écran serait vide.
 */
fun closest(wanted: Double, places: List<Place>, regions: List<Region>, online: Boolean = false): Double =
    if (online || places.any { place -> regions.any { place in it.bounds } }) wanted else minOf(wanted, BASE_ZOOM)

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

/** [written] : à côté des taches, par leur clé. [spoken] : pour toutes, au lecteur d'écran. */
private class SpotNames(val written: Map<String, String> = emptyMap(), val spoken: Map<String, String> = emptyMap())

/**
 * De loin, la grande ville, jamais un quartier, une seule fois et pour l'endroit le plus fréquenté. De près, le nom que la personne a donné : dix
 * taches d'une même ville n'en portent pas dix fois le nom.
 */
@Composable
private fun names(all: List<PlaceGroup>, content: MapContent, zoom: Double): SpotNames {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val far = zoom < CITY_NAME_ZOOM
    val least = leastPeople(zoom)
    val cities by produceState(emptyMap<String, String>(), all) { value = all.mapNotNull { group -> app.places.cityNear(group.place)?.let { group.key to it.name } }.toMap() }
    val large by produceState(emptyMap<String, String>(), all, least) { value = all.mapNotNull { group -> app.places.largeCityNear(group.place, least)?.let { group.key to it.name } }.toMap() }
    return remember(all, content, cities, large, far) {
        val own = all.mapNotNull { group -> content.names[group.place]?.let { group.key to it } }.toMap()
        val used = HashSet<String>()
        val cityOnce = all.sortedByDescending { it.days.size }.mapNotNull { group -> large[group.key]?.takeIf(used::add)?.let { group.key to it } }.toMap()
        SpotNames((if (far) cityOnce else own).filterValues(::isWritable), cities + own)
    }
}

@Composable
private fun spots(all: List<PlaceGroup>, names: SpotNames, sides: Map<String, Pair<Side, ScreenBox>>, shown: PlaceGroup?): List<MapSpot> = remember(all, names.written, sides, shown?.key) {
    all.map { group ->
        MapSpot(
            key = group.key,
            place = group.place,
            days = group.days.size,
            name = names.written[group.key].orEmpty(),
            side = sides[group.key]?.first,
            score = group.average,
            usual = PaintSpots.radius(group.days.size, group.memorable),
            open = group.key == shown?.key,
        )
    }
}

/** La place que prend un nom écrit en [size] dp, à peu près : la carte coupe les lignes elle-même. */
private fun nameSize(name: String, size: Double): Pair<Double, Double> {
    val long = name.length * size * LETTER
    val widest = size * NAME_EMS
    return min(long, widest) to size * LINE * ceil(long / widest)
}

/** Le rayon du repère d'un lieu désigné, en dp. */
private const val HELD_ROOM = 11.0
private const val LETTER = 0.58
private const val LINE = 1.3

/** Les noms des endroits, chacun du côté où il ne touche ni étiquette, ni pointe, ni autre nom. */
@Composable
private fun sides(all: List<PlaceGroup>, names: SpotNames, quotes: Quotes, view: MapView, width: Double, height: Double): Map<String, Pair<Side, ScreenBox>> {
    val scale = LocalDensity.current.fontScale.toDouble().coerceIn(1.0, MOST_TEXT)
    return remember(all, names, quotes, view, width, height, scale) {
        val asked = all.filter { it.key in names.written }.sortedByDescending { it.days.size }.map { group ->
            val (x, y) = MapRules.onScreen(view, group.place, width, height)
            val (wide, high) = nameSize(names.written.getValue(group.key), NAME_SIZE * scale)
            NameToPlace(group.key, ScreenPoint(x, y), PaintSpots.radiusAt(PaintSpots.radius(group.days.size, group.memorable), view.zoom), wide, high)
        }
        NameLayout.place(asked, Obstacles(quotes.placed.map { it.box }, quotes.placed))
    }
}

/** Les villes du fond, sans celles qu'une tache nomme déjà, ni celles qui toucheraient une étiquette, une pointe ou un nom. */
@Composable
private fun freeTowns(towns: List<Town>, names: SpotNames, sides: Map<String, Pair<Side, ScreenBox>>, quotes: Quotes, held: Place?, view: MapView, width: Double, height: Double): List<Town> {
    val scale = LocalDensity.current.fontScale.toDouble().coerceIn(1.0, MOST_TEXT)
    return remember(towns, names, sides, quotes, held, view, width, height, scale) {
        val pin = held?.let { MapRules.onScreen(view, it, width, height) }?.let { (x, y) -> ScreenBox(x, y, x, y).grown(HELD_ROOM) }
        val obstacles = Obstacles(quotes.placed.map { it.box } + sides.values.map { it.second } + listOfNotNull(pin), quotes.placed)
        towns.filter { town ->
            val (x, y) = MapRules.onScreen(view, town.place, width, height)
            val (wide, high) = nameSize(town.name, TOWN_SIZE * scale)
            town.name !in names.written.values && obstacles.leave(ScreenBox(x - wide / 2, y - high / 2, x + wide / 2, y + high / 2))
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
        val least = leastPeople(view.zoom)
        val found = app.places.townsIn(MapRules.bounds(view, width, height), TOWN_COUNT) { town ->
            town.people >= least && isWritable(town.name) && detailed.none { town.place in it }
        }
        // De loin, une banlieue ou un quartier s'efface devant la grande ville d'à côté.
        value = if (view.zoom >= CITY_NAME_ZOOM) found else buildList {
            found.sortedByDescending { it.people }.forEach { town -> if (none { PlaceRules.distance(it.place, town.place) < SUBURB }) add(town) }
        }
    }
    return towns
}

/** De plus en plus petites en s'approchant, en centaines d'habitants. */
private fun leastPeople(zoom: Double): Int = if (zoom < 4) 3000 else if (zoom < 6) 500 else if (zoom < CITY_NAME_ZOOM) 50 else 0

/** Jusqu'où une grande ville cache les noms voisins, vue de loin, en mètres. */
private const val SUBURB = 15_000.0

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
