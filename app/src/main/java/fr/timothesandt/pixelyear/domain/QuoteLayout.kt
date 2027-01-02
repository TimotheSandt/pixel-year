package fr.timothesandt.pixelyear.domain

import kotlin.math.abs
import kotlin.math.hypot

/** Un point de l'écran, en dp. */
data class ScreenPoint(val x: Double, val y: Double)

/** Un rectangle de l'écran, en dp. */
data class ScreenBox(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun touches(other: ScreenBox): Boolean = left < other.right && other.left < right && top < other.bottom && other.top < bottom
    operator fun contains(other: ScreenBox): Boolean = other.left >= left && other.right <= right && other.top >= top && other.bottom <= bottom
    operator fun contains(at: ScreenPoint): Boolean = at.x in left..right && at.y in top..bottom

    /** Le point du rectangle le plus proche de [at]. */
    fun nearest(at: ScreenPoint): ScreenPoint = ScreenPoint(at.x.coerceIn(left, right), at.y.coerceIn(top, bottom))
    fun grown(by: Double): ScreenBox = ScreenBox(left - by, top - by, right + by, bottom + by)
}

/** Une étiquette à placer pour l'endroit [at], qu'une tache de [radius] dp entoure. Les premières données passent d'abord. */
data class QuoteToPlace(val key: String, val at: ScreenPoint, val radius: Double, val width: Double, val height: Double)

/** Où va l'étiquette : son coin, par rapport à son endroit. */
data class ScreenOffset(val right: Double, val down: Double)

/** [from] : où sa pointe quitte le bord de [box], pour finir sur l'endroit [at]. */
data class PlacedQuote(val key: String, val at: ScreenPoint, val offset: ScreenOffset, val box: ScreenBox, val from: ScreenPoint)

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

    /** Autour d'un point d'accroche, pointe comprise, en dp. */
    private const val ANCHOR = 6.0

    /**
     * [free] : la partie de l'écran où écrire. [taken] : ce qu'il ne faut pas couvrir. [spots] : les taches, à éviter si une
     * autre place convient. [before] : les places d'avant, gardées si elles conviennent encore, pour que rien ne saute.
     */
    fun place(quotes: List<QuoteToPlace>, free: ScreenBox, taken: List<ScreenBox>, spots: List<ScreenBox>, before: Map<String, ScreenOffset> = emptyMap()): List<PlacedQuote> {
        val placed = mutableListOf<PlacedQuote>()
        for (quote in quotes) {
            if (placed.size == MOST) break
            if (quote.at !in free) continue
            val own = ScreenBox(quote.at.x, quote.at.y, quote.at.x, quote.at.y).grown(quote.radius)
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
        val box = ScreenBox(quote.at.x + offset.right, quote.at.y + offset.down, quote.at.x + offset.right + quote.width, quote.at.y + offset.down + quote.height)
        return PlacedQuote(quote.key, quote.at, offset, box, box.nearest(quote.at))
    }

    private fun fits(new: PlacedQuote, free: ScreenBox, taken: List<ScreenBox>, placed: List<PlacedQuote>): Boolean =
        new.box in free && new.at !in new.box && taken.none { it.touches(new.box) || crosses(new.from, new.at, it) } && placed.none { other ->
            other.box.grown(APART).touches(new.box) || crosses(new.from, new.at, other.box) || crosses(other.from, other.at, new.box) || cross(new.from, new.at, other.from, other.at) || hides(new, other) || hides(other, new)
        }

    /** La pointe de [one] passe-t-elle sur l'endroit de [other] ? Deux endroits presque confondus n'y peuvent rien. */
    private fun hides(one: PlacedQuote, other: PlacedQuote): Boolean = hypot(one.at.x - other.at.x, one.at.y - other.at.y) > 2 * ANCHOR &&
        crosses(one.from, one.at, ScreenBox(other.at.x, other.at.y, other.at.x, other.at.y).grown(ANCHOR))

    /** Le trait de [a] à [b] touche-t-il [box] ? */
    fun crosses(a: ScreenPoint, b: ScreenPoint, box: ScreenBox): Boolean {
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

/** Un nom à écrire au bord de la tache de [radius] dp qui entoure [at]. Les premiers donnés passent d'abord. */
data class NameToPlace(val key: String, val at: ScreenPoint, val radius: Double, val width: Double, val height: Double)

/** De quel côté de son endroit un nom s'écrit. */
enum class Side { RIGHT, LEFT, BOTTOM, TOP }

/** Ce qu'un nom ne doit pas toucher : des rectangles, et les pointes des étiquettes. */
class Obstacles(private val boxes: List<ScreenBox>, private val pointers: List<PlacedQuote>) {
    fun leave(box: ScreenBox): Boolean = boxes.none(box::touches) && pointers.none { QuoteLayout.crosses(it.from, it.at, box.grown(AROUND)) }

    private companion object {
        /** La demi-largeur d'une pointe et du point qui la termine, à peu près. */
        const val AROUND = 4.0
    }
}

/** Le côté de chaque nom ; ceux qui n'en ont aucun de libre ne s'écrivent pas. */
object NameLayout {
    const val GAP = 3.0

    fun place(names: List<NameToPlace>, obstacles: Obstacles): Map<String, Pair<Side, ScreenBox>> {
        val placed = LinkedHashMap<String, Pair<Side, ScreenBox>>()
        for (name in names) {
            Side.entries.map { it to boxOf(name, it) }.firstOrNull { (_, box) -> obstacles.leave(box) && placed.values.none { it.second.touches(box) } }?.let { placed[name.key] = it }
        }
        return placed
    }

    private fun boxOf(name: NameToPlace, side: Side): ScreenBox {
        val away = name.radius + GAP
        val (x, y) = name.at
        val (left, top) = when (side) {
            Side.RIGHT -> x + away to y - name.height / 2
            Side.LEFT -> x - away - name.width to y - name.height / 2
            Side.BOTTOM -> x - name.width / 2 to y + away
            Side.TOP -> x - name.width / 2 to y - away - name.height
        }
        return ScreenBox(left, top, left + name.width, top + name.height)
    }
}
