package fr.timothesandt.pixelyear.ui.day

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.CriterionScoreEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.domain.DayRules

/** Ce que la base contient pour une journée. */
data class StoredDay(
    val day: DayEntity?,
    val allCriteria: List<CriterionEntity>,
    val criterionScores: List<CriterionScoreEntity>,
    val moments: List<MomentEntity>,
    val previousDayClosed: Boolean,
    val previousDayHasMoments: Boolean,
)

/**
 * Modifications pas encore enregistrées. Un champ nul n'a pas été touché.
 * Dans [criteria], une note nulle demande de suivre à nouveau la note globale.
 */
data class DayDraft(
    val global: Int? = null,
    val criteria: Map<Long, Int?> = emptyMap(),
    val reason: String? = null,
) {
    val isEmpty: Boolean get() = this == DayDraft()
}

data class CriterionRow(val id: Long, val name: String, val own: Int?, val effective: Int?)

/** Ce que l'écran montre : la base, recouverte par les modifications en cours. */
data class DayEditorState(
    val global: Int?,
    val reason: String,
    val memorable: Boolean,
    val criteria: List<CriterionRow>,
    val moments: List<MomentEntity>,
    val proposal: Int?,
    val closed: Boolean,
    val dirty: Boolean,
) {
    companion object {
        fun of(stored: StoredDay, draft: DayDraft): DayEditorState {
            val global = draft.global ?: stored.day?.globalScore
            val saved = stored.criterionScores.associate { it.criterionId to it.score }
            return DayEditorState(
                global = global,
                reason = draft.reason ?: stored.day?.reason.orEmpty(),
                memorable = stored.day?.manuallyMemorable == true,
                criteria = stored.allCriteria.filter { !it.archived }.map {
                    val own = if (it.id in draft.criteria) draft.criteria[it.id] else saved[it.id]
                    CriterionRow(it.id, it.name, own, DayRules.effectiveCriterionScore(global, own))
                },
                moments = stored.moments,
                proposal = DayRules.proposeGlobalScore(stored.moments.map { it.score }),
                closed = DayRules.isClosed(stored.day?.globalScore),
                dirty = !draft.isEmpty,
            )
        }
    }
}
