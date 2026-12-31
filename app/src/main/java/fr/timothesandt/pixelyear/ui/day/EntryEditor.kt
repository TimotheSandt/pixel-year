package fr.timothesandt.pixelyear.ui.day

import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.view.WindowCompat
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.AddCategoryDialog
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.ReasonField
import fr.timothesandt.pixelyear.ui.components.ScoreSlider
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.util.WeakHashMap

/** Ce qui se note : une journée ou un moment. */
data class Entry(
    val global: Int?,
    val estimate: Int?,
    val categories: List<CategoryRow>,
    val reason: String,
    /** Note de la période qui couvre la journée. */
    val period: Int? = null,
) {
    /** La note montrée en grand : la note globale, sinon celle de la période, sinon l'estimation. */
    val shown: Int? get() = global ?: period ?: estimate
}

/** Ce que la saisie peut faire. [onGlobal] et [onCategory] reçoivent `null` pour effacer. */
class EntryActions(
    val onGlobal: (Int?) -> Unit,
    val onCategory: (Long, Int?) -> Unit,
    val onReason: (String) -> Unit,
    val onAddCategory: (String) -> Unit,
)

/**
 * La saisie commune à une journée et à un moment : grande note, curseur global, catégories, raison.
 * [focusCategory] : catégorie à montrer et à mettre en avant, demandée par un rappel.
 * [bottomBar] reste visible en bas : le bouton d'enregistrement ne doit pas se perdre sous les catégories.
 */
@Composable
fun EntryEditor(
    entry: Entry,
    actions: EntryActions,
    allCategories: List<CriterionEntity>,
    @StringRes globalLabel: Int,
    @StringRes reasonHint: Int,
    status: String?,
    canClearGlobal: Boolean,
    topBar: @Composable RowScope.() -> Unit,
    bottomBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    focusCategory: Long? = null,
    onFocused: () -> Unit = {},
    headerAction: @Composable () -> Unit = {},
    notice: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            EntryHeader(entry, status, topBar, headerAction)
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                notice()
                EntryFields(
                    entry, actions, allCategories, globalLabel, reasonHint, canClearGlobal, focusCategory, onFocused,
                )
                footer()
            }
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) { bottomBar() }
    }
}

/** Les champs seuls, sans la grande note : aussi utilisés dans la petite fenêtre du widget. */
@Composable
fun EntryFields(
    entry: Entry,
    actions: EntryActions,
    allCategories: List<CriterionEntity>,
    @StringRes globalLabel: Int,
    @StringRes reasonHint: Int,
    canClearGlobal: Boolean,
    focusCategory: Long? = null,
    onFocused: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ScoreSlider(
            label = stringResource(globalLabel),
            value = entry.global,
            onChange = actions.onGlobal,
            modifier = Modifier.weight(1f),
            rest = entry.period ?: entry.estimate,
        )
        if (canClearGlobal) ClearButton(stringResource(globalLabel)) { actions.onGlobal(null) }
    }
    CategoriesSection(entry.categories, allCategories, actions, focusCategory, onFocused)
    Spacer(Modifier.size(8.dp))
    ReasonField(entry.reason, actions.onReason, reasonHint)
}

@Composable
private fun EntryHeader(
    entry: Entry,
    status: String?,
    topBar: @Composable RowScope.() -> Unit,
    action: @Composable () -> Unit,
) {
    val colors = scoreColors(entry.shown)
    StatusBarIcons(darkIcons = colors.background.luminance() > 0.18f)
    CompositionLocalProvider(LocalContentColor provides colors.ink) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .heightIn(min = 270.dp)
                .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, content = topBar)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                BigScore(entry.shown, min(190.dp, maxWidth * 0.55f), colors.ink)
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(entryWord(entry), style = MaterialTheme.typography.titleLarge)
                    status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                action()
            }
        }
    }
}

/** « Bonne journée », « Période : bonne journée », « Estimée : bonne journée » ou « Pas encore notée ». */
@Composable
internal fun entryWord(entry: Entry): String = when {
    entry.global != null -> moodWord(entry.global)
    entry.period != null -> stringResource(R.string.period_word, moodWord(entry.period).lowercase())
    entry.estimate != null -> stringResource(R.string.estimated_word, moodWord(entry.estimate).lowercase())
    else -> stringResource(R.string.day_not_rated)
}

@Composable
private fun CategoriesSection(
    rows: List<CategoryRow>,
    all: List<CriterionEntity>,
    actions: EntryActions,
    focus: Long?,
    onFocused: () -> Unit,
) {
    val intoView = remember { BringIntoViewRequester() }
    var highlighted by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(focus) {
        if (focus == null) return@LaunchedEffect
        highlighted = focus
        // Laisse la ligne se dessiner avant de la faire venir à l'écran.
        repeat(2) { withFrameNanos { } }
        intoView.bringIntoView()
        onFocused()
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.day_categories),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        TextButton(onClick = { adding = true }) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.category_add_short), style = MaterialTheme.typography.bodyMedium)
        }
    }
    // Texte agrandi : le curseur passe sous le nom pour garder sa largeur.
    val stacked = LocalDensity.current.fontScale > 1.15f
    rows.forEach { row ->
        val line = if (row.id == highlighted) {
            Modifier.bringIntoViewRequester(intoView).background(PixelYearTheme.colors.surface, MaterialTheme.shapes.medium)
        } else {
            Modifier
        }
        val slider: @Composable (Modifier) -> Unit = {
            ScoreSlider(row.name, row.score, { score -> actions.onCategory(row.id, score) }, it, rest = row.fromPeriods, compact = true)
        }
        if (stacked) {
            Column(line) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryName(row, Modifier.weight(1f))
                    CategoryScore(row, actions)
                }
                slider(Modifier.fillMaxWidth())
            }
        } else {
            Row(line, verticalAlignment = Alignment.CenterVertically) {
                CategoryName(row, Modifier.width(112.dp))
                slider(Modifier.weight(1f))
                CategoryScore(row, actions)
            }
        }
    }
    if (adding) {
        AddCategoryDialog(all, onDismiss = { adding = false }) {
            actions.onAddCategory(it)
            adding = false
        }
    }
}

@Composable
private fun CategoryName(row: CategoryRow, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Spacer(
            Modifier.size(20.dp).background(
                (row.score ?: row.fromPeriods)?.let { scoreColors(it).background } ?: PixelYearTheme.colors.futureDay,
                PixelShape,
            ),
        )
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(
                row.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (row.score != null) FontWeight.Bold else FontWeight.Normal,
            )
            AutomaticMark(row)
        }
    }
}

/** Dit qu'une valeur n'a pas été donnée par la personne pour ce jour : elle vient de sa nuit ou d'une période. */
@Composable
internal fun AutomaticMark(row: CategoryRow) {
    val origin = when {
        row.automatic -> R.string.score_from_night
        row.fromPeriods != null -> R.string.score_from_period
        else -> return
    }
    Text(
        stringResource(origin),
        color = PixelYearTheme.colors.mutedText,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun CategoryScore(row: CategoryRow, actions: EntryActions) {
    Text(
        (row.score ?: row.fromPeriods)?.let(Score::format) ?: stringResource(R.string.score_none),
        Modifier.padding(start = 8.dp).widthIn(min = 32.dp),
        color = if (row.score == null && row.fromPeriods != null) PixelYearTheme.colors.mutedText else Color.Unspecified,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (row.score != null) FontWeight.Bold else FontWeight.Normal,
    )
    if (row.score == null) Spacer(Modifier.size(48.dp)) else ClearButton(row.name) { actions.onCategory(row.id, null) }
}

@Composable
private fun ClearButton(name: String, onClear: () -> Unit) {
    IconButton(onClick = onClear) {
        Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.clear_score, name), Modifier.size(18.dp))
    }
}

/** Dernier écran à avoir réglé les icônes d'état de chaque fenêtre. */
private val statusBarOwners = WeakHashMap<Window, Any>()

/**
 * Icônes d'état sombres sur une note claire, claires sinon.
 * En partant, un écran rend le réglage du thème, sauf si le suivant a déjà posé le sien :
 * pendant une transition, les deux existent en même temps.
 */
@Composable
internal fun StatusBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    val fallback = PixelYearTheme.colors.background == Color.White
    DisposableEffect(window, darkIcons) {
        val controller = WindowCompat.getInsetsController(window, view)
        val owner = Any()
        statusBarOwners[window] = owner
        controller.isAppearanceLightStatusBars = darkIcons
        onDispose {
            if (statusBarOwners[window] === owner) controller.isAppearanceLightStatusBars = fallback
        }
    }
}
