package fr.timothesandt.pixelyear.ui.day

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.data.QuickNote
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.photo.PhotoCompleter
import fr.timothesandt.pixelyear.place.Places
import fr.timothesandt.pixelyear.reminder.Reminders
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.period.PeriodCard
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.place.PlaceSection
import fr.timothesandt.pixelyear.ui.place.rememberPlaceSwitch
import fr.timothesandt.pixelyear.ui.tag.DayTagSection
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.LocalTime

/** L'onglet Aujourd'hui. Passe au jour suivant à minuit, sauf si une note est en cours de saisie. */
@Composable
fun TodayScreen(
    today: LocalDate,
    onOpenMoment: (LocalDate, Long) -> Unit,
    onOpenClosing: (LocalDate) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onOpenPeriod: (Long) -> Unit,
    onOpenPeriodPhoto: (PeriodRecord, Int) -> Unit,
    onSelectPeriodPhoto: (PeriodRecord, Int) -> Unit,
    photos: @Composable (LocalDate) -> Unit,
    onPickPlace: (PlaceTarget) -> Unit,
    onApplyPlace: (Place) -> Unit,
    focusOn: (LocalDate) -> Long?,
    onFocused: () -> Unit,
    handed: HandedDraft?,
    onHandedTaken: () -> Unit,
    onCompletePhotos: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    var shownText by rememberSaveable { mutableStateOf(today.toString()) }
    val shown = LocalDate.parse(shownText)
    val model = dayViewModel(shown)
    val dirty = !model.draft.isEmpty
    LaunchedEffect(today, dirty) { if (!dirty) shownText = today.toString() }

    val stored by model.stored.collectAsStateWithLifecycle()
    DayEditorScreen(model, onOpenMoment, onOpenClosing, onOpenPeriod, onOpenPeriodPhoto, onSelectPeriodPhoto, photos, onPickPlace, onApplyPlace, focusOn(shown), onFocused, handed, onHandedTaken) {
        val yesterday = shown.minusDays(1)
        if (shown != today) {
            Notice(stringResource(R.string.day_past_midnight, shown.dayAndMonth())) {
                TextButton(onClick = model::discard) { Text(stringResource(R.string.day_discard)) }
            }
        } else if (stored?.previousDayClosed == false && yesterday >= app.firstDay) {
            Notice(stringResource(R.string.yesterday_open)) {
                TextButton(
                    onClick = {
                        if (stored?.previousDayHasNotes == true) onOpenClosing(yesterday) else onOpenDay(yesterday)
                    },
                ) { Text(stringResource(R.string.yesterday_close)) }
            }
        } else {
            CompletePhotosOffer(app.photoCompleter, onCompletePhotos)
        }
    }
}

/**
 * Noter ou corriger une journée. [onOpenMoment] reçoit 0 pour un moment nouveau.
 * [photos] montre celles de la journée et permet d'en ajouter.
 * [handed] est une saisie commencée dans la petite fenêtre du widget, à reprendre ici.
 * [onBack] n'est donné que si l'écran est ouvert depuis un autre ; il se referme alors après l'enregistrement.
 */
@Composable
fun DayEditorScreen(
    model: DayViewModel,
    onOpenMoment: (LocalDate, Long) -> Unit,
    onOpenClosing: (LocalDate) -> Unit,
    onOpenPeriod: (Long) -> Unit,
    onOpenPeriodPhoto: (PeriodRecord, Int) -> Unit,
    onSelectPeriodPhoto: (PeriodRecord, Int) -> Unit,
    photos: @Composable (LocalDate) -> Unit,
    onPickPlace: (PlaceTarget) -> Unit,
    onApplyPlace: (Place) -> Unit,
    focusCategory: Long? = null,
    onFocused: () -> Unit = {},
    handed: HandedDraft? = null,
    onHandedTaken: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    notice: @Composable () -> Unit = {},
) {
    LaunchedEffect(handed, model) {
        if (handed?.date == model.date) {
            model.merge(handed.draft)
            onHandedTaken()
        }
    }
    val loaded by model.stored.collectAsStateWithLifecycle()
    // Rien n'est affiché avant la réponse de la base : une journée notée ne doit pas paraître vide.
    val stored = loaded ?: return
    val state = DayEditorState.of(stored, model.draft)
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val settings by app.settings.settings.collectAsStateWithLifecycle()

    EntryEditor(
        entry = Entry(state.global, state.estimate, state.categories, state.reason, state.period),
        actions = EntryActions(model::setGlobal, model::setCategory, model::setReason, model::addCategory),
        allCategories = stored.allCriteria,
        focusCategory = focusCategory,
        onFocused = onFocused,
        globalLabel = R.string.day_score,
        reasonHint = R.string.reason_day,
        status = statusLine(state),
        // Une journée close garde une note globale : on la corrige, on ne l'enlève pas.
        canClearGlobal = !state.closed && state.global != null,
        topBar = {
            onBack?.let { BackButton(it) }
            Text(
                model.date.fullLabel(),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            MemorableButton(state.memorable, onChange = model::setMemorable)
        },
        headerAction = {
            // Lue ici : dans le bouton, elle vaudrait la couleur du bouton, illisible sur une note.
            val ink = LocalContentColor.current
            OutlinedButton(
                onClick = { onOpenMoment(model.date, 0) },
                shape = ButtonShape,
                border = BorderStroke(1.5.dp, ink),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp), tint = ink)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.day_add_moment), color = ink, style = MaterialTheme.typography.titleMedium)
            }
        },
        notice = {
            notice()
            stored.quickNote?.let { QuickNoteNotice(it, model::validateQuickNote, model::undoQuickNote) }
            // En haut : plus bas, elle serait hors de l'écran et personne ne la verrait.
            if (state.closed && !state.dirty) {
                // Une question à la fois.
                if (app.reminders.shouldOffer()) ReminderOffer(app.reminders, settings.reminder.evening) else PlaceOffer(app.places, model.date)
            }
        },
        footer = {
            // Les moments racontent aussi la journée.
            DayTagSection(model.date, (listOf(state.reason) + state.moments.mapNotNull { it.moment.reason }).joinToString("\n"))
            photos(model.date)
            PlaceSection(PlaceTarget(model.date), stored.record?.place, onApplyPlace) { onPickPlace(PlaceTarget(model.date)) }
            DayPeriods(stored.periods, stored.allCriteria, model.date.year, onOpenPeriod, onOpenPeriodPhoto, onSelectPeriodPhoto)
            MomentList(state.moments, stored.allCriteria) { onOpenMoment(model.date, it) }
        },
        bottomBar = {
            SaveButton(
                state = state,
                onSave = { model.save { onBack?.invoke() } },
                onClose = { onOpenClosing(model.date) },
            )
        },
    )
}

/** Les périodes qui couvrent la journée : leur note et leur texte l'expliquent aussi. */
@Composable
internal fun DayPeriods(
    periods: List<PeriodRecord>,
    categories: List<CriterionEntity>,
    year: Int,
    onOpen: (Long) -> Unit,
    onOpenPhoto: (PeriodRecord, Int) -> Unit,
    onSelectPhoto: (PeriodRecord, Int) -> Unit,
) {
    if (periods.isEmpty()) return
    Column {
        Text(
            stringResource(if (periods.size > 1) R.string.period_list else R.string.period_of_day),
            Modifier.padding(top = 16.dp).semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        periods.forEach { record ->
            PeriodCard(record, categories, year, showPhotos = false) { onOpen(record.period.id) }
            if (record.photos.isNotEmpty()) {
                Text(
                    stringResource(R.string.period_photos),
                    Modifier.padding(bottom = 6.dp),
                    color = PixelYearTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodySmall,
                )
                PhotoStrip(record.photos.sortedBy { it.id }.map { ShownPhoto(it) }, onSelect = { onSelectPhoto(record, it) }) { onOpenPhoto(record, it) }
            }
        }
    }
}

/** Dit si ce qui est affiché est enregistré ou non. */
@Composable
internal fun statusLine(state: DayEditorState): String? = when {
    state.dirty && state.closed -> stringResource(R.string.day_changes_not_saved)
    state.dirty -> stringResource(R.string.day_not_saved)
    state.moments.isNotEmpty() ->
        pluralStringResource(R.plurals.day_moments, state.moments.size, state.moments.size)
    else -> null
}

@Composable
internal fun MemorableButton(
    memorable: Boolean,
    @StringRes name: Int = R.string.day_memorable,
    onChange: (Boolean) -> Unit,
) {
    val label = stringResource(name)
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
private fun MomentList(moments: List<MomentRecord>, categories: List<CriterionEntity>, onOpen: (Long) -> Unit) {
    if (moments.isEmpty()) return
    Text(
        stringResource(R.string.moments_title),
        Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Bold,
    )
    moments.forEach { MomentRow(it, categories) { onOpen(it.moment.id) } }
}

@Composable
internal fun SaveButton(
    state: DayEditorState,
    onSave: () -> Unit,
    onClose: () -> Unit,
    /** Ce que dit le bouton quand la journée est déjà close. */
    @StringRes changes: Int = R.string.day_save_changes,
) {
    when {
        state.global != null -> BigButton(
            text = stringResource(
                when {
                    !state.closed -> R.string.day_save
                    state.dirty -> changes
                    else -> R.string.day_saved
                },
            ),
            onClick = onSave,
            enabled = state.dirty,
            colors = scoreColors(state.global),
        )

        // Catégories ou raison seules : on les garde, la note globale pourra venir plus tard.
        state.dirty -> BigButton(stringResource(R.string.day_save_without_global), onSave)

        // Des notes mais pas de note globale : on passe par l'écran de clôture.
        state.ownEstimate != null -> BigButton(stringResource(R.string.close_title), onClose)

        else -> BigButton(
            text = stringResource(R.string.day_slide_to_rate),
            onClick = {},
            enabled = false,
            colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.mutedText),
        )
    }
}

/** Proposé une fois, après une journée enregistrée. Ensuite, c'est dans les réglages. */
@Composable
private fun PlaceOffer(places: Places, date: LocalDate) {
    var answered by remember { mutableStateOf(places.wasAnswered) }
    val switch = rememberPlaceSwitch {
        answered = true
        // La note qui vient d'amener la question mérite aussi son lieu.
        places.onNoted(date)
    }
    if (answered) return
    Notice(stringResource(R.string.place_offer)) {
        TextButton(onClick = { switch(true) }) { Text(stringResource(R.string.place_offer_yes)) }
        TextButton(onClick = { switch(false) }) { Text(stringResource(R.string.place_offer_no)) }
    }
}

/** Proposé une fois après la mise à jour. Ensuite, c'est dans les réglages. */
@Composable
private fun CompletePhotosOffer(completer: PhotoCompleter, onOpen: () -> Unit) {
    var offered by remember { mutableStateOf(completer.wasOffered) }
    val remaining by remember { completer.remaining }.collectAsStateWithLifecycle(emptyList())
    val count = remaining.count { it.state == null }
    if (offered || count == 0) return
    fun answered() {
        completer.markOffered()
        offered = true
    }
    Notice(pluralStringResource(R.plurals.complete_offer, count, count)) {
        TextButton(
            onClick = {
                answered()
                onOpen()
            },
        ) { Text(stringResource(R.string.complete_offer_open)) }
        TextButton(onClick = ::answered) { Text(stringResource(R.string.complete_offer_later)) }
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

/** Dit que la note vient de la barre du widget, et permet de la garder ou de revenir à la dernière entrée normalement. */
@Composable
internal fun QuickNoteNotice(note: QuickNote, onValidate: () -> Unit, onUndo: () -> Unit) {
    val previous = note.previous?.let { stringResource(R.string.quick_note_before, Score.format(it)) }
    Notice(listOfNotNull(stringResource(R.string.quick_note), previous).joinToString("\n")) {
        TextButton(onClick = onValidate) { Text(stringResource(R.string.quick_note_validate)) }
        TextButton(onClick = onUndo) { Text(stringResource(R.string.quick_note_undo)) }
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
