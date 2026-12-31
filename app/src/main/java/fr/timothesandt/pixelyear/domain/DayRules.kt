package fr.timothesandt.pixelyear.domain

import kotlin.math.roundToInt

object DayRules {
    /** Une journée est close dès qu'elle a une note globale, et seulement dans ce cas. */
    fun isClosed(globalScore: Int?): Boolean = globalScore != null

    /** Un critère suit la note globale, sauf s'il a sa propre note. */
    fun effectiveCriterionScore(globalScore: Int?, ownScore: Int?): Int? = ownScore ?: globalScore

    /** Note propre à enregistrer pour un critère, ou `null` s'il doit simplement suivre la note globale. */
    fun ownCriterionScore(globalScore: Int?, chosen: Int): Int? =
        Score.requireValid(chosen).takeIf { it != globalScore }

    /**
     * Moyenne de tous les moments de la journée, quelle que soit leur cible.
     * Ce n'est qu'une proposition : elle ne clôt jamais la journée sans validation.
     */
    fun proposeGlobalScore(momentScores: List<Int>): Int? =
        momentScores.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
}
