package fr.timothesandt.pixelyear.ui.day

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.QuickNote
import fr.timothesandt.pixelyear.domain.DayRules

/** Ce que la base contient pour une journée. */
data class StoredDay(
    /** Nul si rien n'a jamais été enregistré ce jour-là. */
    val record: DayRecord?,
    val allCriteria: List<CriterionEntity>,
    val previousDayClosed: Boolean = true,
    val previousDayHasNotes: Boolean = false,
    /** Renseigné si la note globale vient de la barre du widget. */
    val quickNote: QuickNote? = null,
    /** Celles qui couvrent la journée, avec ou sans note. */
    val periods: List<PeriodEntity> = emptyList(),
) {
    val moments: List<MomentRecord>
        get() = record?.moments.orEmpty().sortedWith(compareBy({ it.moment.time }, { it.moment.id }))
}

/** Ce que l'écran montre : la base, recouverte par les modifications en cours. */
data class DayEditorState(
    val global: Int?,
    /** Valeur tirée des catégories et des moments, saisie en cours comprise. */
    val estimate: Int?,
    /** Note de la période qui couvre la journée ; ne la clôt pas. */
    val period: Int?,
    val reason: String,
    val memorable: Boolean,
    val categories: List<CategoryRow>,
    val moments: List<MomentRecord>,
    val closed: Boolean,
    val dirty: Boolean,
) {
    companion object {
        fun of(stored: StoredDay, draft: EntryDraft): DayEditorState {
            val day = stored.record?.day
            val own = stored.record?.ownScores.orEmpty()
            val categories = categoryRows(
                all = stored.allCriteria,
                saved = own.associate { it.criterionId to it.score },
                draft = draft,
                automatic = own.filter { it.automatic }.map { it.criterionId }.toSet(),
            )
            val scores = categories.mapNotNull { it.score }
            return DayEditorState(
                global = draft.global?.score ?: day?.globalScore,
                estimate = stored.record?.estimate(scores) ?: DayRules.estimate(scores),
                period = stored.periods.firstNotNullOfOrNull { it.score },
                reason = draft.reason ?: day?.reason.orEmpty(),
                memorable = day?.manuallyMemorable == true,
                categories = categories,
                moments = stored.moments,
                closed = DayRules.isClosed(day?.globalScore),
                dirty = !draft.isEmpty,
            )
        }
    }
}
