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
    savedState: SavedStateHandle,
    private val onClosed: (LocalDate) -> Unit,
    private val onDaysChanged: () -> Unit,
    private val onCategoriesNoted: (LocalDate, Collection<Long>) -> Unit,
) : ViewModel() {
    private val holder = DraftHolder(savedState)
    val draft: EntryDraft get() = holder.draft

    init {
        viewModelScope.launch {
            criteria.observeAll().collect { all -> holder.keepOnly(all.map { it.id }.toSet()) }
        }
    }

    /** Nul tant que la base n'a pas répondu. */
    val stored: StateFlow<StoredDay?> = combine(
        journal.observeRecord(date),
        criteria.observeAll(),
        journal.observeRecord(date.minusDays(1)),
    ) { record, all, previous ->
        StoredDay(
            record = record,
            allCriteria = all,
            previousDayClosed = previous?.day?.globalScore != null,
            previousDayHasNotes = previous?.estimate != null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** [score] nul : abandonne la note en cours de saisie. */
    fun setGlobal(score: Int?) = holder.setGlobal(score?.let(::Edit))

    fun setReason(reason: String) = holder.setReason(reason)

    /** [score] nul : efface la note de la catégorie. */
    fun setCategory(id: Long, score: Int?) = holder.setCategory(id, score)

    fun merge(other: EntryDraft) = holder.merge(other)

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

    /** Enregistre la saisie. La journée n'est close que si [global] est donné, choisi par la personne. */
    fun save(global: Int?, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            holder.keepOnly(criteria.observeAll().first().map { it.id }.toSet())
            val saving = draft
            val scores = saving.categories.mapValues { it.value.score }
            val before = stored.first { it != null }?.record?.day?.reason
            val reason = (saving.reason ?: before)?.trim()?.ifEmpty { null }
            journal.saveDay(date, global, reason, scores)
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
                    savedState = createSavedStateHandle(),
                    onClosed = app.reminders::dismiss,
                    onDaysChanged = app.widgets::dayEdited,
                    onCategoriesNoted = { day, categories ->
                        app.categoryReminders.dismiss(day, categories)
                        app.sleep.dismiss(day, categories)
                    },
                )
            }
        },
    )
}
