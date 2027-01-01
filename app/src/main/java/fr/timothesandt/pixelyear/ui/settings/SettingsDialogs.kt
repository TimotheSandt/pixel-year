package fr.timothesandt.pixelyear.ui.settings

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.ui.components.CategoryNameField
import fr.timothesandt.pixelyear.ui.components.ScoreSlider
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.has
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import java.time.LocalDate

@Composable
internal fun MessageDialog(text: String, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
)

@Composable
internal fun EditCriterionDialog(
    criterion: CriterionEntity,
    all: List<CriterionEntity>,
    position: Int,
    count: Int,
    onMove: (Int) -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(criterion.name) }
    val taken = all.has(name, except = criterion.id)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_criterion_edit, criterion.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryNameField(name, taken) { name = it }
                Text(
                    stringResource(R.string.settings_criterion_position, "${position + 1}", "$count"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow {
                    TextButton(onClick = { onMove(-1) }, enabled = position > 0) {
                        Text(stringResource(R.string.settings_criterion_up))
                    }
                    TextButton(onClick = { onMove(1) }, enabled = position < count - 1) {
                        Text(stringResource(R.string.settings_criterion_down))
                    }
                    TextButton(onClick = onArchive) { Text(stringResource(R.string.settings_criterion_archive)) }
                }
                Text(stringResource(R.string.settings_criterion_archive_detail), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete_category)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank() && !taken) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Dit exactement ce qui sera effacé. Le bouton mis en avant est celui qui ne perd rien :
 * archiver, ou annuler si la catégorie est déjà archivée.
 */
@Composable
internal fun DeleteCategoryDialog(
    pending: PendingDeletion,
    onCancel: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val archived = pending.category.archived
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.delete_question, pending.category.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                deletionLines(pending).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(onClick = if (archived) onCancel else onArchive) {
                Text(stringResource(if (archived) R.string.cancel else R.string.delete_archive_instead))
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) { Text(stringResource(R.string.delete_category)) }
            if (!archived) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun deletionLines(pending: PendingDeletion): List<String> {
    val (category, impact) = pending
    val days = pluralStringResource(R.plurals.delete_days, impact.days, impact.days)
    val moments = pluralStringResource(R.plurals.delete_moments, impact.moments, impact.moments)
    return listOfNotNull(
        stringResource(R.string.delete_irreversible),
        when {
            impact.periods > 0 -> {
                val periods = pluralStringResource(R.plurals.delete_periods, impact.periods, impact.periods)
                stringResource(R.string.delete_scores_periods, days, moments, periods)
            }
            impact.days == 0 && impact.moments == 0 -> stringResource(R.string.delete_nothing)
            else -> stringResource(R.string.delete_scores, days, moments)
        },
        impact.emptiedPeriods.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.delete_emptied_periods, it, it) },
        impact.emptiedMoments.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.delete_emptied, it, it) },
        category.reminderTime?.let { stringResource(R.string.delete_reminder, it.label()) },
        impact.changedEstimates.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.delete_estimates, it, it) },
        stringResource(R.string.delete_kept),
        stringResource(if (category.archived) R.string.delete_export_first else R.string.delete_alternatives),
    )
}

/** Choisit un seuil dans [allowed], pour que le bas reste toujours sous le haut. */
@Composable
internal fun ThresholdDialog(
    @StringRes title: Int,
    initial: Int,
    allowed: IntRange,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    var score by rememberSaveable { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ScoreTile(score, 62.dp, 38.dp)
                ScoreSlider(stringResource(title), score, { score = it.coerceIn(allowed) }, Modifier.weight(1f))
            }
        },
        confirmButton = { TextButton(onClick = { onPick(score) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun BackupDialogs(model: SettingsViewModel, onExport: (withPhotos: Boolean) -> Unit) {
    when (val step = model.step) {
        null -> Unit
        is BackupStep.Exported ->
            MessageDialog(pluralStringResource(R.plurals.backup_exported, step.days, step.days), model::closeStep)
        is BackupStep.Imported ->
            MessageDialog(pluralStringResource(R.plurals.backup_imported, step.days, step.days), model::closeStep)
        is BackupStep.Failed -> MessageDialog(stringResource(step.problem.message), model::closeStep)
        is BackupStep.ChoosePhotos -> AlertDialog(
            onDismissRequest = model::closeStep,
            title = { Text(stringResource(R.string.export_photos_title)) },
            text = {
                val size = Formatter.formatShortFileSize(LocalContext.current, step.size)
                Text(pluralStringResource(R.plurals.export_photos_detail, step.count, step.count, size))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.closeStep()
                        onExport(true)
                    },
                ) { Text(stringResource(R.string.export_with_photos)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        model.closeStep()
                        onExport(false)
                    },
                ) { Text(stringResource(R.string.export_without_photos)) }
            },
        )
        is BackupStep.Confirm -> AlertDialog(
            onDismissRequest = model::closeStep,
            title = { Text(stringResource(R.string.backup_confirm_title)) },
            text = { Text(confirmText(step), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { model.confirmImport(step) }) {
                    Text(stringResource(R.string.backup_replace))
                }
            },
            dismissButton = { TextButton(onClick = model::closeStep) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun confirmText(step: BackupStep.Confirm): String {
    val days = step.backup.content.days
    fun LocalDate.withYear() = "${dayAndMonth()} $year"
    val file = pluralStringResource(R.plurals.backup_file_days, days.size, days.size)
    val period = if (days.isEmpty()) {
        ""
    } else {
        " " + stringResource(R.string.backup_period, days.minOf { it.date }.withYear(), days.maxOf { it.date }.withYear())
    }
    val current = pluralStringResource(R.plurals.backup_current_days, step.currentDays, step.currentDays)
    val newPhotos = step.backup.content.photoFiles.size
    val photos = listOfNotNull(
        newPhotos.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.backup_file_photos, it, it) },
        step.currentPhotos.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.backup_current_photos, it, it) },
    )
    return (listOf("$file$period.", current) + photos + stringResource(R.string.backup_replace_detail)).joinToString("\n\n")
}

private val BackupStep.Problem.message: Int
    get() = when (this) {
        BackupStep.Problem.EXPORT -> R.string.backup_export_failed
        BackupStep.Problem.UNREADABLE -> R.string.backup_unreadable
        BackupStep.Problem.INVALID -> R.string.backup_invalid
        BackupStep.Problem.NO_SPACE -> R.string.backup_no_space
        BackupStep.Problem.TOO_RECENT -> R.string.backup_too_recent
        BackupStep.Problem.IMPORT -> R.string.backup_import_failed
    }
