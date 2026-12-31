package fr.timothesandt.pixelyear.data

import androidx.room.Embedded
import androidx.room.Relation
import fr.timothesandt.pixelyear.domain.DayRules
import java.time.LocalDate

/** Un moment et les notes de ses catégories. */
data class MomentRecord(
    @Embedded val moment: MomentEntity,
    @Relation(parentColumn = "id", entityColumn = "moment_id")
    val scores: List<MomentScoreEntity> = emptyList(),
) {
    /** Sa note globale, sinon la moyenne de ses catégories. */
    val value: Int? get() = moment.globalScore ?: DayRules.estimate(scores.map { it.score })
}

/** Tout ce qui est enregistré pour une journée, lu d'un seul coup. */
data class DayRecord(
    @Embedded val day: DayEntity,
    @Relation(parentColumn = "date", entityColumn = "date")
    val scores: List<CriterionScoreEntity> = emptyList(),
    @Relation(entity = MomentEntity::class, parentColumn = "date", entityColumn = "date")
    val moments: List<MomentRecord> = emptyList(),
) {
    val estimate: Int?
        get() = estimate(scores.map { it.score })

    /** Estimation avec d'autres notes de la journée que celles enregistrées : une saisie en cours. */
    fun estimate(dayCategories: Collection<Int>): Int? = DayRules.estimate(
        dayCategories = dayCategories,
        momentCategories = moments.flatMap { moment -> moment.scores.map { it.score } },
        momentGlobals = moments.mapNotNull { it.moment.globalScore },
    )

    fun summary() = DaySummary(
        date = day.date,
        score = day.globalScore ?: estimate,
        estimated = !DayRules.isClosed(day.globalScore),
        reason = day.reason,
        manuallyMemorable = day.manuallyMemorable,
    )
}

/** Une journée telle que l'année, les statistiques et les widgets la montrent. */
data class DaySummary(
    val date: LocalDate,
    /** Note globale, sinon estimation ; nulle si rien n'est noté. */
    val score: Int?,
    /** Vrai si [score] n'est pas la note globale. */
    val estimated: Boolean = false,
    val reason: String? = null,
    val manuallyMemorable: Boolean = false,
)
