@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.period

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.PeriodProblem
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.photo.CopyFailure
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
import fr.timothesandt.pixelyear.ui.day.MemorableButton
import fr.timothesandt.pixelyear.ui.day.categoryRows
import fr.timothesandt.pixelyear.ui.day.entryWord
import fr.timothesandt.pixelyear.ui.photo.LocationDialog
import fr.timothesandt.pixelyear.ui.photo.PhotoPreview
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.tag.TagSection
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Noter plusieurs jours d'affilée comme une journée : note globale, catégories, texte, chacun facultatif. */
@Composable
fun PeriodScreen(
    model: PeriodViewModel,
    today: LocalDate,
    /** Change les jours sur les pixels. La saisie en cours attend ici. */
    onChangeDays: (start: LocalDate, end: LocalDate) -> Unit,
    photos: @Composable () -> Unit,
    onBack: () -> Unit,
) {
    val form = model.form
    var deleting by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(if (model.id == 0L) R.string.period_new else R.string.period_edit, onBack) {
            if (form != null) MemorableButton(form.memorable, R.string.period_memorable, model::setMemorable)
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
            Text(
                rangeLabel(form.start, form.end, today.year),
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                length(check, form),
                Modifier.padding(top = 2.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { onChangeDays(form.start, form.end) }, contentPadding = PaddingValues(vertical = 8.dp)) {
                Text(stringResource(R.string.period_change_days_grid))
            }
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
            TagSection(form.tags, form.refusals, form.text, model.tagActions)
            photos()
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
            val lost = model.refused.count { it.value == CopyFailure.UNREADABLE }
            val notice = when {
                CopyFailure.NO_ROOM in model.refused.values -> stringResource(R.string.period_media_no_room)
                lost > 0 -> pluralStringResource(R.plurals.period_photos_lost, lost, lost)
                else -> null
            }
            notice?.let {
                Text(
                    it,
                    Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val ready = check?.canSave == true && !model.saving
            BigButton(
                stringResource(if (model.saving) R.string.period_saving else saveLabel(check?.problem)),
                onClick = { model.save(onSaved = onBack) },
                enabled = ready,
                colors = when {
                    !ready -> ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.mutedText)
                    entry.shown != null -> scoreColors(entry.shown)
                    else -> ScoreColors(PixelYearTheme.colors.text, PixelYearTheme.colors.background)
                },
            )
        }
    }

    LocationDialog(
        count = model.refused.count { it.value == CopyFailure.LOCATION },
        onKeep = { model.save(keepLocation = true, onSaved = onBack) },
        onSkip = model::skipUnclean,
    )
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.period_delete_question)) },
            text = {
                val count by model.storedPhotos.collectAsStateWithLifecycle()
                val photos = if (count > 0) "\n\n" + pluralStringResource(R.plurals.period_delete_photos, count, count) else ""
                Text(stringResource(R.string.period_delete_detail) + photos)
            },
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

/** Une période, avec ses notes et son texte. La toucher l'ouvre ; [onOpen] dit comment. */
@Composable
fun PeriodCard(
    record: PeriodRecord,
    categories: List<CriterionEntity>,
    currentYear: Int,
    @StringRes openLabel: Int = R.string.period_edit,
    showPhotos: Boolean = true,
    trailing: @Composable () -> Unit = { PeriodMark(record.period.manuallyMemorable) },
    onOpen: () -> Unit,
) {
    val period = record.period
    val scores = categories.mapNotNull { category ->
        record.scores.find { it.criterionId == category.id }?.let { "${category.name} ${Score.format(it.score)}" }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(onClickLabel = stringResource(openLabel), onClick = onOpen)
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
                title?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (scores.isNotEmpty()) {
                    Text(scores.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                if (record.tags.isNotEmpty()) Text(record.tags.names().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                if (showPhotos && record.photos.isNotEmpty()) PhotoPreview(record.photos, Modifier.padding(top = 6.dp))
            }
        }
        trailing()
    }
}

/** L'étoile d'une période mémorable, seulement pour la montrer. */
@Composable
private fun PeriodMark(memorable: Boolean) {
    if (!memorable) return
    Icon(
        painterResource(R.drawable.ic_memorable_filled),
        stringResource(R.string.period_memorable),
        Modifier.padding(start = 12.dp).size(20.dp),
    )
}
