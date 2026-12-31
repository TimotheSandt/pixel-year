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
    /** Notes de la journée qui comptent : une note automatique s'efface devant celle d'un moment. */
    val ownScores: List<CriterionScoreEntity>
        get() {
            val inMoments = moments.flatMap { moment -> moment.scores.map { it.criterionId } }.toSet()
            return scores.filterNot { it.automatic && it.criterionId in inMoments }
        }

    val estimate: Int?
        get() = estimate(ownScores.map { it.score })

    /** Estimation avec d'autres notes de la journée que celles enregistrées : une saisie en cours. */
    fun estimate(dayCategories: Collection<Int>): Int? = DayRules.estimate(
        dayCategories = dayCategories,
        momentCategories = moments.flatMap { moment -> moment.scores.map { it.score } },
        momentGlobals = moments.mapNotNull { it.moment.globalScore },
    )

    /** La journée vue par une seule catégorie ; `null` si elle n'y est pas notée. */
    fun categoryValue(categoryId: Long): CategoryValue? {
        val own = ownScores.find { it.criterionId == categoryId }?.score
        val fromMoments = moments.mapNotNull { moment -> moment.scores.find { it.criterionId == categoryId }?.score }
        return DayRules.categoryScore(own, fromMoments)?.let { CategoryValue(it, fromMoments = own == null) }
    }

    /** [period] : la période notée qui couvre la journée. Sa note passe avant une simple estimation. */
    fun summary(period: PeriodEntity? = null): DaySummary {
        val fromPeriod = period?.takeIf { day.globalScore == null && it.score != null }
        return DaySummary(
            date = day.date,
            score = day.globalScore ?: fromPeriod?.score ?: estimate,
            estimated = !DayRules.isClosed(day.globalScore) && fromPeriod == null,
            periodId = fromPeriod?.id,
            reason = day.reason,
            manuallyMemorable = day.manuallyMemorable,
        )
    }
}

data class CategoryValue(
    val score: Int,
    /** Vrai si la catégorie n'est notée que dans des moments. */
    val fromMoments: Boolean,
)

/** Une journée telle que l'année, les statistiques et les widgets la montrent. */
data class DaySummary(
    val date: LocalDate,
    /** Note globale, sinon celle de la période, sinon estimation ; nulle si rien n'est noté. */
    val score: Int?,
    /** Vrai si [score] est calculé d'après les catégories et les moments. */
    val estimated: Boolean = false,
    /** La période dont vient [score] ; nulle si la journée a sa propre note. */
    val periodId: Long? = null,
    val reason: String? = null,
    val manuallyMemorable: Boolean = false,
)
