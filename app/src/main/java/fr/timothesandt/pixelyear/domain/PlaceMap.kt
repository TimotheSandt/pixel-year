package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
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

/**
 * Un point de la carte, posé sur [marker] : un vrai lieu, le plus fréquent de ceux qu'il réunit. [key] reste la même tant
 * que le zoom et les lieux ne changent pas. [named] : ce n'est qu'un endroit, auquel la personne a donné un nom.
 */
class PlaceGroup(val key: String, val marker: Place, val traces: List<Trace>, values: Map<LocalDate, Int>, private val named: Boolean = false) {
    /** Chaque journée une seule fois, de la plus récente à la plus ancienne. */
    val days: List<DayHere> = traces.filter { it.date != null }.groupBy { checkNotNull(it.date) }.map { (date, here) ->
        val fromMoments = DayRules.mean(here.mapNotNull { it.score })
        DayHere(date, fromMoments ?: values[date], fromMoments != null, here.mapNotNull { it.momentId }.toSet())
    }.sortedByDescending { it.date }

    /** Moyenne des journées notées, à égalité. */
    val average: Int? = DayRules.mean(days.mapNotNull { it.score })
    val files: Set<String> = traces.mapNotNull { it.file }.toSet()

    private val main: Trace by lazy {
        // Un point vu de loin couvre plusieurs villes : celle où l'on est allé le plus lui donne son nom, pas celle du milieu.
        val busiest = traces.groupBy { (it.place.latitude * PER_DEGREE).roundToInt() to (it.place.longitude * PER_DEGREE).roundToInt() }
            .values.minWith(compareBy({ -it.size }, { PlaceRules.distance(it.first().place, marker) }))
        val visits = busiest.groupingBy { it.place }.eachCount()
        val middle = Place(busiest.map { it.place.latitude }.average(), busiest.map { it.place.longitude }.average())
        busiest.minWith(compareBy({ -visits.getValue(it.place) }, { PlaceRules.distance(it.place, middle) }))
    }

    /** Un vrai lieu du groupe, pour le nommer : le plus fréquent, là où il y en a le plus. */
    val place: Place by lazy { if (named) marker else main.place }
    val accuracy: Double? get() = if (named) null else main.accuracy

    /** Jusqu'où va le groupe autour de [place], en mètres. Nul autour d'un nom : il vaut pour tout ce qui l'entoure. */
    val spread: Double by lazy { if (named) 0.0 else traces.maxOf { PlaceRules.distance(place, it.place) } }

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
 * Le dessin d'un point : un carré arrondi, comme les pixels de l'année. En dp. À changer ici seulement, la carte et le
 * regroupement suivent.
 */
object PointSize {
    private const val FEW = 11.0
    private const val SOME = 15.0
    const val MANY = 20.0
    private const val FEW_DAYS = 3
    private const val SOME_DAYS = 20

    /** Le bord, qui sépare un point du fond et de ses voisins. */
    const val EDGE = 2.0

    /** Un nombre de jours qui donne le plus grand point. */
    const val BIG = SOME_DAYS + 1

    /** Ce que le doigt touche, même autour d'un petit point. */
    const val TOUCH = 48.0

    /** Côté d'un point, sans son bord. */
    fun side(days: Int): Double = if (days <= FEW_DAYS) FEW else if (days <= SOME_DAYS) SOME else MANY

    /** De son centre à son bord, compris. */
    fun reach(days: Int): Double = side(days) / 2 + EDGE
}

/** Un endroit à grouper : ses traces, et où poser son point. */
private class Spot(val x: Double, val y: Double, val place: Place, val traces: List<Trace>, val named: Boolean) {
    val days: Int = traces.mapNotNull { it.date }.distinct().size
}

/**
 * Ranger des lieux en points, et cadrer la carte. Deux points ne se rejoignent que si leurs dessins se touchent : tout se
 * calcule sur le monde et non sur l'écran, donc déplacer la carte ne change rien, seul le zoom le fait, par paliers.
 */
object MapRules {
    private const val WORLD = 512.0

    /** Quatre paliers par zoom : d'un palier à l'autre, les écarts ne grandissent que d'un cinquième. */
    private const val STEPS = 4
    const val MAX_LEVEL = 18 * STEPS

    /** Pour la liste : des endroits d'environ 100 à 200 m. */
    const val LIST_LEVEL = 14 * STEPS

    /** Deux mesures plus proches que cela, en mètres, sont le même endroit : un téléphone ne fait pas mieux. */
    private const val SAME_PLACE = 25.0

    /** Les points et les textes de la carte suivent la taille de texte du téléphone, jusque-là. */
    const val MOST_SIZE = 1.6

    /** Tour de la Terre, en mètres. */
    private const val EQUATOR = 40_075_017.0

    /** Ce qu'un point garde libre au-dessus du panneau, en dp. */
    private const val MARGIN = 32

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

    /** De [from] à [to] en tours du monde, par le plus court. */
    private fun turn(from: Double, to: Double): Double = (to - from + 0.5).mod(1.0) - 0.5

    /**
     * Les points à montrer au palier [level]. [values] : la valeur de chaque journée notée. [names] : les endroits que la
     * personne a nommés, qui font chacun un seul point avec tout ce qui les entoure. [size] : agrandissement des points.
     */
    fun groups(traces: List<Trace>, values: Map<LocalDate, Int>, level: Int, names: List<Place> = emptyList(), size: Double = 1.0): List<PlaceGroup> {
        val dp = 1 / (WORLD * 2.0.pow(level.toDouble() / STEPS))
        // Des carrés se touchent quand ils sont proches dans les deux sens à la fois.
        return join(spots(traces, names), (PointSize.MANY + 2 * PointSize.EDGE) * size * dp, { x, y -> max(abs(x), abs(y)) }) { a, b -> (PointSize.reach(a.days) + PointSize.reach(b.days)) * size * dp }
            .map { PlaceGroup("$level/${PlaceRules.spot(it.place)}", it.place.run { copy(latitude = latitude.coerceIn(-MOST_LATITUDE, MOST_LATITUDE)) }, it.traces, values, it.named) }
    }

    /** Un même endroit mesuré plusieurs fois n'en fait qu'un, à tous les zooms. */
    private fun spots(traces: List<Trace>, names: List<Place>): List<Spot> {
        if (traces.isEmpty()) return emptyList()
        val (near, free) = traces.groupBy { trace -> PlaceRules.nameAt(names, trace.place, trace.accuracy) { it } }.entries.partition { it.key != null }
        val named = near.map { (name, here) -> checkNotNull(name).let { Spot(x(it.longitude), y(it.latitude), it, here, named = true) } }
        val exact = free.flatMap { it.value }.groupBy { it.place.latitude to it.place.longitude }.values.map { here ->
            here.first().place.let { Spot(x(it.longitude), y(it.latitude), it, here, named = false) }
        }
        fun metres(latitude: Double) = SAME_PLACE / (EQUATOR * cos(Math.toRadians(min(abs(latitude), MOST_LATITUDE))))
        val widest = exact.maxOfOrNull { metres(it.place.latitude) } ?: return named
        return named + join(exact, widest, ::hypot) { a, b -> metres(max(abs(a.place.latitude), abs(b.place.latitude))) }
    }

    /**
     * Réunit les voisins plus proches que [reach], autour du plus fréquenté, qui garde sa place. Recommence tant qu'il en
     * reste : un point grandit avec ses journées, et peut alors en toucher un autre. [most] : la plus grande portée.
     */
    private fun join(all: List<Spot>, most: Double, gap: (Double, Double) -> Double, reach: (Spot, Spot) -> Double): List<Spot> {
        // Un nombre entier de cases : elles se rejoignent au changement de date.
        val count = floor(1 / most).toInt().coerceIn(1, 1 shl 30)
        fun column(spot: Spot) = (spot.x * count).toInt().mod(count)
        fun row(spot: Spot) = (spot.y * count).toInt()
        var spots = all
        while (true) {
            // Toujours dans le même ordre, quel que soit celui des lieux.
            val sorted = spots.sortedWith(compareBy({ -it.traces.size }, { it.x }, { it.y }))
            val free = HashMap<Long, MutableList<Spot>>()
            fun cell(column: Int, row: Int) = column.toLong() shl 32 or (row.toLong() and 0xFFFFFFFF)
            sorted.forEach { free.getOrPut(cell(column(it), row(it))) { mutableListOf() } += it }
            val taken = HashSet<Spot>()
            val next = sorted.mapNotNull { spot ->
                if (!taken.add(spot)) return@mapNotNull null
                val columns = (-1..1).map { (column(spot) + it).mod(count) }.distinct()
                val joined = columns.flatMap { column -> (-1..1).flatMap { free[cell(column, row(spot) + it)].orEmpty() } }
                    .filter { it !in taken && gap(turn(spot.x, it.x), it.y - spot.y) < reach(spot, it) }
                if (joined.isEmpty()) return@mapNotNull spot
                taken += joined
                Spot(spot.x, spot.y, spot.place, spot.traces + joined.flatMap { it.traces }, named = false)
            }
            if (next.size == spots.size) return next
            spots = next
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
        if (below + height / 2 <= free - MARGIN) return view
        return view.copy(center = placeAt(x(view.center.longitude), y(view.center.latitude) + (below + height / 2 - free / 2) / scale))
    }

    /** La case de la carte [column], [row] au [zoom], comptée depuis le nord-ouest. */
    fun tile(zoom: Int, column: Int, row: Int, columns: Int = 1): MapBounds {
        val count = (1 shl zoom).toDouble()
        val (north, west) = placeAt(column / count, row / count)
        return MapBounds(placeAt(0.0, (row + 1) / count).latitude, west, north, (column + columns) / count * 360 - 180)
    }
}
