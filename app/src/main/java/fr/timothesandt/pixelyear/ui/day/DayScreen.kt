package fr.timothesandt.pixelyear.ui.day

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.reminder.Reminders
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.BigScore
import fr.timothesandt.pixelyear.ui.components.ReasonField
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.ScoreSlider
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.LocalTime

/** L'onglet Aujourd'hui. Passe au jour suivant à minuit, sauf si une note est en cours de saisie. */
@Composable
fun TodayScreen(
    today: LocalDate,
    onOpenMoments: (LocalDate) -> Unit,
    onOpenClosing: (LocalDate) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    var shownText by rememberSaveable { mutableStateOf(today.toString()) }
    val shown = LocalDate.parse(shownText)
    val model = dayViewModel(shown)
    val dirty = !model.draft.isEmpty
    LaunchedEffect(today, dirty) { if (!dirty) shownText = today.toString() }

    val stored by model.stored.collectAsStateWithLifecycle()
    DayEditorScreen(model, onOpenMoments, onOpenClosing) {
        val yesterday = shown.minusDays(1)
        if (shown != today) {
            Notice(stringResource(R.string.day_past_midnight, shown.dayAndMonth())) {
                TextButton(onClick = model::discard) { Text(stringResource(R.string.day_discard)) }
            }
        } else if (stored?.previousDayClosed == false && yesterday >= app.firstDay) {
            Notice(stringResource(R.string.yesterday_open)) {
                TextButton(
                    onClick = {
                        if (stored?.previousDayHasMoments == true) onOpenClosing(yesterday) else onOpenDay(yesterday)
                    },
                ) { Text(stringResource(R.string.yesterday_close)) }
            }
        }
    }
}

/**
 * Noter ou corriger une journée.
 * [onBack] n'est donné que si l'écran est ouvert depuis un autre ; il se referme alors après l'enregistrement.
 */
@Composable
fun DayEditorScreen(
    model: DayViewModel,
    onOpenMoments: (LocalDate) -> Unit,
    onOpenClosing: (LocalDate) -> Unit,
    onBack: (() -> Unit)? = null,
    notice: @Composable () -> Unit = {},
) {
    val stored by model.stored.collectAsStateWithLifecycle()
    // Rien n'est affiché avant la réponse de la base : une journée notée ne doit pas paraître vide.
    val state = DayEditorState.of(stored ?: return, model.draft)
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val settings by app.settings.settings.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        DayHeader(model.date, state, model::setMemorable, { onOpenMoments(model.date) }, onBack)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            notice()
            // En haut : sous le bouton, elle serait hors de l'écran et personne ne la verrait.
            if (state.closed && !state.dirty) ReminderOffer(app.reminders, settings.reminder.evening)
            ScoreSlider(stringResource(R.string.day_score), state.global, model::setGlobal, Modifier.fillMaxWidth())
            CriteriaSection(state, model::setCriterion)
            Spacer(Modifier.size(8.dp))
            ReasonField(state.reason, model::setReason, R.string.reason_day)
            Spacer(Modifier.size(12.dp))
            SaveButton(
                state = state,
                onSave = { model.save(it) { onBack?.invoke() } },
                onClose = { onOpenClosing(model.date) },
            )
        }
    }
}

@Composable
private fun DayHeader(
    date: LocalDate,
    state: DayEditorState,
    onMemorable: (Boolean) -> Unit,
    onMoments: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val colors = scoreColors(state.global)
    StatusBarIcons(darkIcons = colors.background.luminance() > 0.18f)
    CompositionLocalProvider(LocalContentColor provides colors.ink) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .heightIn(min = 298.dp)
                .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                onBack?.let { BackButton(it) }
                Text(
                    date.fullLabel(),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                MemorableButton(state.memorable, onMemorable)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                BigScore(state.global, min(210.dp, maxWidth * 0.58f), colors.ink)
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(
                        state.global?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    statusLine(state)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                TextButton(onClick = onMoments) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp), tint = colors.ink)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.day_add_moment),
                        color = colors.ink,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

/** Dit si ce qui est affiché est enregistré ou non. */
@Composable
private fun statusLine(state: DayEditorState): String? = when {
    state.dirty && state.closed -> stringResource(R.string.day_changes_not_saved)
    state.dirty -> stringResource(R.string.day_not_saved)
    state.moments.isNotEmpty() ->
        pluralStringResource(R.plurals.day_moments, state.moments.size, state.moments.size)
    else -> null
}

@Composable
private fun MemorableButton(memorable: Boolean, onChange: (Boolean) -> Unit) {
    val label = stringResource(R.string.day_memorable)
    IconToggleButton(memorable, onChange, Modifier.semantics { contentDescription = label }) {
        Icon(
            painterResource(if (memorable) R.drawable.ic_memorable_filled else R.drawable.ic_memorable),
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            tint = LocalContentColor.current,
        )
    }
}

@Composable
private fun CriteriaSection(state: DayEditorState, onChange: (Long, Int?) -> Unit) {
    if (state.criteria.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.day_criteria),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.day_criteria_hint),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    // Texte agrandi : le curseur passe sous le nom pour garder sa largeur.
    val stacked = LocalDensity.current.fontScale > 1.15f
    state.criteria.forEach { row ->
        val slider: @Composable (Modifier) -> Unit = {
            ScoreSlider(row.name, row.effective, { score -> onChange(row.id, score) }, it, row.own == null, compact = true)
        }
        if (stacked) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CriterionName(row, Modifier.weight(1f))
                CriterionScore(row)
                FollowButton(row, onChange)
            }
            slider(Modifier.fillMaxWidth())
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CriterionName(row, Modifier.width(100.dp))
                slider(Modifier.weight(1f))
                CriterionScore(row)
                FollowButton(row, onChange)
            }
        }
    }
}

@Composable
private fun CriterionName(row: CriterionRow, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Spacer(
            Modifier
                .size(20.dp)
                .background(
                    row.effective?.let { scoreColors(it).background } ?: PixelYearTheme.colors.futureDay,
                    PixelShape,
                ),
        )
        Text(
            row.name,
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (row.own != null) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun CriterionScore(row: CriterionRow) {
    Text(
        row.effective?.let(Score::format) ?: stringResource(R.string.score_none),
        Modifier.padding(start = 8.dp).widthIn(min = 32.dp),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (row.own != null) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
private fun FollowButton(row: CriterionRow, onChange: (Long, Int?) -> Unit) {
    if (row.own == null) {
        Spacer(Modifier.size(48.dp))
    } else {
        IconButton(onClick = { onChange(row.id, null) }) {
            Icon(
                painterResource(R.drawable.ic_follow),
                stringResource(R.string.day_follow_again, row.name),
                Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SaveButton(state: DayEditorState, onSave: (Int) -> Unit, onClose: () -> Unit) {
    val global = state.global
    when {
        // Des moments mais pas de note globale : on passe par l'écran de clôture.
        global == null && state.moments.isNotEmpty() -> BigButton(stringResource(R.string.close_title), onClose)

        global == null -> BigButton(
            text = stringResource(R.string.day_slide_to_rate),
            onClick = {},
            enabled = false,
            colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.mutedText),
        )

        else -> BigButton(
            text = stringResource(
                when {
                    !state.closed -> R.string.day_save
                    state.dirty -> R.string.day_save_changes
                    else -> R.string.day_saved
                },
            ),
            onClick = { onSave(global) },
            enabled = state.dirty,
            colors = scoreColors(global),
        )
    }
}

/** Proposé juste après une journée enregistrée : c'est là que le rappel prend son sens. */
@Composable
private fun ReminderOffer(reminders: Reminders, time: LocalTime) {
    var offered by remember { mutableStateOf(reminders.shouldOffer()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        reminders.markOfferAnswered()
        offered = false
    }
    if (!offered) return
    Notice(stringResource(R.string.reminder_offer, time.label())) {
        TextButton(
            onClick = {
                @Suppress("InlinedApi") // shouldOffer() n'est vrai qu'à partir d'Android 13.
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
        ) { Text(stringResource(R.string.reminder_accept)) }
        TextButton(
            onClick = {
                reminders.markOfferAnswered()
                offered = false
            },
        ) { Text(stringResource(R.string.reminder_decline)) }
    }
}

@Composable
private fun Notice(text: String, actions: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(PixelYearTheme.colors.surface, MaterialTheme.shapes.medium)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

/** Icônes d'état sombres sur une note claire, claires sinon ; rend son réglage à l'écran suivant. */
@Composable
internal fun StatusBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    val fallback = PixelYearTheme.colors.background == Color.White
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    DisposableEffect(darkIcons) {
        controller.isAppearanceLightStatusBars = darkIcons
        onDispose { controller.isAppearanceLightStatusBars = fallback }
    }
}
