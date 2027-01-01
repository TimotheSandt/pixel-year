package fr.timothesandt.pixelyear.ui.map

import android.content.ActivityNotFoundException
import android.content.Intent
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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.place.RegionFailure
import fr.timothesandt.pixelyear.photo.Copying
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** La carte en ligne, puis les cartes détaillées : où en trouver, en ajouter, les enlever. L'app ne les télécharge pas, c'est la personne. */
@Composable
fun MapBackgroundScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val regions by app.regions.all.collectAsStateWithLifecycle()
    val copying by app.regions.copying.collectAsStateWithLifecycle()
    val failure by app.regions.failure.collectAsStateWithLifecycle()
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
            if (now != null) {
                Progress(now, app.regions::cancel)
            } else {
                BigButton(stringResource(R.string.region_add), { pick.launch(arrayOf("*/*")) })
            }
            failure?.let { Body(it.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            HowTo()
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
private fun HowTo() {
    val context = LocalContext.current
    val address = stringResource(R.string.region_address)
    var missing by rememberSaveable { mutableStateOf(false) }
    Title(R.string.region_how)
    Body(R.string.region_how_page)
    SelectionContainer { Text(address, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
    TextButton(onClick = {
        // L'app ne télécharge rien ici : elle passe l'adresse au navigateur, si la personne en a un.
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
        } catch (_: ActivityNotFoundException) {
            missing = true
        }
    }) { Text(stringResource(R.string.region_browser)) }
    if (missing) Body(R.string.region_no_browser)
    Body(R.string.region_how_steps)
    Body(R.string.region_refused)
}

@Composable
internal fun Title(text: Int) = Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun Body(text: Int, modifier: Modifier = Modifier) = Text(stringResource(text), modifier, style = MaterialTheme.typography.bodyMedium)
