package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Ce qui empêche d'enregistrer une période telle quelle. */
enum class PeriodProblem {
    /** Un seul jour se note comme une journée. */
    TOO_SHORT,
    IN_FUTURE,

    /** Ni note ni texte. */
    EMPTY,
}

object PeriodRules {
    /** Pas de maximum. */
    const val SHORTEST = 2

    /** Nombre de jours, premier et dernier compris. */
    fun length(start: LocalDate, end: LocalDate): Int = ChronoUnit.DAYS.between(start, end).toInt() + 1

    /** [hasContent] : elle a au moins une note, globale ou de catégorie, ou un texte. */
    fun problem(start: LocalDate, end: LocalDate, hasContent: Boolean, today: LocalDate): PeriodProblem? = when {
        length(start, end) < SHORTEST -> PeriodProblem.TOO_SHORT
        end > today -> PeriodProblem.IN_FUTURE
        !hasContent -> PeriodProblem.EMPTY
        else -> null
    }
}
