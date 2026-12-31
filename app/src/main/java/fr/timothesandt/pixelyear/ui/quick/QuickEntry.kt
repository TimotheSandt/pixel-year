package fr.timothesandt.pixelyear.ui.quick

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.day.DayEditorState
import fr.timothesandt.pixelyear.ui.day.Entry
import fr.timothesandt.pixelyear.ui.day.EntryActions
import fr.timothesandt.pixelyear.ui.day.EntryDraft
import fr.timothesandt.pixelyear.ui.day.EntryFields
import fr.timothesandt.pixelyear.ui.day.MemorableButton
import fr.timothesandt.pixelyear.ui.day.QuickNoteNotice
import fr.timothesandt.pixelyear.ui.day.SaveButton
import fr.timothesandt.pixelyear.ui.day.dayViewModel
import fr.timothesandt.pixelyear.ui.day.entryWord
import fr.timothesandt.pixelyear.ui.day.statusLine
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Les champs de la journée dans une fenêtre basse, sans ouvrir l'app.
 * Toucher à côté, glisser vers le bas ou revenir en arrière ferme, sauf si une saisie serait perdue :
 * il faut alors enregistrer ou fermer avec la croix. Glisser vers le haut continue dans l'app, avec la saisie.
 */
@Composable
fun QuickEntry(date: LocalDate, onClose: () -> Unit, onOpenApp: (EntryDraft) -> Unit) {
    val model = dayViewModel(date)
    val loaded by model.stored.collectAsStateWithLifecycle()
    // On a voulu fermer alors qu'une saisie serait perdue : la fenêtre dit pourquoi elle reste.
    var refused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val swipe = remember(model, density) {
        SheetSwipe(
            density = density,
            onOpenApp = { onOpenApp(model.draft) },
            onClose = {
                refused = !model.draft.isEmpty
                if (!refused) onClose()
                !refused
            },
        )
    }
    BackHandler(enabled = !model.draft.isEmpty) { refused = true }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { swipe.screen = it.height }
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                if (model.draft.isEmpty) onClose() else refused = true
            }
            .statusBarsPadding()
            .padding(top = 48.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val stored = loaded ?: return@Box
        val state = DayEditorState.of(stored, model.draft)
        val entry = Entry(state.global, state.estimate, state.categories, state.reason, state.period)
        // Prolonge la fenêtre vers le bas quand elle monte.
        Box(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .height(with(LocalDensity.current) { (-swipe.offset).coerceAtLeast(0f).toDp() })
                .background(PixelYearTheme.colors.background),
        )
        Surface(
            // Arrête les touchers : ceux de la fenêtre ne doivent pas atteindre le fond.
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .offset { IntOffset(0, swipe.offset.roundToInt()) }
                .onSizeChanged { swipe.sheet = it.height }
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = PixelYearTheme.colors.background,
            contentColor = PixelYearTheme.colors.text,
        ) {
            Column(Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 14.dp)) {
                Column(Modifier.dragsSheet(swipe)) {
                    Handle { scope.launch { swipe.openApp() } }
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
                        MemorableButton(state.memorable, onChange = model::setMemorable)
                        IconButton(onClick = onClose) {
                            Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.close))
                        }
                    }
                }
                val scroll = rememberScrollState()
                Column(
                    Modifier.weight(1f, fill = false)
                        .dragsSheetFromEdge(remember(swipe) { EdgeConnection(swipe) }, scroll)
                        .verticalScroll(scroll),
                ) {
                    stored.quickNote?.let {
                        Spacer(Modifier.height(10.dp))
                        QuickNoteNotice(it, model::validateQuickNote, model::undoQuickNote)
                    }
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
                    if (refused && state.dirty) {
                        Text(
                            stringResource(R.string.quick_not_closed),
                            Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    SaveButton(state, onSave = { model.save(validates = true, onSaved = onClose) }, onClose = { onOpenApp(model.draft) })
                }
            }
        }
    }
}

/** La poignée : elle montre que la fenêtre se tire, et donne la même action au lecteur d'écran. */
@Composable
private fun Handle(onOpenApp: () -> Unit) {
    val label = stringResource(R.string.quick_open_app)
    Box(
        Modifier.fillMaxWidth().height(28.dp)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpenApp)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp, 5.dp).background(PixelYearTheme.colors.mutedText, RoundedCornerShape(3.dp)))
    }
}
