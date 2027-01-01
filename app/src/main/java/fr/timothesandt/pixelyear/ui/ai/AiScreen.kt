package fr.timothesandt.pixelyear.ui.ai

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.LocalAi
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Donner à l'app le fichier de l'IA, ou l'effacer. L'app ne télécharge rien : elle ouvre le navigateur. */
@Composable
fun AiScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ai = (context.applicationContext as PixelYearApplication).localAi
    val state by ai.state.collectAsStateWithLifecycle()
    var noBrowser by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(ai::import) }
    val quiet = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.ai_title, onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.ai_what), style = MaterialTheme.typography.bodyLarge)
            Muted(stringResource(R.string.ai_limits))
            if (!ai.isSupported) {
                Text(stringResource(R.string.ai_unsupported), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                return@Column
            }
            when (val now = state) {
                is LocalAi.State.Absent -> {
                    Text(stringResource(R.string.ai_step_download, fileSize(LocalAi.BYTES)), style = MaterialTheme.typography.bodyMedium)
                    BigButton(
                        stringResource(R.string.ai_download),
                        {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, LocalAi.DOWNLOAD.toUri()))
                            } catch (_: ActivityNotFoundException) {
                                noBrowser = true
                            }
                        },
                        colors = quiet,
                    )
                    if (noBrowser) Muted(stringResource(R.string.ai_no_browser))
                    SelectionContainer { Text(LocalAi.PAGE, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall) }
                    Text(stringResource(R.string.ai_step_choose, LocalAi.FILE), style = MaterialTheme.typography.bodyMedium)
                    BigButton(stringResource(R.string.ai_choose), { pick.launch(arrayOf("*/*")) })
                    now.failure?.let {
                        Text(
                            stringResource(
                                when (it) {
                                    LocalAi.Failure.NOT_THIS_FILE -> R.string.ai_wrong_file
                                    LocalAi.Failure.NO_ROOM -> R.string.ai_no_room
                                    LocalAi.Failure.UNREADABLE -> R.string.ai_unreadable
                                },
                            ),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                is LocalAi.State.Importing -> {
                    Text(stringResource(R.string.ai_importing, now.percent), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator({ now.percent / 100f }, Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
                    TextButton(onClick = ai::cancelImport) { Text(stringResource(R.string.cancel)) }
                }
                is LocalAi.State.Ready -> {
                    Text(stringResource(R.string.ai_ready), style = MaterialTheme.typography.titleMedium)
                    Muted(stringResource(R.string.ai_ready_detail))
                    BigButton(stringResource(R.string.ai_delete, fileSize(now.bytes)), { deleting = true }, colors = quiet)
                }
            }
            Muted(stringResource(R.string.ai_source))
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.ai_delete_question)) },
            text = { Text(stringResource(R.string.ai_delete_detail)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        ai.delete()
                    },
                ) { Text(stringResource(R.string.ai_delete_confirm)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
