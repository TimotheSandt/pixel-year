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
 * Les raccords qui collent les pixels voisins d'une même période, chacun avec son premier jour.
 * [periodOf] ne donne une période que pour les jours qui en prennent la couleur : un jour noté à part
 * reste détaché. Chaque raccord va du milieu d'un pixel au milieu de son voisin et efface leurs arrondis.
 */
fun glue(
    days: Iterable<LocalDate>,
    grid: PixelGrid,
    periodOf: (LocalDate) -> Long?,
    boxOf: (LocalDate) -> PixelBox,
): List<Pair<LocalDate, PixelBox>> = days.flatMap { day ->
    val period = periodOf(day) ?: return@flatMap emptyList()
    fun LocalDate?.same() = this?.takeIf { periodOf(it) == period }
    val box = boxOf(day)
    val below = grid.below(day).same()
    val right = grid.right(day).same()
    // Le petit trou au milieu de quatre pixels collés.
    val corner = right?.let(grid::below).same()?.takeIf { below != null }
    listOfNotNull(
        below?.let(boxOf)?.let { PixelBox(box.left, box.middleY, box.width, it.middleY - box.middleY) },
        right?.let(boxOf)?.let { PixelBox(box.middleX, box.top, it.middleX - box.middleX, box.height) },
        corner?.let(boxOf)?.let { PixelBox(box.middleX, box.middleY, it.middleX - box.middleX, it.middleY - box.middleY) },
    ).map { day to it }
}

private val PixelBox.middleX get() = left + width / 2
private val PixelBox.middleY get() = top + height / 2
