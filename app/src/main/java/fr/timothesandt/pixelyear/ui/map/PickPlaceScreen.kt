package fr.timothesandt.pixelyear.ui.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.place.countryName
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.util.Locale

/** Choisir à la main le lieu d'une journée ou d'un moment, même passés : la carte glisse sous une épingle, ou on cherche une ville. */
@Composable
fun PickPlaceScreen(target: PlaceTarget, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val regions by app.regions.all.collectAsStateWithLifecycle()
    val camera = rememberMapCamera(MapRules.WORLD_VIEW)
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        app.regions.load()
        // Les régions d'abord : elles disent jusqu'où zoomer.
        val known = app.regions.all.filterNotNull().first()
        if (!camera.placed) camera.move(startOf(app, target).let { it.copy(zoom = closest(it.zoom, listOf(it.center), known)) })
        app.places.prepareSearch()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(R.string.pick_place_title, onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(LONGEST_QUERY) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            label = { Text(stringResource(R.string.pick_place_search)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.pick_place_clear), Modifier.size(18.dp)) }
                }
            },
            singleLine = true,
            shape = ButtonShape,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
        )
        if (query.isNotBlank()) {
            Towns(query, Modifier.weight(1f)) { town ->
                camera.move(MapView(town.place, closest(TOWN_ZOOM, listOf(town.place), regions.orEmpty())))
                query = ""
                focus.clearFocus()
            }
            return@Column
        }
        // Rien tant qu'on ne sait pas d'où partir : la carte sauterait, et le bouton choisirait un lieu au hasard.
        if (!camera.placed) return@Column
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            regions?.let {
                Described(R.string.pick_place_map) {
                    app.mapSurface.Show(
                        camera = camera,
                        markers = emptyList(),
                        towns = townsIn(camera, maxWidth.value.toDouble(), maxHeight.value.toDouble(), it),
                        regions = it,
                        onTap = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (it.isNotEmpty()) Attribution(Modifier.align(Alignment.BottomEnd))
            }
            // La pointe de l'épingle est en bas de son dessin : c'est elle qui est au centre.
            Icon(painterResource(R.drawable.ic_pin), null, Modifier.align(Alignment.Center).size(PIN).offset(y = -PIN / 2), tint = PixelYearTheme.colors.text)
        }
        Chosen(camera.view.center, settled = !camera.moving) {
            app.places.choose(target, camera.view.center)
            onBack()
        }
    }
}

@Composable
private fun Chosen(place: Place, settled: Boolean, onChoose: () -> Unit) {
    val label = rememberPlaceLabel(place, null, keep = false)
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding()) {
        Column(Modifier.padding(bottom = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(label.title ?: stringResource(R.string.pick_place_nowhere), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(place.format(), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        }
        // Pendant que la carte glisse encore, on ne sait pas quel lieu serait choisi.
        BigButton(stringResource(R.string.pick_place_choose), onChoose, enabled = settled)
    }
}

/** Les villes trouvées, avec de quoi les distinguer : leur pays et leurs habitants. */
@Composable
private fun Towns(query: String, modifier: Modifier, onPick: (Town) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val found by produceState<List<Town>?>(null, query) {
        // Le temps de finir un mot.
        delay(150)
        value = app.places.findTowns(query)
    }
    val towns = found
    if (towns != null && towns.isEmpty()) {
        Box(modifier) {
            Text(
                stringResource(R.string.pick_place_none),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 20.dp)) {
        items(towns.orEmpty()) { town ->
            Column(Modifier.fillMaxWidth().clickable { onPick(town) }.heightIn(min = 56.dp).padding(vertical = 8.dp)) {
                Text(town.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(people(town), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(color = PixelYearTheme.colors.line)
        }
    }
}

@Composable
private fun people(town: Town): String {
    val country = countryName(town.country)
    return if (town.people > 0) stringResource(R.string.pick_place_people, country, "%,d".format(Locale.FRENCH, town.people * 100)) else country
}

/** D'abord le lieu à changer, sinon une photo du jour, sinon le dernier lieu connu, sinon le monde. */
private suspend fun startOf(app: PixelYearApplication, target: PlaceTarget): MapView {
    val dao = app.database.placeDao()
    val own = if (target.momentId != null) dao.findMoment(target.momentId) else dao.findDay(target.date)
    own?.place?.let { return MapView(it, PRECISE_ZOOM) }
    dao.findDay(target.date)?.place?.let { return MapView(it, TOWN_ZOOM) }
    dao.observeMedia(target.date).first().firstOrNull()?.let { return MapView(Place(it.latitude, it.longitude), TOWN_ZOOM) }
    dao.findLastDay()?.place?.let { return MapView(it, AREA_ZOOM) }
    return MapRules.WORLD_VIEW
}

private val PIN = 40.dp
private const val PRECISE_ZOOM = 14.0
private const val TOWN_ZOOM = 12.0
private const val AREA_ZOOM = 9.0
private const val LONGEST_QUERY = 60
