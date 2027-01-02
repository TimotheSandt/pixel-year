package fr.timothesandt.pixelyear.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.download.DownloadFailure
import fr.timothesandt.pixelyear.download.Downloadable
import fr.timothesandt.pixelyear.download.Downloads
import fr.timothesandt.pixelyear.download.Waiting
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Un fichier à prendre : ce qu'il pèse et d'où il vient, le bouton, puis l'avancement. Rien ne part avant le toucher. */
@Composable
fun DownloadPart(wanted: Downloadable, modifier: Modifier = Modifier) {
    val downloads = (LocalContext.current.applicationContext as PixelYearApplication).downloads
    val states by downloads.states.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val now = states[wanted.id]) {
            is Downloads.State.Running -> Running(now, wanted) { downloads.cancel(wanted.id) }
            Downloads.State.Installing -> {
                Text(stringResource(R.string.download_installing), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
            }
            is Downloads.State.Failed -> {
                Text(
                    stringResource(now.why.text),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (downloads.isArrived(wanted.id)) {
                    BigButton(stringResource(R.string.download_again), { downloads.start(wanted, mobileData = false) })
                    TextButton(onClick = { downloads.cancel(wanted.id) }) { Text(stringResource(R.string.download_discard)) }
                } else {
                    Start(wanted, downloads, R.string.download_again)
                }
            }
            null -> Start(wanted, downloads, R.string.download_start)
        }
    }
}

@Composable
private fun Start(wanted: Downloadable, downloads: Downloads, label: Int) {
    var mobileData by rememberSaveable(wanted.id) { mutableStateOf(false) }
    val free = remember(wanted.id) { downloads.free() }
    val hasRoom = free >= wanted.room
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val size = fileSize(wanted.bytes)
        Muted(stringResource(R.string.download_from, if (wanted.isExact) size else stringResource(R.string.download_about, size), wanted.address.toUri().host.orEmpty()))
        Muted(stringResource(R.string.download_free, fileSize(free)))
        if (!hasRoom) {
            Text(stringResource(R.string.download_needs, fileSize(wanted.room)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(mobileData, role = Role.Checkbox) { mobileData = it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(mobileData, null)
            Text(stringResource(R.string.download_mobile), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
        BigButton(stringResource(label), { downloads.start(wanted, mobileData) }, enabled = hasRoom)
    }
}

@Composable
private fun Running(now: Downloads.State.Running, wanted: Downloadable, onCancel: () -> Unit) {
    val total = if (now.total > 0) now.total else wanted.bytes
    val percent = (now.done * 100 / total.coerceAtLeast(1)).coerceIn(0, 100).toInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.download_running, fileSize(now.done), fileSize(total), percent), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
    LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
    val hint = when (now.waiting) {
        Waiting.WIFI -> R.string.download_waits_wifi
        Waiting.NETWORK -> R.string.download_waits_network
        null -> R.string.download_leave
    }
    Text(stringResource(hint), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
}

private val DownloadFailure.text: Int
    get() = when (this) {
        DownloadFailure.NO_ROOM -> R.string.download_no_room
        DownloadFailure.SITE -> R.string.download_site
        DownloadFailure.INTERRUPTED -> R.string.download_interrupted
        DownloadFailure.NOT_STORED -> R.string.download_not_stored
        DownloadFailure.WRONG_FILE -> R.string.download_wrong
        DownloadFailure.UNAVAILABLE -> R.string.download_unavailable
    }

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
