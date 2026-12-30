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
    criteria: CriterionDao,
    private val savedState: SavedStateHandle,
    private val onClosed: (LocalDate) -> Unit,
    private val onDaysChanged: () -> Unit,
) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val stored: StateFlow<StoredDay?> = combine(
        combine(journal.observeDay(date), journal.observeCriterionScores(date), ::Pair),
        criteria.observeAll(),
        journal.observeMoments(date),
        combine(journal.observeDay(date.minusDays(1)), journal.observeMoments(date.minusDays(1)), ::Pair),
    ) { (day, scores), allCriteria, moments, (previousDay, previousMoments) ->
        StoredDay(
            day = day,
            allCriteria = allCriteria,
            criterionScores = scores,
            moments = moments,
            previousDayClosed = previousDay?.globalScore != null,
            previousDayHasMoments = previousMoments.isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Gardé si Android ferme l'app en arrière-plan. */
    var draft by mutableStateOf(restoreDraft())
        private set

    fun setGlobal(score: Int) = edit(draft.copy(global = score))

    fun setReason(reason: String) = edit(draft.copy(reason = reason))

    /** [score] nul : le critère suit à nouveau la note globale. */
    fun setCriterion(id: Long, score: Int?) = edit(draft.copy(criteria = draft.criteria + (id to score)))

    fun discard() = edit(DayDraft())

    /** Enregistré tout de suite : marquer une journée ne la clôt pas. */
    fun setMemorable(memorable: Boolean) {
        viewModelScope.launch {
            journal.setManuallyMemorable(date, memorable)
            onDaysChanged()
        }
    }

    /** Clôt la journée avec [global], choisi explicitement par la personne. */
    fun save(global: Int, onSaved: () -> Unit = {}) {
        val saving = draft
        viewModelScope.launch {
            val reason = (saving.reason ?: stored.first { it != null }?.day?.reason)?.trim()?.ifEmpty { null }
            journal.saveDay(date, global, reason, saving.criteria)
            onClosed(date)
            onDaysChanged()
            // Attend de relire la note avant d'effacer le brouillon, sinon l'écran clignote.
            stored.first { it?.day?.globalScore == global && it.day.reason == reason }
            if (draft == saving) discard()
            onSaved()
        }
    }

    fun saveMoment(moment: MomentEntity) {
        viewModelScope.launch {
            if (moment.id == 0L) journal.addMoment(moment) else journal.updateMoment(moment)
        }
    }

    fun deleteMoment(moment: MomentEntity) {
        viewModelScope.launch { journal.deleteMoment(moment) }
    }

    private fun edit(new: DayDraft) {
        draft = new
        savedState[KEY_GLOBAL] = new.global
        savedState[KEY_REASON] = new.reason
        savedState[KEY_CRITERIA] = new.criteria.keys.toLongArray()
        savedState[KEY_SCORES] = new.criteria.values.map { it ?: FOLLOW }.toIntArray()
    }

    private fun restoreDraft(): DayDraft {
        val ids = savedState.get<LongArray>(KEY_CRITERIA) ?: LongArray(0)
        val scores = savedState.get<IntArray>(KEY_SCORES) ?: IntArray(0)
        return DayDraft(
            global = savedState[KEY_GLOBAL],
            criteria = ids.zip(scores.toList()).associate { (id, score) -> id to score.takeIf { it != FOLLOW } },
            reason = savedState[KEY_REASON],
        )
    }

    private companion object {
        const val KEY_GLOBAL = "global"
        const val KEY_REASON = "reason"
        const val KEY_CRITERIA = "criteria"
        const val KEY_SCORES = "scores"
        const val FOLLOW = -1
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
                    onDaysChanged = app.widgets::refresh,
                )
            }
        },
    )
}
