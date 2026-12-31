@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.period

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.PeriodProblem
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.day.Entry
import fr.timothesandt.pixelyear.ui.day.EntryActions
import fr.timothesandt.pixelyear.ui.day.EntryDraft
import fr.timothesandt.pixelyear.ui.day.EntryFields
import fr.timothesandt.pixelyear.ui.day.categoryRows
import fr.timothesandt.pixelyear.ui.day.entryWord
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.settings.SettingRow
import fr.timothesandt.pixelyear.ui.settings.Value
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private enum class Picking { START, END }

/** Noter plusieurs jours d'affilée comme une journée : note globale, catégories, texte, chacun facultatif. */
@Composable
fun PeriodScreen(model: PeriodViewModel, today: LocalDate, onBack: () -> Unit) {
    val form = model.form
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(if (model.id == 0L) R.string.period_new else R.string.period_edit, onBack) {
            if (model.id != 0L) {
                IconButton(onClick = { deleting = true }) {
                    Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.period_delete), Modifier.size(22.dp))
                }
            }
        }
        if (form == null) return@Column
        val check by remember(form, today) { model.check(form, today) }.collectAsStateWithLifecycle(null)
        val rows = categoryRows(check?.allCategories.orEmpty(), form.categories, EntryDraft())
        val entry = Entry(form.score, DayRules.estimate(form.categories.values), rows, form.text)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            SettingRow(stringResource(R.string.period_start), Modifier.clickable { picking = Picking.START }) {
                Value(form.start.labelWithYear(today))
            }
            SettingRow(stringResource(R.string.period_end), Modifier.clickable { picking = Picking.END }) {
                Value(form.end.labelWithYear(today))
            }
            Text(
                length(check, form),
                Modifier.padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScoreTile(entry.shown, 60.dp, 38.dp)
                Text(
                    if (entry.shown != null) entryWord(entry) else stringResource(R.string.period_no_score),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            EntryFields(
                entry = entry,
                actions = EntryActions(model::setScore, model::setCategory, model::setText, model::addCategory),
                allCategories = check?.allCategories.orEmpty(),
                globalLabel = R.string.period_score,
                reasonHint = R.string.period_text,
                canClearGlobal = form.score != null,
            )
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
            val ready = check?.canSave == true
            BigButton(
                stringResource(saveLabel(check?.problem)),
                onClick = { model.save(onBack) },
                enabled = ready,
                colors = when {
                    !ready -> ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.mutedText)
                    entry.shown != null -> scoreColors(entry.shown)
                    else -> ScoreColors(PixelYearTheme.colors.text, PixelYearTheme.colors.background)
                },
            )
        }
    }

    if (form != null) {
        when (picking) {
            Picking.START -> DateDialog(form.start, today, { picking = null }) {
                model.setStart(it)
                picking = null
            }
            Picking.END -> DateDialog(form.end, today, { picking = null }) {
                model.setEnd(it)
                picking = null
            }
            null -> Unit
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.period_delete_question)) },
            text = { Text(stringResource(R.string.period_delete_detail)) },
            confirmButton = {
                TextButton(onClick = { model.delete(onBack) }) { Text(stringResource(R.string.period_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** « 7 jours, dont 2 déjà notés qui gardent leur note. », ou pourquoi un seul jour ne suffit pas. */
@Composable
private fun length(check: PeriodCheck?, form: PeriodForm): String {
    val days = PeriodRules.length(form.start, form.end)
    if (days < PeriodRules.SHORTEST) return stringResource(R.string.period_too_short)
    val noted = check?.alreadyNoted ?: 0
    val total = pluralStringResource(R.plurals.period_days, days, days)
    if (noted == 0 || form.score == null) return "$total."
    return pluralStringResource(R.plurals.period_already_noted, noted, total, noted)
}

@StringRes
private fun saveLabel(problem: PeriodProblem?): Int = when (problem) {
    PeriodProblem.TOO_SHORT -> R.string.period_save_too_short
    PeriodProblem.IN_FUTURE -> R.string.period_save_future
    PeriodProblem.EMPTY -> R.string.period_save_empty
    null -> R.string.period_save
}

@Composable
private fun DateDialog(initial: LocalDate, today: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val last = today.toMillis()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toMillis(),
        yearRange = OLDEST_YEAR..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= last
            override fun isSelectableYear(year: Int): Boolean = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(it.toDate()) } }, enabled = state.selectedDateMillis != null) {
                Text(stringResource(R.string.choose))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state, Modifier.verticalScroll(rememberScrollState())) }
}

private const val OLDEST_YEAR = 1900

/** Le calendrier de Material compte en UTC, quel que soit le fuseau du téléphone. */
private fun LocalDate.toMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.toDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun LocalDate.labelWithYear(today: LocalDate): String =
    if (year == today.year) fullLabel() else "${fullLabel()} $year"

/** Une période, avec ses notes et son texte. La toucher l'ouvre. */
@Composable
fun PeriodCard(record: PeriodRecord, categories: List<CriterionEntity>, currentYear: Int, onOpen: () -> Unit) {
    val period = record.period
    val scores = categories.mapNotNull { category ->
        record.scores.find { it.criterionId == category.id }?.let { "${category.name} ${Score.format(it.score)}" }
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.period_edit), onClick = onOpen)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (record.value != null) ScoreTile(record.value, 48.dp, 30.dp)
        Column(Modifier.weight(1f)) {
            Text(
                rangeLabel(period.start, period.end, currentYear),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            val title = period.text ?: period.score?.let { moodWord(it) }
            title?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (scores.isNotEmpty()) {
                Text(scores.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
        Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(18.dp), tint = PixelYearTheme.colors.mutedText)
    }
}
