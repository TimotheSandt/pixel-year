package fr.timothesandt.pixelyear.ui.day

import androidx.compose.runtime.Composable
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
                )
            }
        },
    )
}
