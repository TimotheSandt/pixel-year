package fr.timothesandt.pixelyear.ui.map

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.domain.Coordinates
import fr.timothesandt.pixelyear.domain.FoundTown
import fr.timothesandt.pixelyear.domain.KnownPlace
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.PlaceSearch
import fr.timothesandt.pixelyear.place.SystemLocator
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.Thumbnail
import fr.timothesandt.pixelyear.ui.place.countryName
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Chercher un lieu depuis la carte, pour aller le voir. */
@Composable
fun SearchPlaces(around: Place?, onBack: () -> Unit, onPick: (Place, zoom: Double) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        app.places.prepareSearch()
    }
    DisposableEffect(Unit) { onDispose { app.places.releaseSearch() } }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            SearchField(query, { query = it }, showClear = query.isNotEmpty(), onClear = { query = "" }, Modifier.weight(1f).focusRequester(focus))
        }
        PlaceChoices(query, null, around, Modifier.weight(1f), onPick, onMap = onBack)
    }
}

@Composable
internal fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    showClear: Boolean,
    onClear: () -> Unit,
    modifier: Modifier,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
) = OutlinedTextField(
    value = query,
    onValueChange = { onQuery(it.take(LONGEST_QUERY)) },
    modifier = modifier,
    placeholder = { Text(stringResource(R.string.pick_place_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp)) },
    trailingIcon = {
        if (showClear) IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.pick_place_clear), Modifier.size(18.dp)) }
    },
    singleLine = true,
    shape = ButtonShape,
    interactionSource = interactions,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
)

/**
 * Tout ce qui peut donner un lieu, dans cet ordre : mes lieux ; les derniers utilisés, ou les villes et quartiers de
 * [query] ; puis les photos de [date], l'endroit où l'on est, et la carte elle-même. Des coordonnées passent devant tout.
 */
@Composable
internal fun PlaceChoices(query: String, date: LocalDate?, around: Place?, modifier: Modifier, onPick: (Place, zoom: Double) -> Unit, onMap: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val point = Coordinates.parse(query)
    val key = PlaceSearch.keyOf(query)
    val known by produceState<List<KnownPlace>?>(null) { value = app.places.known() }
    val photos by produceState(emptyList<Pair<StoredPhoto, Place>>(), date) { value = if (date == null) emptyList() else photosOf(app, date) }
    val towns by produceState<List<FoundTown>?>(null, query) {
        if (query.isBlank()) return@produceState
        // Le temps de finir un mot.
        delay(150)
        value = if (point != null) emptyList() else app.places.findTowns(query, around)
    }
    val online = rememberOnlineSearch(query, around)
    var more by remember(query) { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
        if (point != null) {
            item {
                Heading(R.string.pick_place_coordinates)
                Line(point.format(), rememberPlaceLabel(point, null, keep = false).title.orEmpty()) { onPick(point, PRECISE_ZOOM) }
            }
            return@LazyColumn
        }
        val (named, recent) = known.orEmpty().partition { it.name != null }
        val mine = if (key.isEmpty()) named else named.filter { " $key" in " ${PlaceSearch.keyOf(it.name.orEmpty())}" }
        section(R.string.pick_place_mine, mine) { KnownRow(it, onPick) }
        if (query.isBlank()) {
            section(R.string.pick_place_recent, recent) { KnownRow(it, onPick) }
        } else {
            val found = towns
            section(R.string.pick_place_towns, if (more) found.orEmpty() else found.orEmpty().take(FIRST_TOWNS)) { town ->
                Line(listOfNotNull(town.town.name, town.alias?.let { "($it)" }).joinToString(" "), describe(town)) {
                    onPick(town.town.place, if (town.isQuarter) QUARTER_ZOOM else TOWN_ZOOM)
                }
            }
            if (!more && found != null && found.size > FIRST_TOWNS) item { TextButton(onClick = { more = true }) { Text(stringResource(R.string.pick_place_more)) } }
            // La première recherche lit d'abord son fichier.
            if (found == null) item { Hint(R.string.pick_place_searching, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (found != null && found.isEmpty() && mine.isEmpty()) item { Hint(R.string.pick_place_none, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
        item { OnlineResults(online, onPick) }
        section(R.string.pick_place_photos, photos) { (photo, place) ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(place, PRECISE_ZOOM) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnail(ShownPhoto(photo), 52.dp)
                Names(rememberPlaceLabel(place, null, keep = false).title ?: place.format(), place.format())
            }
        }
        item { HereRow { onPick(it, PRECISE_ZOOM) } }
        item { ActionRow(R.drawable.ic_pin, stringResource(R.string.pick_place_on_map), null, onMap) }
        if (query.isBlank()) item { Hint(R.string.pick_place_hint) }
    }
}

/** L'endroit où est le téléphone, mesuré une fois et seulement quand on le demande. */
@Composable
private fun HereRow(onFound: (Place) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Int?>(null) }
    fun measure() {
        state = R.string.pick_place_here_searching
        scope.launch {
            val place = app.places.here()
            state = if (place == null) R.string.pick_place_here_missing else null
            place?.let(onFound)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.values.any { it }) measure() else state = R.string.settings_place_denied_short
    }
    ActionRow(R.drawable.ic_here, stringResource(R.string.pick_place_here), state?.let { stringResource(it) }) {
        if (state == R.string.pick_place_here_searching) return@ActionRow
        if (app.locator.isAllowed()) measure() else ask.launch(SystemLocator.PERMISSIONS)
    }
}

@Composable
internal fun ActionRow(@DrawableRes icon: Int, text: String, detail: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null, Modifier.size(22.dp), tint = PixelYearTheme.colors.text)
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Names(text, detail.orEmpty()) }
}

private fun <T> LazyListScope.section(@StringRes title: Int, all: List<T>, row: @Composable (T) -> Unit) {
    if (all.isEmpty()) return
    item { Heading(title) }
    items(all) {
        row(it)
        HorizontalDivider(color = PixelYearTheme.colors.line)
    }
}

/** Un lieu par endroit : dix photos prises à la même table n'en font qu'un. */
private suspend fun photosOf(app: PixelYearApplication, date: LocalDate): List<Pair<StoredPhoto, Place>> {
    val photos = app.database.photoDao().observe(date).first().associateBy { it.file }
    val found = mutableListOf<Pair<StoredPhoto, Place>>()
    app.database.placeDao().observeMedia(date).first().forEach { media ->
        val place = Place(media.latitude, media.longitude)
        if (found.none { PlaceRules.distance(it.second, place) < PlaceRules.NAME_RADIUS }) photos[media.file]?.let { found += it to place }
    }
    return found
}

@Composable
private fun KnownRow(known: KnownPlace, onPick: (Place, Double) -> Unit) {
    val label = rememberPlaceLabel(known.place, null, keep = false)
    val days = if (known.days > 0) pluralStringResource(R.plurals.map_days, known.days, known.days) else null
    Line(known.name ?: label.title ?: known.place.format(), listOfNotNull(label.address, days).joinToString(" · ")) { onPick(known.place, PRECISE_ZOOM) }
}

/** « Quartier de Lisbonne · Lisbonne, Portugal » ou « Texas, États-Unis · 25 000 habitants ». */
@Composable
private fun describe(found: FoundTown): String {
    val town = found.town
    val where = listOfNotNull(found.region?.takeIf { it != town.name }, countryName(town.country)).joinToString(", ")
    return listOfNotNull(
        found.near?.let { stringResource(if (found.isQuarter) R.string.pick_place_quarter else R.string.place_near, PlaceRules.of(it)) },
        if (found.isQuarter && found.near == null) stringResource(R.string.pick_place_quarter_alone) else null,
        where,
        if (found.days > 0) pluralStringResource(R.plurals.pick_place_days, found.days, found.days) else null,
        if (town.people > 0 && found.days == 0) stringResource(R.string.pick_place_people, "%,d".format(Locale.FRENCH, town.people * 100)) else null,
    ).joinToString(" · ")
}

@Composable
internal fun Line(title: String, detail: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 8.dp),
    verticalArrangement = Arrangement.Center,
) { Names(title, detail) }

@Composable
private fun Names(title: String, detail: String) = Column {
    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    if (detail.isNotEmpty()) Text(detail, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun Heading(@StringRes text: Int) =
    Text(stringResource(text), Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() }, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.labelLarge)

@Composable
internal fun Hint(@StringRes text: Int, modifier: Modifier = Modifier) =
    Text(stringResource(text), modifier.padding(vertical = 14.dp), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

private const val QUARTER_ZOOM = 13.5

/** Les suivantes attendent qu'on les demande : les autres façons de choisir restent sous la main. */
private const val FIRST_TOWNS = 8

/** De quoi coller le lien d'une autre app de cartes. */
private const val LONGEST_QUERY = 1000
