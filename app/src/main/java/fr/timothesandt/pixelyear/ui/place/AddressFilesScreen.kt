package fr.timothesandt.pixelyear.ui.place

import android.text.format.Formatter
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import fr.timothesandt.pixelyear.domain.DepartmentFile
import fr.timothesandt.pixelyear.download.asDownload
import fr.timothesandt.pixelyear.place.AddressFiles
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.DownloadChoice
import fr.timothesandt.pixelyear.ui.components.DownloadSearch
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/** Les adresses exactes sans rien envoyer : un fichier officiel par département. */
@Composable
fun AddressFilesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val files = app.addressFiles
    val state by files.state.collectAsStateWithLifecycle()
    val states by app.downloads.states.collectAsStateWithLifecycle()
    val sources by produceState<List<DepartmentFile>?>(null) { value = withContext(Dispatchers.IO) { app.downloadLists.addresses } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(files::import) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.address_files_title, onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.address_files_what), style = MaterialTheme.typography.bodyLarge)
            if (state.departments.isNotEmpty()) {
                Text(stringResource(R.string.address_files_here), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                state.departments.forEach { department ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.address_files_department, department.code), style = MaterialTheme.typography.bodyLarge)
                            Muted(pluralStringResource(R.plurals.address_files_count, department.count, NumberFormat.getIntegerInstance(Locale.FRENCH).format(department.count)) + ", " + Formatter.formatShortFileSize(context, department.bytes))
                        }
                        IconButton(onClick = { files.delete(department.code) }, enabled = !state.busy) {
                            Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.address_files_delete, department.code), Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (state.busy) {
                Text(stringResource(R.string.address_files_reading), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
                TextButton(onClick = files::cancelImport) { Text(stringResource(R.string.cancel)) }
            } else {
                sources?.let { known ->
                    DownloadSearch(
                        R.string.address_files_search,
                        known.filter { it.id in states }.map { it.asChoice() },
                    ) { words -> known.filter { it.matches(words) }.map { it.asChoice() } }
                }
                Muted(stringResource(R.string.address_files_checked))
                TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.download_have)) }
            }
            state.failure?.let {
                Text(
                    stringResource(
                        when (it) {
                            AddressFiles.Failure.NOT_ADDRESSES -> R.string.address_files_wrong
                            AddressFiles.Failure.TOO_MANY -> R.string.address_files_too_many
                            AddressFiles.Failure.NO_ROOM -> R.string.address_files_no_room
                            AddressFiles.Failure.UNREADABLE -> R.string.address_files_unreadable
                        },
                    ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Muted(stringResource(R.string.address_files_source))
        }
    }
}

private fun DepartmentFile.asChoice() = DownloadChoice(asDownload(), code)

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
