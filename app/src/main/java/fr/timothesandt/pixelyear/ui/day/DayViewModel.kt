package fr.timothesandt.pixelyear.ui.day

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CriterionDao
import fr.timothesandt.pixelyear.data.JournalDao
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PeriodDao
import fr.timothesandt.pixelyear.data.QuickNoteStore
import fr.timothesandt.pixelyear.data.of
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** Une journée et ses modifications en cours. Un modèle par date : un brouillon ne change jamais de jour. */
class DayViewModel(
    val date: LocalDate,
    private val journal: JournalDao,
    private val criteria: CriterionDao,
    periods: PeriodDao,
    private val savedState: SavedStateHandle,
    private val onClosed: (LocalDate) -> Unit,
    private val quickNotes: QuickNoteStore,
    private val onUndoQuickNote: (LocalDate) -> Unit,
    private val onValidateQuickNote: (LocalDate) -> Unit,
    private val onDaysChanged: () -> Unit,
    private val onCategoriesNoted: (LocalDate, Collection<Long>) -> Unit,
    private val onSaveMoment: suspend (MomentEntity, Map<Long, Int>) -> Unit,
    private val onNoted: (LocalDate) -> Unit = {},
) : ViewModel() {
    private val holder = DraftHolder(savedState)
    val draft: EntryDraft get() = holder.draft

    init {
        dropOutdatedGlobal()
        viewModelScope.launch { quickNotes.gestures.collect { dropOutdatedGlobal() } }
        viewModelScope.launch {
            criteria.observeAll().collect { all -> holder.keepOnly(all.map { it.id }.toSet()) }
        }
    }

    /** Nul tant que la base n'a pas répondu. */
    val stored: StateFlow<StoredDay?> = combine(
        journal.observeRecord(date),
        criteria.observeAll(),
        journal.observeRecord(date.minusDays(1)),
        quickNotes.notes,
        periods.observeAll(),
    ) { record, all, previous, notes, allPeriods ->
        StoredDay(
            record = record,
            allCriteria = all,
            // Passée et couverte par une période notée, la veille n'a plus rien à demander.
            previousDayClosed = previous?.day?.globalScore != null ||
                allPeriods.any { it.period.score != null && date.minusDays(1) in it },
            previousDayHasNotes = previous?.estimate != null,
            quickNote = notes.of(date, record?.day?.globalScore),
            periods = allPeriods.filter { date in it },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** [score] nul : abandonne la note en cours de saisie. */
    fun setGlobal(score: Int?) {
        holder.setGlobal(score?.let(::Edit))
        savedState[GESTURE] = quickNotes.gestureOf(date)
    }

    /** Le dernier geste l'emporte : une note en cours s'efface si le widget a changé celle du jour depuis. */
    private fun dropOutdatedGlobal() {
        if (draft.global != null && savedState[GESTURE] ?: 0 != quickNotes.gestureOf(date)) holder.setGlobal(null)
    }

    fun setReason(reason: String) = holder.setReason(reason)

    /** [score] nul : efface la note de la catégorie. */
    fun setCategory(id: Long, score: Int?) = holder.setCategory(id, score)

    fun merge(other: EntryDraft) {
        holder.merge(other)
        savedState[GESTURE] = quickNotes.gestureOf(date)
    }

    /** Remet la note d'avant celle du widget. Le reste de la saisie en cours n'est pas touché. */
    fun undoQuickNote() = onUndoQuickNote(date)

    /** Garde la note du widget telle quelle. */
    fun validateQuickNote() = onValidateQuickNote(date)

    fun discard() = holder.clear()

    /** La saisie ira dans un moment nouveau, et pas dans la journée. */
    var asMoment by mutableStateOf(savedState[AS_MOMENT] ?: false)
        private set

    /** Heure du moment choisie à la main ; nulle tant qu'elle n'a pas été touchée. */
    var momentTime by mutableStateOf(savedState.get<String>(MOMENT_TIME)?.let(LocalTime::parse))
        private set

    fun changeMomentTime(time: LocalTime) {
        momentTime = time
        savedState[MOMENT_TIME] = time.toString()
    }

    /**
     * Change où ira la saisie, sans rien en perdre. Seul ce qui vient d'être écrit passe dans le moment :
     * le texte que la journée avait déjà reste à elle, et revient si l'on change d'avis.
     */
    fun saveAs(moment: Boolean) {
        if (moment == asMoment) return
        val day = stored.value?.record?.day?.reason
        if (moment) {
            val own = OwnReason.of(day, draft.reason)
            savedState[SEPARATOR] = own.separator
            holder.setReason(own.text)
        } else {
            holder.setReason(OwnReason(null, savedState[SEPARATOR]).backTo(day, draft.reason))
        }
        asMoment = moment
        savedState[AS_MOMENT] = moment
    }

    /** L'étoile du moment à créer. Celle de la journée est à part. */
    var momentMemorable by mutableStateOf(savedState.get<Boolean>(MOMENT_MEMORABLE) ?: false)
        private set

    fun markMoment(memorable: Boolean) {
        momentMemorable = memorable
        savedState[MOMENT_MEMORABLE] = memorable
    }

    private var savingMoment = false

    /** La journée garde sa note, son texte et ses catégories. */
    fun saveMoment(state: MomentEditorState, time: LocalTime, afterMidnight: Boolean, onSaved: () -> Unit) {
        // Un double appui ne doit pas créer deux moments.
        if (savingMoment || !state.canSave) return
        savingMoment = true
        viewModelScope.launch {
            val known = criteria.observeAll().first().map { it.id }.toSet()
            val scores = state.scores.filterKeys { it in known }
            onSaveMoment(state.toMoment(date, time, afterMidnight, momentMemorable), scores)
            onCategoriesNoted(date, scores.keys)
            discard()
            markMoment(false)
            onSaved()
        }
    }

    fun addCategory(name: String) {
        viewModelScope.launch { criteria.add(name) }
    }

    /** Enregistré tout de suite : marquer une journée ne la clôt pas. */
    fun setMemorable(memorable: Boolean) {
        viewModelScope.launch {
            journal.setManuallyMemorable(date, memorable)
            onDaysChanged()
        }
    }

    /**
     * Enregistre la saisie. La note globale n'est écrite que si la personne l'a choisie, dans la saisie
     * ou par [chosen] : celle de l'écran peut avoir changé dans le widget entre-temps.
     * [validates] : enregistrer autre chose accepte aussi la note du widget.
     */
    fun save(chosen: Int? = null, validates: Boolean = false, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            dropOutdatedGlobal()
            holder.keepOnly(criteria.observeAll().first().map { it.id }.toSet())
            val saving = draft
            val global = chosen ?: saving.global?.score
            val scores = saving.categories.mapValues { it.value.score }
            val before = stored.first { it != null }?.record?.day
            val reason = (saving.reason ?: before?.reason)?.trim()?.ifEmpty { null }
            journal.saveDay(date, global, reason, scores)
            onNoted(date)
            if (global != null || validates) quickNotes.validate(date)
            if (global != null) onClosed(date)
            onCategoriesNoted(date, scores.keys)
            onDaysChanged()
            // Attend de relire la saisie avant d'effacer le brouillon, sinon l'écran clignote.
            stored.first { it?.record?.let { saved ->
                val own = saved.scores.associate { score -> score.criterionId to score.score }
                (global == null || saved.day.globalScore == global) && saved.day.reason == reason &&
                    scores.all { (id, score) -> own[id] == score }
            } == true }
            if (draft == saving) discard()
            onSaved()
        }
    }

    private companion object {
        /** Nombre de gestes du widget au moment où la note en cours a été choisie. */
        const val GESTURE = "gesture"
        const val AS_MOMENT = "as_moment"
        const val MOMENT_TIME = "moment_time"
        const val MOMENT_MEMORABLE = "moment_memorable"
        const val SEPARATOR = "separator"
    }
}

@Composable
fun dayViewModel(
    date: LocalDate,
    owner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
): DayViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        viewModelStoreOwner = owner,
        key = "day-$date",
        factory = viewModelFactory {
            initializer {
                DayViewModel(
                    date = date,
                    journal = app.database.journalDao(),
                    criteria = app.database.criterionDao(),
                    periods = app.database.periodDao(),
                    savedState = createSavedStateHandle(),
                    onClosed = app.reminders::dismiss,
                    quickNotes = app.quickNotes,
                    onUndoQuickNote = { app.widgets.undoQuickRate(it) },
                    onValidateQuickNote = { app.widgets.validateQuickRate(it) },
                    onDaysChanged = app.widgets::refresh,
                    onCategoriesNoted = { day, categories ->
                        app.categoryReminders.dismiss(day, categories)
                        app.sleep.dismiss(day, categories)
                    },
                    onSaveMoment = app.widgets::saveQuickMoment,
                    onNoted = { app.places.onNoted(it) },
                )
            }
        },
    )
}
