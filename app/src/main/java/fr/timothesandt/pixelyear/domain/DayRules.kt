package fr.timothesandt.pixelyear.domain

import kotlin.math.roundToInt

object DayRules {
    /** Dans une estimation, une catégorie notée pour la journée pèse deux fois celle d'un moment. */
    const val DAY_WEIGHT = 2
    const val MOMENT_WEIGHT = 1

    /** Une journée est close dès qu'elle a une note globale, et seulement dans ce cas. */
    fun isClosed(globalScore: Int?): Boolean = globalScore != null

    /**
     * Valeur d'une journée ou d'un moment sans note globale, ou `null` s'il n'y a rien pour l'estimer.
     * Moyenne pondérée des catégories notées ; sans catégorie, moyenne des notes globales des moments.
     * Ce n'est qu'une estimation : elle ne clôt jamais la journée.
     */
    fun estimate(
        dayCategories: Collection<Int>,
        momentCategories: Collection<Int> = emptyList(),
        momentGlobals: Collection<Int> = emptyList(),
    ): Int? {
        val weight = dayCategories.size * DAY_WEIGHT + momentCategories.size * MOMENT_WEIGHT
        if (weight == 0) return mean(momentGlobals)
        val total = dayCategories.sum() * DAY_WEIGHT + momentCategories.sum() * MOMENT_WEIGHT
        return (total.toDouble() / weight).roundToInt()
    }

    /** Moyenne simple arrondie, ou `null` s'il n'y a rien. */
    fun mean(scores: Collection<Int>): Int? = scores.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    /** Valeur d'une catégorie pour un jour : sa note de la journée, sinon la moyenne de ses moments. */
    fun categoryScore(dayScore: Int?, momentScores: Collection<Int>): Int? =
        dayScore ?: mean(momentScores)
}
