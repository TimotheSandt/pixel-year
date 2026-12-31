package fr.timothesandt.pixelyear.ui.year

import fr.timothesandt.pixelyear.domain.PixelBox
import fr.timothesandt.pixelyear.domain.PixelGrid
import fr.timothesandt.pixelyear.domain.YearCalendar
import java.time.LocalDate
import java.time.YearMonth

enum class YearMode { WEEKS, MONTHS }

data class PixelLabel(val text: String, val left: Float, val top: Float)

/**
 * Place chaque jour de [year] dans une largeur donnée. [dp] est la taille d'un dp en pixels d'écran.
 * Semaines : trois blocs de quatre mois, une colonne par semaine, lundi en haut.
 * Mois : une colonne par mois, un jour par ligne.
 */
class PixelLayout(val year: Int, private val mode: YearMode, width: Float, private val dp: Float) {
    private val gap = 2 * dp
    private val gutter = 18 * dp
    private val header = 20 * dp
    private val boxes: List<PixelBox>

    val height: Float
    val monthLabels: List<PixelLabel>
    val dayLabels: List<PixelLabel>
    val size get() = boxes.size

    init {
        val monthTexts = if (mode == YearMode.WEEKS) MONTHS else MONTHS.map { it.take(1).uppercase() }
        if (mode == YearMode.WEEKS) {
            val blocks = YearCalendar.weekBlocks(year)
            val columns = blocks.maxOf { it.weeks }
            val cell = ((width - gutter - gap * (columns - 1)) / columns).coerceAtMost(28 * dp)
            val step = cell + gap
            val blockHeight = header + 7 * step - gap + 12 * dp
            boxes = blocks.flatMapIndexed { index, block ->
                block.days.map { day ->
                    PixelBox(
                        left = gutter + block.weekOf(day) * step,
                        top = index * blockHeight + header + (day.dayOfWeek.value - 1) * step,
                        width = cell,
                        height = cell,
                    )
                }
            }
            height = blocks.size * blockHeight - 12 * dp
            monthLabels = blocks.flatMapIndexed { index, block ->
                block.days.filter { it.dayOfMonth == 1 }.map { first ->
                    // Au-dessus de la première semaine qui commence dans le mois.
                    val column = block.weekOf(first) + if (first.dayOfWeek.value > 1) 1 else 0
                    PixelLabel(monthTexts[first.monthValue - 1], gutter + column * step, index * blockHeight)
                }
            }
            dayLabels = blocks.indices.flatMap { index ->
                listOf("L" to 0, "M" to 2, "V" to 4, "D" to 6)
                    .map { (text, row) -> PixelLabel(text, 0f, index * blockHeight + header + row * step) }
            }
        } else {
            val cellWidth = (width - gutter - gap * 11) / 12
            val cellHeight = 12.5f * dp
            fun left(month: Int) = gutter + (month - 1) * (cellWidth + gap)
            fun top(day: Int) = header + (day - 1) * (cellHeight + gap)
            boxes = (1..12).flatMap { month ->
                (1..YearMonth.of(year, month).lengthOfMonth())
                    .map { PixelBox(left(month), top(it), cellWidth, cellHeight) }
            }
            height = top(31) + cellHeight
            monthLabels = (1..12).map { PixelLabel(monthTexts[it - 1], left(it) + cellWidth / 2 - 4 * dp, 0f) }
            dayLabels = listOf(1, 5, 10, 15, 20, 25, 30).map { PixelLabel("$it", 0f, top(it) - dp) }
        }
    }

    /** Quels pixels se touchent dans cette présentation. */
    val grid: PixelGrid get() = if (mode == YearMode.WEEKS) PixelGrid.WEEK_BLOCKS else PixelGrid.MONTHS

    fun boxOf(date: LocalDate): PixelBox = boxes[date.dayOfYear - 1]

    /** Le jour sous le doigt. Les espaces entre pixels comptent pour le plus proche. */
    fun dayAt(x: Float, y: Float): LocalDate? = boxes
        .indexOfFirst { x >= it.left - gap / 2 && x < it.right + gap / 2 && y >= it.top - gap / 2 && y < it.bottom + gap / 2 }
        .takeIf { it >= 0 }
        ?.let { LocalDate.ofYearDay(year, it + 1) }

    /** Le jour le plus proche du doigt, même s'il a glissé hors des pixels. */
    fun nearestDay(x: Float, y: Float): LocalDate {
        fun gap(value: Float, from: Float, to: Float) = maxOf(from - value, value - to, 0f)
        val index = boxes.indices.minBy {
            val box = boxes[it]
            val across = gap(x, box.left, box.right)
            val down = gap(y, box.top, box.bottom)
            across * across + down * down
        }
        return LocalDate.ofYearDay(year, index + 1)
    }

    /** Espace entre deux pixels. */
    val spacing: Float get() = gap

    private companion object {
        val MONTHS = listOf("jan", "fév", "mar", "avr", "mai", "juin", "juil", "août", "sep", "oct", "nov", "déc")
    }
}
