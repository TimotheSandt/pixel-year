package fr.timothesandt.pixelyear.data

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation
import fr.timothesandt.pixelyear.domain.DayRules
import java.time.LocalDate

/** Une période, les notes de ses catégories, ses photos et ses tags. */
data class PeriodRecord(
    @Embedded val period: PeriodEntity,
    @Relation(parentColumn = "id", entityColumn = "period_id")
    val scores: List<PeriodScoreEntity> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "period_id")
    val photos: List<PeriodPhotoEntity> = emptyList(),
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(PeriodTagEntity::class, parentColumn = "period_id", entityColumn = "tag_id"),
    )
    val tags: List<TagEntity> = emptyList(),
    /** Ceux de ses photos. Ils la font retrouver, sans compter pour tous ses jours. */
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(PeriodMediaTagView::class, parentColumn = "period_id", entityColumn = "tag_id"),
    )
    val mediaTags: List<TagEntity> = emptyList(),
) {
    /** Reste-t-il quelque chose à garder ? Des photos seules suffisent une fois la période créée. */
    val hasContent: Boolean get() = value != null || !period.text.isNullOrBlank() || photos.isNotEmpty() || tags.isNotEmpty()

    /** Sa note globale, sinon la moyenne de ses catégories ; nulle si elle n'a qu'un texte. */
    val value: Int? get() = period.score ?: DayRules.estimate(scores.map { it.score })

    operator fun contains(date: LocalDate): Boolean = date in period.start..period.end
}

/** Une valeur tirée de [periods], les identifiants des périodes qui la donnent. */
data class PeriodValue(val score: Int, val periods: Set<Long>)

/**
 * Ce que les périodes d'une journée lui donnent. Plusieurs périodes comptent à égalité : c'est leur moyenne.
 * Une note globale ne remplit jamais une catégorie.
 */
class PeriodValues(covering: List<PeriodRecord> = emptyList()) {
    val global: PeriodValue? = value(covering.mapNotNull { period -> period.period.score?.let { period.period.id to it } })

    val categories: Map<Long, PeriodValue> = covering
        .flatMap { period -> period.scores.map { it.criterionId to (period.period.id to it.score) } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, scores) -> checkNotNull(value(scores)) }

    private fun value(scores: List<Pair<Long, Int>>): PeriodValue? =
        DayRules.mean(scores.map { it.second })?.let { mean -> PeriodValue(mean, scores.map { it.first }.toSet()) }

    companion object {
        val NONE = PeriodValues()
    }
}
