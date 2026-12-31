package fr.timothesandt.pixelyear.ui.day

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CriterionDao
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.JournalDao
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.domain.DayRules
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** [moment] nul : un moment nouveau, ou supprimé entre-temps. */
data class StoredMoment(val moment: MomentRecord?, val allCriteria: List<CriterionEntity>)

data class MomentEditorState(
    val global: Int?,
    val estimate: Int?,
    val reason: String,
    val categories: List<CategoryRow>,
) {
    /** Un moment a besoin d'au moins une note, globale ou de catégorie. */
    val canSave: Boolean get() = global != null || estimate != null

    companion object {
        fun of(stored: StoredMoment, draft: EntryDraft): MomentEditorState {
            val saved = stored.moment?.scores.orEmpty().associate { it.criterionId to it.score }
            val categories = categoryRows(stored.allCriteria, saved, draft)
            return MomentEditorState(
                global = if (draft.global != null) draft.global.score else stored.moment?.moment?.globalScore,
                estimate = DayRules.estimate(categories.mapNotNull { it.score }),
                reason = draft.reason ?: stored.moment?.moment?.reason.orEmpty(),
                categories = categories,
            )
        }
    }
}

/** Un moment à noter ([id] = 0) ou à corriger. */
class MomentViewModel(
    val date: LocalDate,
    val id: Long,
    private val journal: JournalDao,
    private val criteria: CriterionDao,
    private val savedState: SavedStateHandle,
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

    private var saving = false

    /** Heure choisie à la main ; nulle tant qu'elle n'a pas été touchée. */
    var chosenTime by mutableStateOf(savedState.get<String>(TIME)?.let(LocalTime::parse))
        private set

    val stored: StateFlow<StoredMoment?> = combine(journal.observeRecord(date), criteria.observeAll()) { record, all ->
        StoredMoment(record?.moments?.find { it.moment.id == id }, all)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setGlobal(score: Int?) = holder.setGlobal(Edit(score))

    fun setReason(reason: String) = holder.setReason(reason)

    fun setCategory(id: Long, score: Int?) = holder.setCategory(id, score)

    fun addCategory(name: String) {
        viewModelScope.launch { criteria.add(name) }
    }

    fun setTime(time: LocalTime) {
        chosenTime = time
        savedState[TIME] = time.toString()
    }

    fun save(state: MomentEditorState, time: LocalTime, onSaved: () -> Unit) {
        // Un double appui ne doit pas créer deux moments.
        if (saving) return
        saving = true
        val moment = MomentEntity(
            // Supprimé entre-temps, par un import par exemple : la saisie devient un moment nouveau.
            id = if (stored.value?.moment == null) 0 else id,
            date = date,
            time = time.truncatedTo(ChronoUnit.MINUTES),
            globalScore = state.global,
            reason = state.reason.trim().ifEmpty { null },
        )
        val scores = state.categories.mapNotNull { row -> row.score?.let { row.id to it } }.toMap()
        viewModelScope.launch {
            journal.saveMoment(moment, scores)
            onCategoriesNoted(date, scores.keys)
            onDaysChanged()
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            journal.deleteMoment(id)
            onDaysChanged()
            onDeleted()
        }
    }

    private companion object {
        const val TIME = "time"
    }
}

@Composable
fun momentViewModel(date: LocalDate, id: Long): MomentViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        key = "moment-$date-$id",
        factory = viewModelFactory {
            initializer {
                MomentViewModel(
                    date = date,
                    id = id,
                    journal = app.database.journalDao(),
                    criteria = app.database.criterionDao(),
                    savedState = createSavedStateHandle(),
                    onDaysChanged = app.widgets::dayEdited,
                    onCategoriesNoted = app.categoryReminders::dismiss,
                )
            }
        },
    )
}
