package fr.timothesandt.pixelyear.domain

import java.time.DayOfWeek
import java.time.LocalDate

data class PixelBox(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height
}

/** Comment les jours sont rangés à l'écran, donc quels pixels se touchent. */
enum class PixelGrid {
    /** Une colonne par semaine, en trois blocs de quatre mois. */
    WEEK_BLOCKS,

    /** Une colonne par semaine, d'un seul tenant. */
    WEEKS,

    /** Une colonne par mois, un jour par ligne. */
    MONTHS;

    /** Le jour juste en dessous de [day], s'il y en a un. */
    fun below(day: LocalDate): LocalDate? = day.plusDays(1).takeIf {
        if (this == MONTHS) it.month == day.month else day.dayOfWeek != DayOfWeek.SUNDAY && sameBlock(day, it)
    }

    /** Le jour juste à droite de [day], s'il y en a un. */
    fun right(day: LocalDate): LocalDate? = if (this == MONTHS) {
        day.plusMonths(1).takeIf { it.year == day.year && it.dayOfMonth == day.dayOfMonth }
    } else {
        day.plusWeeks(1).takeIf { sameBlock(day, it) }
    }

    /** Le jour juste au-dessus de [day], s'il y en a un. */
    fun above(day: LocalDate): LocalDate? = day.minusDays(1).takeIf { below(it) == day }

    /** Le jour juste à gauche de [day], s'il y en a un. */
    fun left(day: LocalDate): LocalDate? =
        (if (this == MONTHS) day.minusMonths(1) else day.minusWeeks(1)).takeIf { right(it) == day }

    private fun sameBlock(first: LocalDate, second: LocalDate) = first.year == second.year &&
        (this != WEEK_BLOCKS || (first.monthValue - 1) / 4 == (second.monthValue - 1) / 4)
}

/**
 * Les raccords qui collent les pixels voisins d'une même période. Deux jours se collent s'ils prennent leur
 * valeur d'au moins une période commune : [periodsOf] est vide pour un jour noté à part, qui reste détaché.
 * Chacun garde sa couleur : un raccord est fait de deux moitiés, chacune rendue avec le jour qui la colore,
 * et va du milieu d'un pixel au milieu de l'espace qui le sépare de son voisin. À dessiner dans l'ordre :
 * la première moitié déborde sous la suivante, sinon un trait du fond resterait visible entre les deux.
 */
fun glue(
    days: Iterable<LocalDate>,
    grid: PixelGrid,
    periodsOf: (LocalDate) -> Set<Long>,
    boxOf: (LocalDate) -> PixelBox,
): List<Pair<LocalDate, PixelBox>> = days.flatMap { day ->
    val periods = periodsOf(day)
    if (periods.isEmpty()) return@flatMap emptyList()
    fun joined(first: LocalDate?, second: LocalDate?) =
        first != null && second != null && periodsOf(first).any { it in periodsOf(second) }

    val box = boxOf(day)
    val below = grid.below(day)?.takeIf { joined(day, it) }
    val right = grid.right(day)?.takeIf { joined(day, it) }
    buildList {
        if (below != null) {
            val other = boxOf(below)
            val middle = (box.bottom + other.top) / 2
            add(day to between(box.left, box.middleY, box.right, other.top))
            add(below to between(other.left, middle, other.right, other.middleY))
        }
        if (right != null) {
            val other = boxOf(right)
            val middle = (box.right + other.left) / 2
            add(day to between(box.middleX, box.top, other.left, box.bottom))
            add(right to between(middle, other.top, other.middleX, other.bottom))
        }
        // Le petit trou au milieu de quatre pixels, s'ils sont tous collés entre eux.
        val corner = right?.let(grid::below)
        if (below != null && right != null && joined(right, corner) && joined(below, corner)) {
            val last = boxOf(checkNotNull(corner))
            val x = (box.right + last.left) / 2
            val y = (box.bottom + last.top) / 2
            add(day to between(box.middleX, box.middleY, last.left, last.top))
            add(right to between(x, box.middleY, last.middleX, last.top))
            add(below to between(box.middleX, y, last.left, last.middleY))
            add(corner to between(x, y, last.middleX, last.middleY))
        }
    }
}

private fun between(left: Float, top: Float, right: Float, bottom: Float) = PixelBox(left, top, right - left, bottom - top)

private val PixelBox.middleX get() = left + width / 2
private val PixelBox.middleY get() = top + height / 2
