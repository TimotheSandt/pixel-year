package fr.timothesandt.pixelyear.ui.place

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.NotedPlace
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.City
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.place.SystemLocator
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Où une note a été donnée. [onApply] : le mettre aussi à d'autres journées. Le choisir sur la carte ([onPick]), le retirer, ou reprendre celui d'une photo de la journée. */
@Composable
fun PlaceSection(target: PlaceTarget, noted: NotedPlace?, onApply: ((Place) -> Unit)? = null, onPick: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.placeDao()
    val scope = rememberCoroutineScope()
    val photos by remember(target.date) { dao.observeMedia(target.date) }.collectAsStateWithLifecycle(emptyList())
    val place = noted?.place
    // La première qui en a un : la personne peut le retirer s'il ne convient pas.
    val fromPhoto = photos.firstOrNull()?.takeIf { noted?.source != PlaceSource.PHOTO || place == null }
    Column(Modifier.padding(top = 16.dp)) {
        Text(
            stringResource(R.string.place_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        if (place != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlaceText(noted, place, Modifier.weight(1f))
                IconButton(onClick = { scope.launch { app.places.remove(target) } }) {
                    Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.place_remove), Modifier.size(18.dp))
                }
            }
            PlaceActions(place, noted.accuracy) {
                if (onApply != null) TextButton(onClick = { onApply(place) }) { Text(stringResource(R.string.apply_place_from_day)) }
            }
        }
        PlaceUndo()
        TextButton(onClick = onPick) { Text(stringResource(if (place == null) R.string.place_pick else R.string.place_move)) }
        fromPhoto?.let { photo ->
            TextButton(onClick = { scope.launch { dao.set(target, Place(photo.latitude, photo.longitude), PlaceSource.PHOTO) } }) {
                Text(stringResource(R.string.place_from_photo))
            }
        }
    }
}

/** Le lieu et d'où il vient. */
@Composable
fun PlaceText(noted: NotedPlace, place: Place, modifier: Modifier = Modifier) {
    val origin = stringResource(
        when (noted.source) {
            PlaceSource.PHOTO -> R.string.place_origin_photo
            PlaceSource.MANUAL -> R.string.place_origin_manual
            else -> R.string.place_origin_automatic
        },
    )
    val around = noted.accuracy?.let { ", " + stringResource(R.string.place_accuracy, it.roundToInt()) }.orEmpty()
    Column(modifier) {
        val label = rememberPlaceLabel(place, noted.accuracy)
        Text(label.title ?: place.format(), style = MaterialTheme.typography.bodyMedium)
        label.address?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (label.title != null) Text(place.format(), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        Text(origin + around, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
}

/** Comment appeler un endroit : [title], nul tant qu'on n'a que ses coordonnées, et [address] si elle n'est pas déjà le titre. */
data class PlaceLabel(val title: String? = null, val address: String? = null, val named: String? = null, val hasAddress: Boolean = false)

/**
 * Le nom donné par la personne, sinon l'adresse trouvée, sinon la ville la plus proche. Jamais rien d'inventé.
 * [keep] faux : un point qu'on ne fait que survoler, dont l'adresse ne doit pas rester dans la base ni l'export.
 * [cityOnly] : plusieurs lieux à la fois, qu'un nom ou une adresse précise décrirait mal.
 */
@Composable
fun rememberPlaceLabel(place: Place, accuracy: Double?, keep: Boolean = true, cityOnly: Boolean = false): PlaceLabel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.placeDao()
    val names by remember { dao.observeNames() }.collectAsStateWithLifecycle(null)
    val spot = PlaceRules.spot(place)
    val address by remember(spot) { dao.observeAddress(spot) }.collectAsStateWithLifecycle(null)
    val city by produceState<City?>(null, spot) { value = app.places.cityNear(place) }
    val files by app.addressFiles.state.collectAsStateWithLifecycle()
    var passing by remember(spot) { mutableStateOf<String?>(null) }
    LaunchedEffect(spot, files.departments, cityOnly) {
        if (cityOnly || files.departments.isEmpty() || dao.findAddress(spot) != null) return@LaunchedEffect
        if (keep) app.places.findOnPhone(place) else passing = app.addressFiles.find(place)
    }
    // Rien avant la réponse de la base : un titre ne doit pas changer sous les yeux.
    val known = names ?: return PlaceLabel()
    val named = PlaceRules.nameAt(known, place, accuracy) { Place(it.latitude, it.longitude) }?.name
    val near = city?.let { stringResource(R.string.place_near, PlaceRules.of(it.name)) + if (it.country == "FR") "" else ", " + countryName(it.country) }
    if (cityOnly) return PlaceLabel(near)
    val exact = address?.text ?: passing
    val title = named ?: exact ?: near
    return PlaceLabel(title, (exact ?: near).takeIf { it != title }, named, exact != null)
}

/** « Italie » pour « IT ». */
internal fun countryName(code: String): String = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.FRENCH)

/** Nommer l'endroit, ou chercher son adresse. [keep] faux : rien n'est encore noté ici. */
@Composable
internal fun PlaceActions(place: Place, accuracy: Double?, keep: Boolean = true, more: @Composable () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val scope = rememberCoroutineScope()
    val label = rememberPlaceLabel(place, accuracy, keep)
    var naming by rememberSaveable { mutableStateOf(false) }
    FlowRow {
        TextButton(onClick = { naming = true }) { Text(stringResource(if (label.named == null) R.string.place_name else R.string.place_rename)) }
        more()
        if (keep && !label.hasAddress) AddressButton(place)
    }
    if (!naming) return
    var text by rememberSaveable { mutableStateOf(label.named.orEmpty()) }
    AlertDialog(
        onDismissRequest = { naming = false },
        title = { Text(stringResource(R.string.place_name_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, { text = it.take(PlaceRules.LONGEST_NAME) }, label = { Text(stringResource(R.string.place_name_hint)) }, singleLine = true)
                Text(stringResource(R.string.place_name_detail, PlaceRules.NAME_RADIUS.toInt()), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    naming = false
                    scope.launch { app.database.placeDao().rename(place, accuracy, text) }
                },
                enabled = text.isNotBlank() || label.named != null,
            ) { Text(stringResource(R.string.place_name_save)) }
        },
        dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Après une action sur plusieurs notes : ce qui a changé, et de quoi revenir en arrière. */
@Composable
fun PlaceUndo(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val change = app.places.change.collectAsStateWithLifecycle().value ?: return
    val moved = change.notes.size
    Surface(modifier.fillMaxWidth(), shape = ButtonShape, color = PixelYearTheme.colors.surface, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.place_changed, moved, moved),
                Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { app.places.undoChange() }) { Text(stringResource(R.string.place_undo)) }
            IconButton(onClick = app.places::forgetChange) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.place_undo_close), Modifier.size(18.dp)) }
        }
    }
}

/** Cherche l'adresse de [place], après avoir dit une fois que ses coordonnées sortiront du téléphone. */
@Composable
fun AddressButton(place: Place) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    if (!remember { app.addressFinder.isAvailable() }) return
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf(false) }
    var searching by remember(place) { mutableStateOf(false) }
    var missing by remember(place) { mutableStateOf(false) }
    fun search() {
        searching = true
        scope.launch {
            missing = !app.places.findAddress(place)
            searching = false
        }
    }
    TextButton(onClick = { if (app.places.online.value) search() else asking = true }, enabled = !searching) {
        Text(stringResource(if (searching) R.string.place_address_searching else R.string.place_address_find))
    }
    if (missing) {
        Text(
            stringResource(R.string.place_address_missing),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (asking) {
        OnlineAddressQuestion({ asking = false }) {
            asking = false
            app.places.setOnline(true)
            search()
        }
    }
}

/** Le seul endroit où l'app dit, avant, que des coordonnées vont sortir du téléphone. */
@Composable
fun OnlineAddressQuestion(onDismiss: () -> Unit, onAccept: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.place_online_title)) },
    text = { Text(stringResource(R.string.place_online_detail)) },
    confirmButton = { TextButton(onClick = onAccept) { Text(stringResource(R.string.place_online_accept)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** Active l'enregistrement du lieu, en demandant l'accord d'Android s'il manque. [onDone] : la personne a répondu. */
@Composable
fun rememberPlaceSwitch(onDone: () -> Unit = {}): (Boolean) -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // Refusé : rien ne se réactive tout seul, et on ne redemande pas à chaque note.
        app.places.setEnabled(answers.values.any { it })
        // Android ne montre plus la question après deux refus : il reste ses réglages.
        if (answers.values.none { it } && app.places.wasRefused) context.openAppSettings()
        if (answers.values.none { it }) app.places.markRefused()
        onDone()
    }
    return { on ->
        if (on && !app.locator.isAllowed()) {
            ask.launch(SystemLocator.PERMISSIONS)
        } else {
            app.places.setEnabled(on)
            onDone()
        }
    }
}

private fun Context.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
