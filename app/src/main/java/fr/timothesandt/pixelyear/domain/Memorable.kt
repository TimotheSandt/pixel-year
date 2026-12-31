package fr.timothesandt.pixelyear.domain

import java.time.LocalDate

enum class MemorableReason { MANUAL, VERY_HIGH, VERY_LOW }

/** Seuils, inclus, au-delà desquels une journée notée ou estimée est mémorable d'elle-même. */
data class MemorableThresholds(val high: Int = 90, val low: Int = 10) {
    init {
        Score.requireValid(high)
        Score.requireValid(low)
        require(low < high) { "Le seuil bas ($low) doit rester sous le seuil haut ($high)" }
    }
}

/** Raisons pour lesquelles une journée est mémorable ; vide si elle ne l'est pas. */
fun memorableReasons(
    globalScore: Int?,
    manuallyMemorable: Boolean,
    thresholds: MemorableThresholds = MemorableThresholds(),
): Set<MemorableReason> = buildSet {
    if (manuallyMemorable) add(MemorableReason.MANUAL)
    if (globalScore != null && globalScore >= thresholds.high) add(MemorableReason.VERY_HIGH)
    if (globalScore != null && globalScore <= thresholds.low) add(MemorableReason.VERY_LOW)
}

/** Ce qui distingue une journée dans son année. */
enum class YearRecord { HIGHEST, LOWEST }

/**
 * Record de l'année tenu par [day], s'il y en a un.
 * Aucun tant que toutes les journées ont la même note : il n'y a rien à comparer.
 */
fun YearStats.recordOf(day: LocalDate): YearRecord? = when {
    highest.score == lowest.score -> null
    day in highest.dates -> YearRecord.HIGHEST
    day in lowest.dates -> YearRecord.LOWEST
    else -> null
}
