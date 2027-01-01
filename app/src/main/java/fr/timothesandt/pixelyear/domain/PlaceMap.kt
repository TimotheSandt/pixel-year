package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Ce qui rattache une journée à un endroit : sa note, un de ses moments, ou une photo.
 * [date] est nulle pour une photo de période dont on ignore le jour ; [years] dit alors quand même de quand elle est.
 */
data class Trace(
    val place: Place,
    val date: LocalDate?,
    /** Note d'un moment donné ici. Nulle pour tout le reste : c'est alors la valeur de la journée qui compte. */
    val score: Int? = null,
    val momentId: Long? = null,
    /** Fichier de la photo ou de la vidéo prise ici. */
    val file: String? = null,
    val accuracy: Double? = null,
    val years: IntRange = date?.let { it.year..it.year } ?: IntRange.EMPTY,
)

/** Une journée vue d'un endroit. [score] : ses moments d'ici, sinon la journée entière ; nul si rien n'est noté. */
data class DayHere(val date: LocalDate, val score: Int?, val fromMoments: Boolean, val moments: Set<Long>)

/** Un rond de la carte. [key] reste la même tant que le zoom et les lieux ne changent pas. */
class PlaceGroup(val key: String, val marker: Place, val traces: List<Trace>, values: Map<LocalDate, Int>) {
    /** Chaque journée une seule fois, de la plus récente à la plus ancienne. */
    val days: List<DayHere> = traces.filter { it.date != null }.groupBy { checkNotNull(it.date) }.map { (date, here) ->
        val fromMoments = DayRules.mean(here.mapNotNull { it.score })
        DayHere(date, fromMoments ?: values[date], fromMoments != null, here.mapNotNull { it.momentId }.toSet())
    }.sortedByDescending { it.date }

    /** Moyenne des journées notées, à égalité. */
    val average: Int? = DayRules.mean(days.mapNotNull { it.score })
    val files: Set<String> = traces.mapNotNull { it.file }.toSet()

    private val main: Trace by lazy {
        // Un rond large couvre plusieurs villes : celle où l'on est allé le plus lui donne son nom, pas celle du milieu.
        val busiest = traces.groupBy { (it.place.latitude * PER_DEGREE).roundToInt() to (it.place.longitude * PER_DEGREE).roundToInt() }
            .values.minWith(compareBy({ -it.size }, { PlaceRules.distance(it.first().place, marker) }))
        val visits = busiest.groupingBy { it.place }.eachCount()
        val middle = Place(busiest.map { it.place.latitude }.average(), busiest.map { it.place.longitude }.average())
        busiest.minWith(compareBy({ -visits.getValue(it.place) }, { PlaceRules.distance(it.place, middle) }))
    }

    /** Un vrai lieu du groupe, pour le nommer : le plus fréquent, là où il y en a le plus. */
    val place: Place get() = main.place
    val accuracy: Double? get() = main.accuracy

    /** Jusqu'où va le groupe autour de [place], en mètres. */
    val spread: Double by lazy { traces.maxOf { PlaceRules.distance(place, it.place) } }

    private companion object {
        /** Des carrés d’environ un kilomètre. */
        const val PER_DEGREE = 100
    }
}

/** Ce que la carte montre : son centre et son zoom, comme MapLibre les compte (le monde fait 512 dp au zoom 0). */
data class MapView(val center: Place, val zoom: Double)

/** [west] peut être plus grand qu'[east] : la zone passe alors par le changement de date. */
data class MapBounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    operator fun contains(place: Place): Boolean = place.latitude in south..north &&
        if (west <= east) place.longitude in west..east else place.longitude >= west || place.longitude <= east
}

/**
 * Ranger des lieux en ronds, et cadrer la carte. Les cases sont posées sur le monde et non sur l'écran : déplacer la
 * carte ne change aucun rond, seul le zoom le fait, par demi-paliers.
 */
object MapRules {
    private const val WORLD = 512.0

    /** Côté d'une case, en dp, au début d'un palier. Il grandit de moitié avant le suivant. */
    private const val CELL = 64

    /** Deux cases voisines dont les centres sont plus près que cela n'en font qu'une, en part de case. */
    private const val TOO_CLOSE = 0.75

    /** Un palier tous les demi-zooms. */
    private const val STEPS = 2
    const val MAX_LEVEL = 18 * STEPS

    /** Pour la liste : des endroits d'environ 200 m en France. */
    const val LIST_LEVEL = 14 * STEPS

    /** Au-delà, la projection de Mercator part à l'infini. */
    private const val MOST_LATITUDE = 85.0511

    /** Tant qu'on ne sait rien de la personne : le monde entier. */
    val WORLD_VIEW = MapView(Place(25.0, 10.0), 0.5)

    fun levelOf(zoom: Double): Int = floor(zoom * STEPS).toInt().coerceIn(0, MAX_LEVEL)

    private fun x(longitude: Double): Double = ((longitude + 180) / 360).mod(1.0)
    private fun y(latitude: Double): Double {
        val angle = Math.toRadians(latitude.coerceIn(-MOST_LATITUDE, MOST_LATITUDE))
        return (0.5 - ln(tan(PI / 4 + angle / 2)) / (2 * PI)).coerceIn(0.0, 1.0)
    }

    private fun placeAt(x: Double, y: Double): Place = Place(
        Math.toDegrees(atan(sinh(PI * (1 - 2 * y.coerceIn(0.0, 1.0))))),
        (x.mod(1.0) * 360 - 180).coerceIn(-180.0, 180.0),
    )

    private class Cell(val column: Int, val row: Int, val traces: List<Trace>) {
        val x = traces.sumOf { x(it.place.longitude) } / traces.size
        val y = traces.sumOf { y(it.place.latitude) } / traces.size
    }

    /** De [from] à [to] en tours du monde, par le plus court. */
    private fun turn(from: Double, to: Double): Double = (to - from + 0.5).mod(1.0) - 0.5

    /** Les ronds à montrer au palier [level]. [values] : la valeur de chaque journée notée. */
    fun groups(traces: List<Trace>, values: Map<LocalDate, Int>, level: Int): List<PlaceGroup> {
        // Un nombre entier de cases : elles se rejoignent au changement de date.
        val count = (WORLD / CELL * 2.0.pow(level.toDouble() / STEPS)).roundToInt()
        val cells = traces.groupBy { trace ->
            val column = (x(trace.place.longitude) * count).toInt().mod(count)
            column to (y(trace.place.latitude) * count).toInt().coerceAtMost(count - 1)
        }.map { (at, here) -> Cell(at.first, at.second, here) }
        val free = cells.associateByTo(HashMap()) { it.column to it.row }
        // Les plus remplies attirent leurs voisines ; à égalité, toujours dans le même ordre.
        return cells.sortedWith(compareBy({ -it.traces.size }, { it.column }, { it.row })).mapNotNull { cell ->
            free.remove(cell.column to cell.row) ?: return@mapNotNull null
            val joined = mutableListOf(cell)
            for (right in -1..1) for (down in -1..1) {
                val at = (cell.column + right).mod(count) to cell.row + down
                val near = free[at] ?: continue
                if (hypot(turn(cell.x, near.x), near.y - cell.y) * count < TOO_CLOSE) joined += checkNotNull(free.remove(at))
            }
            val all = joined.flatMap { it.traces }
            val aside = joined.sumOf { turn(cell.x, it.x) * it.traces.size } / all.size
            val down = joined.sumOf { it.y * it.traces.size } / all.size
            PlaceGroup("$level/${cell.column}/${cell.row}", placeAt(cell.x + aside, down), all, values)
        }
    }

    /** Le palier d'une [PlaceGroup.key]. */
    fun levelOf(key: String): Int = key.substringBefore('/').toInt()

    /**
     * De quoi voir tous les [places] dans un écran de [width] sur [height] dp, en gardant [margin] dp autour. Cherche le
     * plus petit côté du monde qui les contient, même de part et d'autre du changement de date.
     */
    fun fit(places: List<Place>, width: Double, height: Double, margin: Double = 48.0, closest: Double = 13.0): MapView {
        if (places.isEmpty()) return WORLD_VIEW
        val columns = places.map { x(it.longitude) }.distinct().sorted()
        // Le plus grand vide est ce qu'il ne faut pas montrer : on part juste après lui.
        val start = columns.indices.maxBy { i -> if (i == 0) columns[0] + 1 - columns.last() else columns[i] - columns[i - 1] }
        val first = columns[start]
        val wide = (columns[if (start == 0) columns.lastIndex else start - 1] - first).mod(1.0)
        val rows = places.map { y(it.latitude) }
        val (top, bottom) = rows.min() to rows.max()
        fun zoom(room: Double, size: Double) = if (size <= 0) closest else log2(max(room - 2 * margin, 1.0) / (size * WORLD))
        return MapView(
            placeAt(first + wide / 2, (top + bottom) / 2),
            min(zoom(width, wide), zoom(height, bottom - top)).coerceIn(0.0, closest),
        )
    }

    /** Ce que [view] laisse voir dans un écran de [width] sur [height] dp. */
    fun bounds(view: MapView, width: Double, height: Double): MapBounds {
        val scale = WORLD * 2.0.pow(view.zoom)
        val (x, y) = x(view.center.longitude) to y(view.center.latitude)
        val wide = width / scale
        val north = placeAt(x, y - height / scale / 2).latitude
        val south = placeAt(x, y + height / scale / 2).latitude
        if (wide >= 1) return MapBounds(south, -180.0, north, 180.0)
        return MapBounds(south, placeAt(x - wide / 2, y).longitude, north, placeAt(x + wide / 2, y).longitude)
    }

    /** [view], décalée juste assez pour que [place] soit vers le haut de l'écran si ses [hidden] dp du bas sont cachés. */
    fun reveal(view: MapView, place: Place, height: Double, hidden: Double): MapView {
        val scale = WORLD * 2.0.pow(view.zoom)
        val below = (y(place.latitude) - y(view.center.latitude)) * scale
        val free = height - hidden
        if (below + height / 2 <= free - CELL / 2) return view
        return view.copy(center = placeAt(x(view.center.longitude), y(view.center.latitude) + (below + height / 2 - free / 2) / scale))
    }

    /** La case de la carte [column], [row] au [zoom], comptée depuis le nord-ouest. */
    fun tile(zoom: Int, column: Int, row: Int, columns: Int = 1): MapBounds {
        val count = (1 shl zoom).toDouble()
        val (north, west) = placeAt(column / count, row / count)
        return MapBounds(placeAt(0.0, (row + 1) / count).latitude, west, north, (column + columns) / count * 360 - 180)
    }
}
