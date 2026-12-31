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
    /** Périodes où elle est notée, y compris celles de [emptiedPeriods]. */
    val periods: Int = 0,
    /** Périodes sans autre note ni texte : elles sont supprimées aussi. */
    val emptiedPeriods: Int = 0,
) {
    companion object {
        fun of(records: List<DayRecord>, categoryId: Long, periods: List<PeriodRecord> = emptyList()): DeletionImpact {
            val moments = records.flatMap { it.moments }.filter { moment -> moment.scores.any { it.criterionId == categoryId } }
            val noted = periods.filter { period -> period.scores.any { it.criterionId == categoryId } }
            // Une note globale ne change jamais : ce qui diffère est une estimation, y compris sur les jours d'une période.
            val before = daySummaries(records, periods).associate { it.date to it.score }
            val after = daySummaries(records.map { it.without(categoryId) }, periods.mapNotNull { it.without(categoryId) })
                .associate { it.date to it.score }
            return DeletionImpact(
                days = records.count { record -> record.scores.any { it.criterionId == categoryId } },
                moments = moments.size,
                emptiedMoments = moments.count { it.without(categoryId) == null },
                changedEstimates = (before.keys + after.keys).count { before[it] != after[it] },
                periods = noted.size,
                emptiedPeriods = noted.count { it.without(categoryId) == null },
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

/** La période après la suppression, ou `null` s'il ne reste ni note ni texte. */
private fun PeriodRecord.without(categoryId: Long): PeriodRecord? =
    copy(scores = scores.filter { it.criterionId != categoryId })
        .takeIf { it.value != null || !it.period.text.isNullOrBlank() }
