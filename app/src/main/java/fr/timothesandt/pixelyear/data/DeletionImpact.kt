package fr.timothesandt.pixelyear.data

/** Ce que la suppression définitive d'une catégorie effacera ou changera. */
data class DeletionImpact(
    /** Journées où elle est notée pour la journée entière. */
    val days: Int,
    /** Moments où elle est notée, y compris ceux de [emptiedMoments]. */
    val moments: Int,
    /** Moments qui n'ont aucune autre note : ils sont supprimés aussi. */
    val emptiedMoments: Int,
    /** Journées sans note globale dont l'estimation change ou disparaît. */
    val changedEstimates: Int,
) {
    companion object {
        fun of(records: List<DayRecord>, categoryId: Long): DeletionImpact {
            val moments = records.flatMap { it.moments }.filter { moment -> moment.scores.any { it.criterionId == categoryId } }
            return DeletionImpact(
                days = records.count { record -> record.scores.any { it.criterionId == categoryId } },
                moments = moments.size,
                emptiedMoments = moments.count { it.without(categoryId) == null },
                changedEstimates = records.count {
                    it.day.globalScore == null && it.estimate != it.without(categoryId).estimate
                },
            )
        }
    }
}

/** Le moment après la suppression, ou `null` s'il n'a plus aucune note. */
private fun MomentRecord.without(categoryId: Long): MomentRecord? =
    copy(scores = scores.filter { it.criterionId != categoryId })
        .takeIf { it.moment.globalScore != null || it.scores.isNotEmpty() }

private fun DayRecord.without(categoryId: Long): DayRecord = copy(
    scores = scores.filter { it.criterionId != categoryId },
    moments = moments.mapNotNull { it.without(categoryId) },
)
