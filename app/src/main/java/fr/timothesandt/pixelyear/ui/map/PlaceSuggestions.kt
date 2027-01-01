package fr.timothesandt.pixelyear.ui.map

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.Thumbnail
import fr.timothesandt.pixelyear.ui.place.countryName
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale

/** Ce qu'on propose avant toute frappe : les photos du jour, les endroits nommés, puis les derniers utilisés. */
private class Known(val photos: List<Pair<StoredPhoto, Place>>, val named: List<KnownPlace>, val recent: List<KnownPlace>)

@Composable
internal fun KnownPlaces(date: LocalDate?, modifier: Modifier, onPick: (Place, zoom: Double) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val loaded by produceState<Known?>(null, date) {
        val (named, recent) = app.places.known().partition { it.name != null }
        value = Known(if (date == null) emptyList() else photosOf(app, date), named, recent)
    }
    val known = loaded
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
        if (known == null) return@LazyColumn
        section(R.string.pick_place_photos, known.photos) { (photo, place) ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(place, PRECISE_ZOOM) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnail(ShownPhoto(photo), 52.dp)
                Names(rememberPlaceLabel(place, null, keep = false).title ?: place.format(), place.format())
            }
        }
        section(R.string.pick_place_mine, known.named) { KnownRow(it, onPick) }
        section(R.string.pick_place_recent, known.recent) { KnownRow(it, onPick) }
        item { Hint(R.string.pick_place_hint) }
    }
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

/** Ce qui répond à [query] : des coordonnées, mes endroits, puis les villes et les quartiers, près de [around] d'abord. */
@Composable
internal fun SearchResults(query: String, around: Place?, modifier: Modifier, onPick: (Place, zoom: Double) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val point = Coordinates.parse(query)
    val mine by produceState(emptyList<KnownPlace>(), query) {
        val key = PlaceSearch.keyOf(query)
        value = if (key.isEmpty()) emptyList() else app.places.known().filter { known -> known.name?.let { " $key" in " ${PlaceSearch.keyOf(it)}" } == true }
    }
    val towns by produceState<List<FoundTown>?>(null, query) {
        // Le temps de finir un mot.
        delay(150)
        value = if (point != null) emptyList() else app.places.findTowns(query, around)
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
        if (point != null) {
            item {
                Heading(R.string.pick_place_coordinates)
                Line(point.format(), rememberPlaceLabel(point, null, keep = false).title.orEmpty()) { onPick(point, PRECISE_ZOOM) }
            }
            return@LazyColumn
        }
        section(R.string.pick_place_mine, mine) { KnownRow(it, onPick) }
        val found = towns
        if (found != null && found.isNotEmpty() && mine.isNotEmpty()) item { Heading(R.string.pick_place_towns) }
        items(found.orEmpty()) { town ->
            Line(listOfNotNull(town.town.name, town.alias?.let { "($it)" }).joinToString(" "), describe(town)) {
                onPick(town.town.place, if (town.isQuarter) QUARTER_ZOOM else TOWN_ZOOM)
            }
            HorizontalDivider(color = PixelYearTheme.colors.line)
        }
        if (found != null && found.isEmpty() && mine.isEmpty()) item { Hint(R.string.pick_place_none, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }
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
        if (town.people > 0) stringResource(R.string.pick_place_people, "%,d".format(Locale.FRENCH, town.people * 100)) else null,
    ).joinToString(" · ")
}

@Composable
private fun Line(title: String, detail: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 8.dp),
    verticalArrangement = Arrangement.Center,
) { Names(title, detail) }

@Composable
private fun Names(title: String, detail: String) = Column {
    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    if (detail.isNotEmpty()) Text(detail, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Heading(@StringRes text: Int) =
    Text(stringResource(text), Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() }, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.labelLarge)

@Composable
private fun Hint(@StringRes text: Int, modifier: Modifier = Modifier) =
    Text(stringResource(text), modifier.padding(vertical = 14.dp), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

private const val QUARTER_ZOOM = 13.5
