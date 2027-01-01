package fr.timothesandt.pixelyear.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.domain.MemorableReason
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearRecord
import fr.timothesandt.pixelyear.domain.recordOf
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.place.PlaceText
import fr.timothesandt.pixelyear.ui.tag.TagLinks
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import fr.timothesandt.pixelyear.ui.year.yearViewModel

/** Relire une journée notée. */
@Composable
fun DayDetailScreen(
    model: DayViewModel,
    onEdit: () -> Unit,
    onOpenPeriod: (Long) -> Unit,
    onOpenPeriodPhoto: (PeriodRecord, Int) -> Unit,
    onSelectPeriodPhoto: (PeriodRecord, Int) -> Unit,
    photos: @Composable () -> Unit,
    onOpenTag: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val stored by model.stored.collectAsStateWithLifecycle()
    val yearSource by yearViewModel(model.date.year).source.collectAsStateWithLifecycle()
    val day = stored ?: return
    val source = yearSource ?: return
    val year = remember(source) { source.data(null) }
    val state = DayEditorState.of(day, EntryDraft())

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        DetailHeader(model, state, (day.fromPeriods.global?.periods?.size ?: 0) > 1, year.stats?.recordOf(model.date), onEdit, onBack)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            day.quickNote?.let { QuickNoteNotice(it, model::validateQuickNote, model::undoQuickNote) }
            if (state.reason.isNotEmpty()) Text(state.reason, style = MaterialTheme.typography.bodyLarge)
            TagLinks(day.record?.tags.orEmpty().sortedBy { it.key }.map { it.id to it.name }, onOpenTag)
            photos()
            day.record?.place?.let { noted ->
                noted.place?.let { place ->
                    Column {
                        SectionTitle(R.string.place_title)
                        PlaceText(noted, place)
                    }
                }
            }
            DayPeriods(day.periods, day.allCriteria, model.date.year, onOpenPeriod, onOpenPeriodPhoto, onSelectPeriodPhoto)
            CategoryList(state.categories.filter { it.score != null || it.fromPeriods != null })
            if (state.moments.isNotEmpty()) {
                Column {
                    SectionTitle(R.string.detail_moments)
                    state.moments.forEach { MomentRow(it, day.allCriteria) }
                }
            }
            val reasons = year.memorable(model.date)
            if (reasons.isNotEmpty()) MemorableNote(reasons, year.thresholds)
        }
    }
}

@Composable
private fun DetailHeader(
    model: DayViewModel,
    state: DayEditorState,
    /** Plusieurs périodes notées se superposent ce jour-là. */
    averaged: Boolean,
    record: YearRecord?,
    onEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val score = state.global ?: state.period ?: state.estimate
    val colors = scoreColors(score)
    StatusBarIcons(darkIcons = colors.background.luminance() > 0.18f)
    CompositionLocalProvider(LocalContentColor provides colors.ink) {
        Column(Modifier.fillMaxWidth().background(colors.background).statusBarsPadding().padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
                BackButton(onBack)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) {
                    Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.detail_edit))
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(
                    model.date.fullLabel(),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                BoxWithConstraints { BigScore(score, min(200.dp, maxWidth * 0.55f), colors.ink) }
                val word = score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated)
                Text(
                    when (record) {
                        YearRecord.HIGHEST -> stringResource(R.string.detail_highest, word)
                        YearRecord.LOWEST -> stringResource(R.string.detail_lowest, word)
                        null -> word
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (score != null && !state.closed) {
                    Text(
                        when {
                            state.period == null && state.ownEstimate != null -> stringResource(R.string.estimated_detail)
                            averaged -> stringResource(R.string.period_average)
                            else -> stringResource(R.string.period_from).replaceFirstChar { it.uppercase() }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: Int) = Text(
    stringResource(title),
    Modifier.padding(bottom = 6.dp).semantics { heading() },
    style = MaterialTheme.typography.bodyMedium,
    fontWeight = FontWeight.Bold,
)

@Composable
private fun CategoryList(rows: List<CategoryRow>) {
    if (rows.isEmpty()) return
    Column {
        SectionTitle(R.string.day_categories)
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(22.dp).background(scoreColors(row.score ?: row.fromPeriods).background, PixelShape))
                Column(Modifier.weight(1f)) {
                    Text(
                        row.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    AutomaticMark(row)
                }
                Text(
                    (row.score ?: row.fromPeriods)?.let(Score::format).orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun MemorableNote(reasons: Set<MemorableReason>, thresholds: MemorableThresholds) {
    Column {
        HorizontalDivider(color = PixelYearTheme.colors.line)
        Row(
            Modifier.padding(top = 14.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_memorable_filled), null, Modifier.size(22.dp))
            Column {
                Text(stringResource(R.string.day_memorable), style = MaterialTheme.typography.bodyMedium)
                reasons.forEach {
                    Text(
                        when (it) {
                            MemorableReason.MANUAL -> stringResource(R.string.memorable_by_you)
                            MemorableReason.VERY_HIGH ->
                                stringResource(R.string.detail_auto_high, Score.format(thresholds.high))
                            MemorableReason.VERY_LOW ->
                                stringResource(R.string.detail_auto_low, Score.format(thresholds.low))
                        },
                        color = PixelYearTheme.colors.mutedText,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
