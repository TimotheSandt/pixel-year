package fr.timothesandt.pixelyear.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.ReasonField
import fr.timothesandt.pixelyear.ui.components.ScoreSlider
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Des notes sans note globale : propose leur estimation, à valider explicitement. */
@Composable
fun ClosingScreen(model: DayViewModel, onBack: () -> Unit) {
    val stored by model.stored.collectAsStateWithLifecycle()
    val day = stored ?: return
    val state = DayEditorState.of(day, model.draft)
    val score = state.global ?: state.ownEstimate
    val colors = scoreColors(score)

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(R.string.close_title, onBack)
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                stringResource(R.string.close_missing, model.date.dayAndMonth()),
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (state.moments.isNotEmpty()) MomentStrip(state.moments, day.allCriteria)
            Column(
                Modifier
                    .sizeIn(minWidth = 216.dp, minHeight = 216.dp)
                    .background(colors.background, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                BigScore(score, 150.dp, colors.ink)
                Text(
                    score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated),
                    color = colors.ink,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            state.ownEstimate?.let { estimate ->
                Text(
                    stringResource(
                        if (score == estimate) R.string.close_proposal else R.string.close_estimate,
                        Score.format(estimate),
                    ),
                    color = PixelYearTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            ScoreSlider(stringResource(R.string.day_score), score, model::setGlobal, Modifier.fillMaxWidth())
            ReasonField(state.reason, model::setReason, R.string.reason_day)
            if (score != null) {
                BigButton(stringResource(R.string.close_validate), { model.save(score, onSaved = onBack) }, colors = colors)
            }
        }
    }
}

/** Les moments dans l'ordre, chacun de sa couleur. Défile s'ils ne tiennent pas tous en largeur. */
@Composable
private fun MomentStrip(moments: List<MomentRecord>, categories: List<CriterionEntity>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 3.dp
        val count = moments.size
        val even = (maxWidth - gap * (count - 1)) / count
        val cell = max(even, 76.dp * LocalDensity.current.fontScale)
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            moments.forEach { moment ->
                Column(Modifier.width(cell).semantics(mergeDescendants = true) {}) {
                    Spacer(Modifier.fillMaxWidth().height(36.dp).background(scoreColors(moment.value).background))
                    val night = if (moment.moment.afterMidnight) "\n${stringResource(R.string.after_midnight)}" else ""
                    Text(
                        "${moment.moment.time.label()}$night\n${momentLabel(moment, categories)}",
                        Modifier.padding(top = 6.dp),
                        color = PixelYearTheme.colors.mutedText,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
