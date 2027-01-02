package fr.timothesandt.pixelyear.data

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation
import fr.timothesandt.pixelyear.domain.DayRules
import java.time.LocalDate

/** Un moment et les notes de ses catégories. */
data class MomentRecord(
    @Embedded val moment: MomentEntity,
    @Relation(parentColumn = "id", entityColumn = "moment_id")
    val scores: List<MomentScoreEntity> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "moment_id")
    val place: MomentPlaceEntity? = null,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(MomentTagEntity::class, parentColumn = "moment_id", entityColumn = "tag_id"),
    )
    val tags: List<TagEntity> = emptyList(),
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
    /** Tous ceux qui comptent pour elle : les siens, ceux de ses moments et ceux de ses photos. */
    @Relation(
        parentColumn = "date",
        entityColumn = "id",
        associateBy = Junction(TaggedDayView::class, parentColumn = "date", entityColumn = "tag_id"),
    )
    val tags: List<TagEntity> = emptyList(),
    @Relation(parentColumn = "date", entityColumn = "date")
    val place: DayPlaceEntity? = null,
) {
    /** Notes de la journée qui comptent : une note automatique s'efface devant celle d'un moment. */
    val ownScores: List<CriterionScoreEntity>
        get() {
            val inMoments = moments.flatMap { moment -> moment.scores.map { it.criterionId } }.toSet()
            return scores.filterNot { it.automatic && it.criterionId in inMoments }
        }

    /** Estimation d'après la journée seule, sans ses périodes. */
    val estimate: Int? get() = estimate(ownScores.associate { it.criterionId to it.score }, moments)

    /** La journée vue par une seule catégorie ; `null` si ni elle ni ses [periods] ne la notent. */
    fun categoryValue(categoryId: Long, periods: PeriodValues = PeriodValues.NONE): CategoryValue? {
        val own = ownScores.find { it.criterionId == categoryId }?.score
        val fromMoments = moments.mapNotNull { moment -> moment.scores.find { it.criterionId == categoryId }?.score }
        DayRules.categoryScore(own, fromMoments)?.let { return CategoryValue(it, fromMoments = own == null) }
        return periods.categories[categoryId]?.let { CategoryValue(it.score, fromMoments = false, periods = it.periods) }
    }

    /**
     * La journée telle qu'on la montre : sa note globale, sinon celle de ses [periods], sinon son estimation,
     * où les périodes complètent les catégories qui manquent.
     */
    fun summary(periods: PeriodValues = PeriodValues.NONE): DaySummary {
        val own = ownScores.associate { it.criterionId to it.score }
        val fromPeriods = when {
            day.globalScore != null -> emptySet()
            periods.global != null -> periods.global.periods
            // Une estimation où la journée a sa part est la sienne, pas celle d'une période.
            own.isEmpty() && moments.isEmpty() -> periods.categories.values.flatMap { it.periods }.toSet()
            else -> emptySet()
        }
        return DaySummary(
            date = day.date,
            score = day.globalScore ?: periods.global?.score ?: estimate(own, moments, periods),
            estimated = day.globalScore == null && periods.global == null,
            periods = fromPeriods,
            reason = day.reason,
            manuallyMemorable = day.manuallyMemorable,
            memorableMoments = moments.filter { it.moment.memorable },
        )
    }

    companion object {
        /**
         * Estimation d'une journée dont les catégories valent [own], saisie en cours comprise. Une catégorie que
         * ni elle ni un moment ne notent vient des [periods], et pèse alors comme une note de la journée.
         */
        fun estimate(own: Map<Long, Int>, moments: List<MomentRecord>, periods: PeriodValues = PeriodValues.NONE): Int? {
            val inMoments = moments.flatMap { it.scores }
            val noted = own.keys + inMoments.map { it.criterionId }
            return DayRules.estimate(
                dayCategories = own.values + periods.categories.filterKeys { it !in noted }.values.map { it.score },
                momentCategories = inMoments.map { it.score },
                momentGlobals = moments.mapNotNull { it.moment.globalScore },
            )
        }
    }
}

data class CategoryValue(
    val score: Int,
    /** Vrai si la catégorie n'est notée que dans des moments. */
    val fromMoments: Boolean,
    /** Les périodes dont elle vient ; vide si la journée la note elle-même. */
    val periods: Set<Long> = emptySet(),
)

/** Une journée telle que l'année, les statistiques et les widgets la montrent. */
data class DaySummary(
    val date: LocalDate,
    /** Note globale, sinon celle des périodes, sinon estimation ; nulle si rien n'est noté. */
    val score: Int?,
    /** Vrai si [score] est calculé d'après les catégories et les moments. */
    val estimated: Boolean = false,
    /** Les périodes dont vient [score] ; vide si la journée a ses propres notes. */
    val periods: Set<Long> = emptySet(),
    val reason: String? = null,
    val manuallyMemorable: Boolean = false,
    /** Ses moments marqués d'une étoile, qui ne la rendent pas mémorable elle-même. */
    val memorableMoments: List<MomentRecord> = emptyList(),
)
