package fr.timothesandt.pixelyear.ui.day

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import fr.timothesandt.pixelyear.data.CriterionEntity
import java.time.LocalDate

/** Une note touchée. [score] nul : elle a été effacée. */
data class Edit(val score: Int?)

/** Modifications pas encore enregistrées d'une journée ou d'un moment. Ce qui est absent n'a pas été touché. */
data class EntryDraft(
    val global: Edit? = null,
    val categories: Map<Long, Edit> = emptyMap(),
    val reason: String? = null,
) {
    val isEmpty: Boolean get() = this == EntryDraft()
}

/** Une saisie commencée dans la petite fenêtre et continuée dans l'app, toujours pas enregistrée. */
data class HandedDraft(val date: LocalDate, val draft: EntryDraft)

/** Une catégorie à l'écran. [score] nul : pas notée. */
data class CategoryRow(
    val id: Long,
    val name: String,
    val score: Int?,
    /** La note vient de la nuit et n'a pas encore été touchée. */
    val automatic: Boolean = false,
    /** Ce que donnent les périodes quand la journée ne note pas la catégorie. Jamais enregistré. */
    val fromPeriods: Int? = null,
)

/** Les catégories actives, et celles archivées depuis mais déjà notées ici, avec le brouillon par-dessus. */
internal fun categoryRows(
    all: List<CriterionEntity>,
    saved: Map<Long, Int>,
    draft: EntryDraft,
    automatic: Set<Long> = emptySet(),
    fromPeriods: Map<Long, Int> = emptyMap(),
): List<CategoryRow> =
    all.filter { !it.archived || it.id in saved || it.id in fromPeriods }.map { category ->
        val edit = draft.categories[category.id]
        val score = if (edit != null) edit.score else saved[category.id]
        CategoryRow(
            id = category.id,
            name = category.name,
            score = score,
            automatic = edit == null && category.id in automatic,
            fromPeriods = fromPeriods[category.id].takeIf { score == null },
        )
    }

/** Garde le brouillon si Android ferme l'app en arrière-plan. */
class DraftHolder(private val savedState: SavedStateHandle) {
    var draft by mutableStateOf(restore())
        private set

    fun setGlobal(edit: Edit?) = update(draft.copy(global = edit))

    fun setReason(reason: String) = update(draft.copy(reason = reason))

    fun setCategory(id: Long, score: Int?) = update(draft.copy(categories = draft.categories + (id to Edit(score))))

    /** Reprend une saisie commencée ailleurs. Elle est plus récente : elle l'emporte, champ par champ. */
    fun merge(other: EntryDraft) = update(
        EntryDraft(
            global = other.global ?: draft.global,
            categories = draft.categories + other.categories,
            reason = other.reason ?: draft.reason,
        ),
    )

    fun clear() = update(EntryDraft())

    /** Oublie les notes en cours des catégories supprimées entre-temps : la base les refuserait. */
    fun keepOnly(ids: Set<Long>) {
        if (!ids.containsAll(draft.categories.keys)) {
            update(draft.copy(categories = draft.categories.filterKeys { it in ids }))
        }
    }

    private fun update(new: EntryDraft) {
        draft = new
        savedState[GLOBAL] = new.global?.let { it.score ?: CLEARED }
        savedState[REASON] = new.reason
        savedState[CATEGORIES] = new.categories.keys.toLongArray()
        savedState[SCORES] = new.categories.values.map { it.score ?: CLEARED }.toIntArray()
    }

    private fun restore(): EntryDraft {
        fun edit(value: Int) = Edit(value.takeIf { it != CLEARED })
        val ids = savedState.get<LongArray>(CATEGORIES) ?: LongArray(0)
        val scores = savedState.get<IntArray>(SCORES) ?: IntArray(0)
        return EntryDraft(
            global = savedState.get<Int>(GLOBAL)?.let(::edit),
            categories = ids.zip(scores.toList()).associate { (id, score) -> id to edit(score) },
            reason = savedState[REASON],
        )
    }

    private companion object {
        const val GLOBAL = "global"
        const val REASON = "reason"
        const val CATEGORIES = "categories"
        const val SCORES = "scores"
        const val CLEARED = -1
    }
}
