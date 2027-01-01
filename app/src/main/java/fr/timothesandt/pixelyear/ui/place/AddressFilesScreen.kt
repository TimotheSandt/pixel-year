package fr.timothesandt.pixelyear.ui.place

import android.content.ActivityNotFoundException
import android.content.Intent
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.place.AddressFiles
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.text.NumberFormat
import java.util.Locale

/** Les adresses exactes sans rien envoyer : un fichier officiel par département, que la personne télécharge elle-même. */
@Composable
fun AddressFilesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val files = (context.applicationContext as PixelYearApplication).addressFiles
    val state by files.state.collectAsStateWithLifecycle()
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
                Text(stringResource(R.string.address_files_download), style = MaterialTheme.typography.bodyMedium)
                BigButton(
                    stringResource(R.string.address_files_open),
                    {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, AddressFiles.PAGE.toUri()))
                        } catch (_: ActivityNotFoundException) {
                            // L'adresse est écrite juste dessous.
                        }
                    },
                    colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
                )
                SelectionContainer { Text(AddressFiles.PAGE, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.address_files_then), style = MaterialTheme.typography.bodyMedium)
                BigButton(stringResource(R.string.address_files_choose), { pick.launch(arrayOf("*/*")) })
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

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
