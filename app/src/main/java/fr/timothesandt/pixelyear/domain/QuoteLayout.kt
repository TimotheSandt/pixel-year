package fr.timothesandt.pixelyear.domain

import kotlin.math.abs
import kotlin.math.hypot

/** Un point de l'écran, en dp. */
data class ScreenPoint(val x: Double, val y: Double)

/** Un rectangle de l'écran, en dp. */
data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun touches(other: Box): Boolean = left < other.right && other.left < right && top < other.bottom && other.top < bottom
    operator fun contains(other: Box): Boolean = other.left >= left && other.right <= right && other.top >= top && other.bottom <= bottom
    operator fun contains(at: ScreenPoint): Boolean = at.x in left..right && at.y in top..bottom

    /** Le point du rectangle le plus proche de [at]. */
    fun nearest(at: ScreenPoint): ScreenPoint = ScreenPoint(at.x.coerceIn(left, right), at.y.coerceIn(top, bottom))
    fun grown(by: Double): Box = Box(left - by, top - by, right + by, bottom + by)
}

/** Une étiquette à placer pour l'endroit [at], qu'une tache de [radius] dp entoure. Les premières données passent d'abord. */
data class QuoteToPlace(val key: String, val at: ScreenPoint, val radius: Double, val width: Double, val height: Double)

/** Où va l'étiquette : son coin, par rapport à son endroit. */
data class ScreenOffset(val right: Double, val down: Double)

/** [from] : où sa pointe quitte le bord de [box], pour finir sur l'endroit [at]. */
data class PlacedQuote(val key: String, val at: ScreenPoint, val offset: ScreenOffset, val box: Box, val from: ScreenPoint)

/** Placer les textes de la personne sur la carte, chacun avec une pointe vers son endroit. Ce qui ne tient pas n'est pas montré. */
object QuoteLayout {
    /** Au plus à la fois : au-delà, on ne voit plus la carte. */
    const val MOST = 4

    /** Entre deux étiquettes, et de la tache à l'étiquette : la plus petite, puis de plus en plus loin. */
    private const val APART = 6.0
    private val GAPS = listOf(10.0, 34.0, 66.0)

    /** Un peu de côté, en part de l'étiquette. */
    private val SHIFTS = listOf(0.5, 0.2, 0.8)

    /** Couvrir une autre tache coûte autant que s'éloigner d'autant de dp ; changer de place aussi. */
    private const val COVERED = 120.0
    private const val MOVED = 30.0

    /**
     * [free] : la partie de l'écran où écrire. [taken] : ce qu'il ne faut pas couvrir. [spots] : les taches, à éviter si une
     * autre place convient. [before] : les places d'avant, gardées si elles conviennent encore, pour que rien ne saute.
     */
    fun place(quotes: List<QuoteToPlace>, free: Box, taken: List<Box>, spots: List<Box>, before: Map<String, ScreenOffset> = emptyMap()): List<PlacedQuote> {
        val placed = mutableListOf<PlacedQuote>()
        for (quote in quotes) {
            if (placed.size == MOST) break
            if (quote.at !in free) continue
            val own = Box(quote.at.x, quote.at.y, quote.at.x, quote.at.y).grown(quote.radius)
            val others = spots.filter { it != own }
            val last = before[quote.key]
            placed += (listOfNotNull(last) + candidates(quote)).map { put(quote, it) }
                .filter { fits(it, free, taken, placed) }
                .minByOrNull { spot ->
                    hypot(spot.from.x - quote.at.x, spot.from.y - quote.at.y) + others.count(spot.box::touches) * COVERED + if (last == null || spot.offset == last) 0.0 else MOVED
                } ?: continue
        }
        return placed
    }

    private fun candidates(quote: QuoteToPlace): List<ScreenOffset> = GAPS.flatMap { gap ->
        val away = quote.radius + gap
        SHIFTS.flatMap { part ->
            val (aside, along) = -quote.width * part to -quote.height * part
            listOf(ScreenOffset(aside, -away - quote.height), ScreenOffset(aside, away), ScreenOffset(away, along), ScreenOffset(-away - quote.width, along))
        }
    }

    private fun put(quote: QuoteToPlace, offset: ScreenOffset): PlacedQuote {
        val box = Box(quote.at.x + offset.right, quote.at.y + offset.down, quote.at.x + offset.right + quote.width, quote.at.y + offset.down + quote.height)
        return PlacedQuote(quote.key, quote.at, offset, box, box.nearest(quote.at))
    }

    private fun fits(new: PlacedQuote, free: Box, taken: List<Box>, placed: List<PlacedQuote>): Boolean =
        new.box in free && new.at !in new.box && taken.none { it.touches(new.box) || crosses(new.from, new.at, it) } && placed.none { other ->
            other.box.grown(APART).touches(new.box) || crosses(new.from, new.at, other.box) || crosses(other.from, other.at, new.box) || cross(new.from, new.at, other.from, other.at)
        }

    /** Le trait de [a] à [b] touche-t-il [box] ? */
    fun crosses(a: ScreenPoint, b: ScreenPoint, box: Box): Boolean {
        if (a in box || b in box) return true
        val corners = listOf(ScreenPoint(box.left, box.top), ScreenPoint(box.right, box.top), ScreenPoint(box.right, box.bottom), ScreenPoint(box.left, box.bottom))
        return corners.indices.any { cross(a, b, corners[it], corners[(it + 1) % 4]) }
    }

    /** Les traits [a]-[b] et [c]-[d] se coupent-ils ? */
    fun cross(a: ScreenPoint, b: ScreenPoint, c: ScreenPoint, d: ScreenPoint): Boolean {
        fun side(from: ScreenPoint, to: ScreenPoint, at: ScreenPoint) = (to.x - from.x) * (at.y - from.y) - (to.y - from.y) * (at.x - from.x)
        fun between(from: ScreenPoint, to: ScreenPoint, at: ScreenPoint) = at.x in minOf(from.x, to.x)..maxOf(from.x, to.x) && at.y in minOf(from.y, to.y)..maxOf(from.y, to.y)
        val (first, second) = side(a, b, c) to side(a, b, d)
        val (third, fourth) = side(c, d, a) to side(c, d, b)
        if (first * second < 0 && third * fourth < 0) return true
        return abs(first) < TINY && between(a, b, c) || abs(second) < TINY && between(a, b, d) || abs(third) < TINY && between(c, d, a) || abs(fourth) < TINY && between(c, d, b)
    }

    private const val TINY = 1e-9
}
