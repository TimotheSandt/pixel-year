package fr.timothesandt.pixelyear.ui.map

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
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
import fr.timothesandt.pixelyear.domain.DetailedMap
import fr.timothesandt.pixelyear.download.asDownload
import fr.timothesandt.pixelyear.photo.Copying
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.place.RegionFailure
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.DownloadChoice
import fr.timothesandt.pixelyear.ui.components.DownloadSearch
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** La carte en ligne, puis les cartes détaillées : en prendre une, les enlever. */
@Composable
fun MapBackgroundScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val regions by app.regions.all.collectAsStateWithLifecycle()
    val copying by app.regions.copying.collectAsStateWithLifecycle()
    val failure by app.regions.failure.collectAsStateWithLifecycle()
    val states by app.downloads.states.collectAsStateWithLifecycle()
    val maps by produceState<List<DetailedMap>?>(null) { value = withContext(Dispatchers.IO) { app.downloadLists.maps } }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    // Aucun type connu pour ces fichiers : le contenu est vérifié ensuite.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(app.regions::add) }
    LaunchedEffect(Unit) { app.regions.load() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.map_background, onBack)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OnlineMapSection()
            Title(R.string.region_title)
            Body(R.string.region_intro)
            regions?.forEach { RegionRow(it) { deleting = it.file.name } }
            val now = copying
            maps?.let { known ->
                DownloadSearch(
                    R.string.region_search,
                    known.filter { it.id in states }.map { it.asChoice() },
                ) { words -> known.filter { it.matches(words) }.map { it.asChoice() } }
            }
            Muted(R.string.region_checked)
            if (now != null) {
                Progress(now, app.regions::cancel)
            } else {
                TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.download_have)) }
            }
            failure?.let { Body(it.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            Title(R.string.map_sources)
            Body(R.string.map_sources_detail)
            Body(R.string.online_map_sources)
            if (!regions.isNullOrEmpty()) Body(R.string.map_osm)
        }
    }
    val target = regions?.find { it.file.name == deleting } ?: return
    AlertDialog(
        onDismissRequest = { deleting = null },
        title = { Text(stringResource(R.string.region_delete_question, target.name)) },
        text = { Text(stringResource(R.string.region_delete_detail)) },
        confirmButton = {
            TextButton(onClick = {
                deleting = null
                app.regions.delete(target)
            }) { Text(stringResource(R.string.region_delete)) }
        },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun DetailedMap.asChoice() = DownloadChoice(asDownload(), parent)

private val RegionFailure.text: Int
    get() = when (this) {
        RegionFailure.UNREADABLE -> R.string.region_unreadable
        RegionFailure.NOT_A_MAP -> R.string.region_not_a_map
        RegionFailure.NO_ROOM -> R.string.region_no_room
    }

@Composable
private fun RegionRow(region: Region, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(region.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(fileSize(region.bytes), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onDelete) {
            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.region_delete_named, region.name), Modifier.size(22.dp))
        }
    }
}

@Composable
private fun Progress(now: Copying, onCancel: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Sans taille annoncée, il n'y a pas de pourcentage à montrer.
            val text = if (now.total > 0) stringResource(R.string.region_copying, now.percent, fileSize(now.total)) else stringResource(R.string.region_copying_unknown, fileSize(now.done))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
        if (now.total > 0) LinearProgressIndicator({ now.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
internal fun Title(text: Int) = Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun Body(text: Int, modifier: Modifier = Modifier) = Text(stringResource(text), modifier, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Muted(text: Int) = Text(stringResource(text), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
