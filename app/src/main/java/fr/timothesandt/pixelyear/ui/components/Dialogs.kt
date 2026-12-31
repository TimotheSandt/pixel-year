@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import java.time.LocalTime

@Composable
fun TimeDialog(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onPick: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimeInput(state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.choose))
            }
        },
        dismissButton = {
            onRemove?.let { TextButton(onClick = it) { Text(stringResource(R.string.turn_off)) } }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Nom d'une catégorie, refusé si elle existe déjà, même archivée. */
@Composable
internal fun CategoryNameField(name: String, taken: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
    value = name,
    onValueChange = onChange,
    label = { Text(stringResource(R.string.settings_criterion_name)) },
    isError = taken,
    supportingText = if (taken) {
        { Text(stringResource(R.string.settings_criterion_taken)) }
    } else {
        null
    },
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

internal fun List<CriterionEntity>.has(name: String, except: Long? = null) =
    any { it.id != except && it.name.equals(name.trim(), ignoreCase = true) }

@Composable
fun AddCategoryDialog(all: List<CriterionEntity>, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val taken = all.has(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_criterion_add)) },
        text = { CategoryNameField(name, taken) { name = it } },
        confirmButton = {
            TextButton(onClick = { onAdd(name) }, enabled = name.isNotBlank() && !taken) {
                Text(stringResource(R.string.add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
