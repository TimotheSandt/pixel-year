package fr.timothesandt.pixelyear.ui.day

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.TimeDialog
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.photo.PhotoPreview
import fr.timothesandt.pixelyear.ui.place.PlaceSection
import fr.timothesandt.pixelyear.ui.tag.MomentTagSection
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Noter ou corriger un moment, avec la même saisie que la journée. */
@Composable
fun MomentEditorScreen(
    model: MomentViewModel,
    onPickPlace: (PlaceTarget) -> Unit,
    /** Celles d'un moment enregistré, et de quoi en ajouter. */
    photos: @Composable () -> Unit,
    /** Ajouter des photos à un moment nouveau, qui vient d'être enregistré pour cela. */
    onAddPhotos: (Long) -> Unit,
    /** Commencé dans la petite fenêtre du widget, à reprendre ici. */
    handed: HandedDraft? = null,
    onHandedTaken: () -> Unit = {},
    onBack: () -> Unit,
) {
    LaunchedEffect(handed, model) {
        val moment = handed?.takeIf { it.date == model.date }?.moment ?: return@LaunchedEffect
        model.take(handed.draft, moment)
        onHandedTaken()
    }
    val loaded by model.stored.collectAsStateWithLifecycle()
    val stored = loaded ?: return
    val state = MomentEditorState.of(stored, model.draft)
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val now by app.minutes.collectAsStateWithLifecycle(app.now())
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val isNew = model.id == 0L
    // Lues d'avance : la question de la suppression doit les annoncer dès qu'elle s'ouvre.
    val kept by remember(model.id) { app.database.photoDao().observeMoment(model.id) }.collectAsStateWithLifecycle(emptyList())
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val saved = stored.moment?.moment
    val time = model.chosenTime ?: saved?.time ?: momentTime(now, model.date, settings.dayEnd)
    val afterMidnight = settings.dayEnd.isAfterMidnight(time, saved?.let { it.time to it.afterMidnight })

    EntryEditor(
        entry = Entry(state.global, state.estimate, state.categories, state.reason),
        actions = EntryActions(model::setGlobal, model::setCategory, model::setReason, model::addCategory),
        allCategories = stored.allCriteria,
        globalLabel = R.string.moment_score,
        reasonHint = R.string.reason_moment,
        status = if (afterMidnight) stringResource(R.string.moment_after_midnight, model.date.dayAndMonth()) else stringResource(R.string.moment_note),
        canClearGlobal = state.global != null,
        topBar = {
            BackButton(onBack)
            Text(
                stringResource(if (isNew) R.string.moment_new else R.string.moment_edit),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            val label = stringResource(R.string.moment_time, time.label())
            val ink = LocalContentColor.current
            TextButton(onClick = { pickingTime = true }) {
                Text(
                    time.label(),
                    Modifier.semantics { contentDescription = label },
                    color = ink,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
        footer = {
            MemorableMomentChoice(model.chosenMemorable ?: (saved?.memorable == true), model::setMemorable)
            if (isNew) {
                TextButton(onClick = { model.save(state, time, afterMidnight, onAddPhotos) }, enabled = state.canSave) { Text(stringResource(R.string.moment_add_photos)) }
                Text(
                    stringResource(if (state.canSave) R.string.moment_add_photos_detail else R.string.moment_add_photos_needs),
                    color = PixelYearTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                MomentTagSection(model.id, state.reason)
                photos()
                PlaceTarget(model.date, model.id).let { target -> PlaceSection(target, stored.moment?.place) { onPickPlace(target) } }
                TextButton(onClick = { confirmingDelete = true }) { Text(stringResource(R.string.moment_delete)) }
            }
        },
        bottomBar = {
            BigButton(
                stringResource(
                    when {
                        !state.canSave -> R.string.day_slide_to_rate
                        isNew -> R.string.moment_add
                        else -> R.string.moment_save
                    },
                ),
                onClick = { model.save(state, time, afterMidnight) { onBack() } },
                enabled = state.canSave,
                colors = if (state.canSave) {
                    scoreColors(state.global ?: state.estimate)
                } else {
                    ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.mutedText)
                },
            )
        },
    )

    if (pickingTime) {
        TimeDialog(stringResource(R.string.moment_time_change), time, onDismiss = { pickingTime = false }) {
            model.setTime(it)
            pickingTime = false
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.moment_delete_question)) },
            text = if (kept.isEmpty()) null else ({ Text(stringResource(R.string.moment_delete_detail)) }),
            confirmButton = {
                TextButton(onClick = { model.delete(onBack) }) { Text(stringResource(R.string.moment_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** L'étoile du moment, à lui seul. */
@Composable
internal fun MemorableMomentChoice(memorable: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(memorable, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(if (memorable) R.drawable.ic_memorable_filled else R.drawable.ic_memorable), null, Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.moment_memorable), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.moment_memorable_detail), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** L'heure proposée. Pour une autre journée qu'aujourd'hui, « maintenant » n'a pas de sens : fin de journée. */
internal fun momentTime(now: LocalDateTime, date: LocalDate, end: DayEnd): LocalTime =
    if (end.dayOf(now) == date) now.toLocalTime() else LocalTime.of(23, 59)

/** Ce qu'un moment note : « Énergie », ou « Global 6,0 · Travail 8,5 » s'il y a plusieurs notes. */
@Composable
internal fun momentLabel(record: MomentRecord, categories: List<CriterionEntity>): String {
    val scores = record.scores.associate { it.criterionId to it.score }
    val parts = listOfNotNull(record.moment.globalScore?.let { stringResource(R.string.moment_global) to it }) +
        categories.mapNotNull { category -> scores[category.id]?.let { category.name to it } }
    return parts.singleOrNull()?.first ?: parts.joinToString(" · ") { (name, score) -> "$name ${Score.format(score)}" }
}

/** Un moment dans une liste. [onOpen] nul : à lire seulement. */
@Composable
internal fun MomentRow(record: MomentRecord, categories: List<CriterionEntity>, onOpen: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onOpen == null) {
                    Modifier.semantics(mergeDescendants = true) {}
                } else {
                    Modifier.clickable(onClickLabel = stringResource(R.string.moment_edit_action), onClick = onOpen)
                },
            )
            .padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            record.moment.time.label(),
            Modifier.widthIn(min = 44.dp).padding(top = 9.dp),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodyMedium,
        )
        ScoreTile(record.value, 40.dp, 28.dp)
        Column(Modifier.weight(1f)) {
            if (record.moment.afterMidnight) {
                Text(stringResource(R.string.after_midnight), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
            }
            if (record.moment.memorable) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_memorable_filled), null, Modifier.size(14.dp))
                    Text(stringResource(R.string.moment_memorable), style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                momentLabel(record, categories),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            record.moment.reason?.let {
                Text(it, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
            }
            if (record.tags.isNotEmpty()) Text(record.tags.names().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            val app = LocalContext.current.applicationContext as PixelYearApplication
            val photos by remember(record.moment.id) { app.database.photoDao().observeMoment(record.moment.id) }.collectAsStateWithLifecycle(emptyList())
            if (photos.isNotEmpty()) PhotoPreview(photos, Modifier.padding(top = 6.dp))
        }
    }
}
