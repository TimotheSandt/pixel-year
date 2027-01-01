package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Des jours d'affilée en train d'être choisis au doigt. [moving] suit le doigt, [fixed] ne bouge pas :
 * l'un peut passer de l'autre côté sans rien casser.
 */
data class DaySelection(val fixed: LocalDate, val moving: LocalDate) {
    val start: LocalDate get() = minOf(fixed, moving)
    val end: LocalDate get() = maxOf(fixed, moving)
    val days: Int get() = PeriodRules.length(start, end)

    /** Assez de jours pour une période ? */
    val isPeriod: Boolean get() = days >= PeriodRules.SHORTEST

    operator fun contains(day: LocalDate): Boolean = day in start..end

    /** Amène l'extrémité tenue sur [day], sans dépasser [last]. */
    fun moveTo(day: LocalDate, last: LocalDate): DaySelection = copy(moving = minOf(day, last))

    /** Reprend l'extrémité la plus proche de [day], par exemple quand elle est dans une autre année. */
    fun holdingNearest(day: LocalDate): DaySelection {
        val toStart = abs(ChronoUnit.DAYS.between(start, day))
        val toEnd = abs(ChronoUnit.DAYS.between(end, day))
        return if (toStart < toEnd) holdingStart() else holdingEnd()
    }

    /** Déplace chaque extrémité sans qu'elles se croisent ni dépassent [last] ; nul si c'est impossible. */
    fun shift(startBy: Long, endBy: Long, last: LocalDate): DaySelection? {
        val newStart = start.plusDays(startBy)
        val newEnd = end.plusDays(endBy)
        return DaySelection(newStart, newEnd).takeIf { newStart <= newEnd && newEnd <= last }
    }

    /** Une extrémité est-elle hors de [year] ? */
    fun leaves(year: Int): Boolean = start.year != year || end.year != year

    /** Reprend le premier jour ; le dernier ne bouge plus. */
    fun holdingStart() = DaySelection(fixed = end, moving = start)

    /** Reprend le dernier jour ; le premier ne bouge plus. */
    fun holdingEnd() = DaySelection(fixed = start, moving = end)
}

enum class PixelSide { TOP, BOTTOM, LEFT, RIGHT }

/** Le tour des jours de [selection] : les côtés de pixel qui ne touchent pas un autre jour choisi. */
fun border(selection: DaySelection, days: Iterable<LocalDate>, grid: PixelGrid): List<Pair<LocalDate, PixelSide>> =
    days.filter { it in selection }.flatMap { day ->
        fun LocalDate?.isOut() = this == null || this !in selection
        buildList {
            if (grid.above(day).isOut()) add(day to PixelSide.TOP)
            if (grid.below(day).isOut()) add(day to PixelSide.BOTTOM)
            if (grid.left(day).isOut()) add(day to PixelSide.LEFT)
            if (grid.right(day).isOut()) add(day to PixelSide.RIGHT)
        }
    }
