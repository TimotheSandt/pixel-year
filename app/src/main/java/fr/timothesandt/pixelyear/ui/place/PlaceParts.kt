package fr.timothesandt.pixelyear.ui.place

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.NotedPlace
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.place.SystemLocator
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Où une note a été donnée. Retirer, ou reprendre le lieu d'une photo de la journée. Rien n'apparaît tant qu'il n'y a
 * ni lieu, ni photo qui en a un.
 */
@Composable
fun PlaceSection(target: PlaceTarget, noted: NotedPlace?) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.placeDao()
    val scope = rememberCoroutineScope()
    val photos by remember(target.date) { dao.observeMedia(target.date) }.collectAsStateWithLifecycle(emptyList())
    val place = noted?.place
    // La première qui en a un : la personne peut le retirer s'il ne convient pas.
    val fromPhoto = photos.firstOrNull()?.takeIf { noted?.source != PlaceSource.PHOTO || place == null }
    if (place == null && fromPhoto == null) return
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
                IconButton(onClick = { scope.launch { dao.remove(target) } }) {
                    Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.place_remove), Modifier.size(18.dp))
                }
            }
        }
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
        Text(place.format(), style = MaterialTheme.typography.bodyMedium)
        Text(origin + around, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
}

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
