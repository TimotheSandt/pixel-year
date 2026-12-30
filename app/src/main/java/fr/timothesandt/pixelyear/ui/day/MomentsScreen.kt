@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.day

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ReasonField
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.ScoreSlider
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Les moments d'une journée, et le formulaire pour en ajouter ou en modifier un. */
@Composable
fun MomentsScreen(model: DayViewModel, onBack: () -> Unit) {
    val stored by model.stored.collectAsStateWithLifecycle()
    val day = stored ?: return
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Change à chaque ajout pour repartir d'un formulaire vide.
    var formNumber by rememberSaveable { mutableIntStateOf(0) }
    val editing = day.moments.find { it.id == editingId }
    fun reset() {
        editingId = null
        formNumber++
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(R.string.moments_title, onBack)
        BoxWithConstraints {
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.padding(bottom = 20.dp)) {
                    if (day.moments.isEmpty()) {
                        Text(
                            stringResource(R.string.moments_empty),
                            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            color = PixelYearTheme.colors.mutedText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    day.moments.forEach { MomentRow(it, day.targetName(it.criterionId)) { editingId = it.id } }
                }
                key(editing?.id, formNumber) {
                    MomentForm(
                        model = model,
                        editing = editing,
                        // Un critère archivé reste proposé s'il est déjà la cible du moment.
                        criteria = day.allCriteria.filter { !it.archived || it.id == editing?.criterionId },
                        onDone = ::reset,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StoredDay.targetName(criterionId: Long?): String =
    allCriteria.find { it.id == criterionId }?.name ?: stringResource(R.string.moment_target_global)

@Composable
private fun MomentRow(moment: MomentEntity, target: String, onEdit: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.moment_edit_action), onClick = onEdit)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            moment.time.label(),
            Modifier.widthIn(min = 44.dp).padding(top = 9.dp),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodyMedium,
        )
        ScoreTile(moment.score, 40.dp, 28.dp)
        Column(Modifier.weight(1f)) {
            Text(target, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            moment.reason?.let {
                Text(it, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MomentForm(
    model: DayViewModel,
    editing: MomentEntity?,
    criteria: List<CriterionEntity>,
    onDone: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val now by app.minutes.collectAsStateWithLifecycle(app.now())
    var chosenTime by rememberSaveable { mutableStateOf(editing?.time?.toString()) }
    var target by rememberSaveable { mutableStateOf(editing?.criterionId) }
    var score by rememberSaveable { mutableStateOf(editing?.score) }
    var reason by rememberSaveable { mutableStateOf(editing?.reason.orEmpty()) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    // Pour une autre journée qu'aujourd'hui, « maintenant » n'a pas de sens : fin de journée.
    val time = chosenTime?.let(LocalTime::parse)
        ?: if (now.toLocalDate() == model.date) now.toLocalTime() else LocalTime.of(23, 59)

    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = PixelYearTheme.colors.surface,
        contentColor = PixelYearTheme.colors.text,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (editing == null) R.string.moment_new else R.string.moment_edit),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val timeLabel = stringResource(R.string.moment_time, time.label())
                TextButton(onClick = { pickingTime = true }) {
                    Text(time.label(), Modifier.semantics { contentDescription = timeLabel })
                }
            }
            TargetChoice(criteria, target) { target = it }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ScoreTile(score, 76.dp, 56.dp)
                ScoreSlider(stringResource(R.string.moment_score), score, { score = it }, Modifier.weight(1f))
            }
            ReasonField(reason, { reason = it }, R.string.reason_moment, background = PixelYearTheme.colors.background)
            val chosenScore = score
            if (chosenScore == null) {
                BigButton(
                    stringResource(R.string.day_slide_to_rate),
                    onClick = {},
                    enabled = false,
                    colors = ScoreColors(
                        PixelYearTheme.colors.line,
                        PixelYearTheme.colors.text,
                    ),
                )
            } else {
                BigButton(
                    stringResource(if (editing == null) R.string.moment_add else R.string.moment_save),
                    onClick = {
                        model.saveMoment(
                            MomentEntity(
                                id = editing?.id ?: 0,
                                date = model.date,
                                time = time.truncatedTo(ChronoUnit.MINUTES),
                                score = chosenScore,
                                reason = reason.trim().ifEmpty { null },
                                criterionId = target,
                            ),
                        )
                        onDone()
                    },
                )
            }
            if (editing == null) {
                Text(
                    stringResource(R.string.moment_note),
                    Modifier.fillMaxWidth(),
                    color = PixelYearTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { confirmingDelete = true }) { Text(stringResource(R.string.moment_delete)) }
                    TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }

    if (pickingTime) {
        TimeDialog(time, onDismiss = { pickingTime = false }) {
            chosenTime = it.toString()
            pickingTime = false
        }
    }
    if (confirmingDelete && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.moment_delete_question)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        model.deleteMoment(editing)
                        onDone()
                    },
                ) { Text(stringResource(R.string.moment_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun TargetChoice(criteria: List<CriterionEntity>, selected: Long?, onSelect: (Long?) -> Unit) {
    val label = stringResource(R.string.moment_target)
    FlowRow(
        Modifier.selectableGroup().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(stringResource(R.string.moment_target_global), selected == null) { onSelect(null) }
        criteria.forEach { Chip(it.name, selected == it.id) { onSelect(it.id) } }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onSelect: () -> Unit) {
    val colors = PixelYearTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        shape = shape,
        color = if (selected) colors.text else colors.surface,
        contentColor = if (selected) colors.background else colors.text,
        border = BorderStroke(1.dp, if (selected) colors.text else colors.line),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.moment_time_change)) },
        text = { TimeInput(state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.moment_time_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
