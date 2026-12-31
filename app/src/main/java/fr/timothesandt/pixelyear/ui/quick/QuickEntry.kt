package fr.timothesandt.pixelyear.ui.quick

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.day.DayEditorState
import fr.timothesandt.pixelyear.ui.day.Entry
import fr.timothesandt.pixelyear.ui.day.EntryActions
import fr.timothesandt.pixelyear.ui.day.EntryFields
import fr.timothesandt.pixelyear.ui.day.MemorableButton
import fr.timothesandt.pixelyear.ui.day.SaveButton
import fr.timothesandt.pixelyear.ui.day.dayViewModel
import fr.timothesandt.pixelyear.ui.day.entryWord
import fr.timothesandt.pixelyear.ui.day.statusLine
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/**
 * Les champs de la journée dans une fenêtre basse, sans ouvrir l'app.
 * Toucher à côté ferme, sauf si une saisie serait perdue : il faut alors enregistrer ou fermer avec la croix.
 */
@Composable
fun QuickEntry(date: LocalDate, onClose: () -> Unit, onOpenApp: () -> Unit) {
    val model = dayViewModel(date)
    val loaded by model.stored.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                if (model.draft.isEmpty) onClose()
            }
            .statusBarsPadding()
            .padding(top = 48.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val stored = loaded ?: return@Box
        val state = DayEditorState.of(stored, model.draft)
        val entry = Entry(state.global, state.estimate, state.categories, state.reason)
        Surface(
            // Arrête les touchers : ceux de la fenêtre ne doivent pas atteindre le fond.
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = PixelYearTheme.colors.background,
            contentColor = PixelYearTheme.colors.text,
        ) {
            Column(Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScoreTile(entry.shown, 60.dp, 38.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            date.fullLabel(),
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(entryWord(entry), style = MaterialTheme.typography.bodyMedium)
                        statusLine(state)?.let {
                            Text(
                                it,
                                color = PixelYearTheme.colors.mutedText,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    MemorableButton(state.memorable, model::setMemorable)
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.close))
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    EntryFields(
                        entry = entry,
                        actions = EntryActions(
                            model::setGlobal, model::setCategory, model::setReason, model::addCategory,
                        ),
                        allCategories = stored.allCriteria,
                        globalLabel = R.string.day_score,
                        reasonHint = R.string.reason_day,
                        canClearGlobal = !state.closed && state.global != null,
                    )
                }
                Column(Modifier.padding(top = 10.dp)) {
                    SaveButton(state, onSave = { model.save(state.global, onClose) }, onClose = onOpenApp)
                }
            }
        }
    }
}
