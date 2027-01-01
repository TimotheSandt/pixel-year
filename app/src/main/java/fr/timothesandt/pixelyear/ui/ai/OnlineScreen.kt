package fr.timothesandt.pixelyear.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.online.OnlineFormat
import fr.timothesandt.pixelyear.online.OnlineService
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Le service en ligne qui écrit le rapport : lequel, son adresse, son modèle et sa clé. Rien ne part d'ici. */
@Composable
fun OnlineScreen(onBack: () -> Unit) {
    val writer = (LocalContext.current.applicationContext as PixelYearApplication).onlineWriter
    val setup by writer.setup.collectAsStateWithLifecycle()
    var address by rememberSaveable(setup.service) { mutableStateOf(setup.address) }
    var model by rememberSaveable(setup.service) { mutableStateOf(setup.model) }
    // Jamais `rememberTextFieldState`, qui se sauve : Android écrirait la clé, en clair, dans l'état de l'écran.
    val typed = remember(setup.service) { TextFieldState() }
    val key = typed.text.toString()
    var saved by remember(setup.service) { mutableStateOf<Boolean?>(null) }
    val checked = OnlineFormat.address(address)
    val isKeyFine = key.isBlank() || OnlineFormat.isKey(key.trim())
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(R.string.online_title, onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.online_what), style = MaterialTheme.typography.bodyLarge)
            Muted(R.string.online_billing)
            Column(Modifier.selectableGroup()) {
                OnlineService.entries.forEach {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(it == setup.service, role = Role.RadioButton) { writer.choose(it) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(it == setup.service, null)
                        Text(stringResource(if (it == OnlineService.CLAUDE) R.string.online_claude else R.string.online_compatible), Modifier.padding(start = 12.dp))
                    }
                }
            }
            if (setup.service == OnlineService.COMPATIBLE) {
                Field(address, R.string.online_address, KeyboardType.Uri, R.string.online_address_wrong.takeIf { address.isNotBlank() && checked == null }) {
                    address = it
                    saved = null
                }
                Muted(R.string.online_address_detail)
            }
            Field(model, R.string.online_model, KeyboardType.Ascii) {
                model = it
                saved = null
            }
            if (setup.service == OnlineService.CLAUDE) Muted(stringResource(R.string.online_model_claude, OnlineFormat.CLAUDE_MODEL, OnlineFormat.CLAUDE_CHEAPER))
            setup.keyEnding?.let { ending ->
                Text(
                    if (ending.isEmpty()) stringResource(R.string.online_key_kept) else stringResource(R.string.online_key_kept_ending, ending),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = writer::forgetKey) { Text(stringResource(R.string.online_key_delete)) }
            }
            OutlinedSecureTextField(
                typed,
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(if (setup.keyEnding == null) R.string.online_key else R.string.online_key_replace)) },
                supportingText = if (isKeyFine) null else ({ Text(stringResource(R.string.online_key_wrong)) }),
                isError = !isKeyFine,
                // Sans cela, la dernière lettre tapée reste lisible un moment.
                textObfuscationMode = TextObfuscationMode.Hidden,
                shape = ButtonShape,
            )
            Muted(if (setup.service == OnlineService.CLAUDE) R.string.online_key_claude else R.string.online_key_compatible)
            BigButton(
                stringResource(R.string.online_save),
                {
                    saved = writer.save(checkNotNull(checked), model, key)
                    address = checked
                    typed.clearText()
                },
                enabled = checked != null && model.isNotBlank() && isKeyFine,
            )
            if (saved != null && key.isEmpty()) Text(stringResource(if (saved == true) R.string.online_saved else R.string.online_error_vault), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            Muted(R.string.online_key_safe)
        }
    }
}

@Composable
private fun Field(value: String, label: Int, keyboard: KeyboardType, error: Int? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(),
    label = { Text(stringResource(label)) },
    supportingText = error?.let { { Text(stringResource(it)) } },
    isError = error != null,
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard, imeAction = ImeAction.Next),
    singleLine = true,
    shape = ButtonShape,
)

@Composable
private fun Muted(text: Int) = Muted(stringResource(text))

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
