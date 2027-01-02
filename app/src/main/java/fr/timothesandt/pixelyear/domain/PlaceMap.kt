package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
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
 * Un endroit : [place] est un vrai lieu, le plus fréquent de ceux qui s'y confondent. [key] ne dépend que de lui. [named] :
 * la personne lui a donné un nom, qui vaut pour tout ce qui l'entoure. [memorable] : il s'y est passé quelque chose à retenir.
 */
class PlaceGroup(val key: String, val place: Place, val traces: List<Trace>, values: Map<LocalDate, Int>, private val named: Boolean, val memorable: Boolean) {
    /** Chaque journée une seule fois, de la plus récente à la plus ancienne. */
    val days: List<DayHere> = traces.filter { it.date != null }.groupBy { checkNotNull(it.date) }.map { (date, here) ->
        val fromMoments = DayRules.mean(here.mapNotNull { it.score })
        DayHere(date, fromMoments ?: values[date], fromMoments != null, here.mapNotNull { it.momentId }.toSet())
    }.sortedByDescending { it.date }

    /** Moyenne des journées notées, à égalité. */
    val average: Int? = DayRules.mean(days.mapNotNull { it.score })
    val files: Set<String> = traces.mapNotNull { it.file }.toSet()
    val accuracy: Double? = if (named) null else traces.firstOrNull { it.place == place }?.accuracy
}

/** Ce que la carte montre : son centre et son zoom, comme MapLibre les compte (le monde fait 512 dp au zoom 0). */
data class MapView(val center: Place, val zoom: Double)

/** [west] peut être plus grand qu'[east] : la zone passe alors par le changement de date. */
data class MapBounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    operator fun contains(place: Place): Boolean = place.latitude in south..north &&
        if (west <= east) place.longitude in west..east else place.longitude >= west || place.longitude <= east
}

/** Ranger des lieux en endroits, et cadrer la carte. */
object MapRules {
    private const val WORLD = 512.0

    /** Deux mesures plus proches que cela, en mètres, sont le même endroit : un téléphone ne fait guère mieux. */
    private const val SAME_PLACE = 50.0

    /** Tour de la Terre, en mètres. */
    private const val EQUATOR = 40_075_017.0

    /** Ce qu'un point garde libre au-dessus du panneau, en dp. */
    private const val MARGIN = 32

    /** Au-delà, la projection de Mercator part à l'infini. */
    private const val MOST_LATITUDE = 85.0511

    /** Tant qu'on ne sait rien de la personne : le monde entier. */
    val WORLD_VIEW = MapView(Place(25.0, 10.0), 0.5)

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
     * Les endroits de ces [traces], les mêmes à tous les zooms. [values] : la valeur de chaque journée notée. [names] : les
     * endroits que la personne a nommés, qui prennent chacun tout ce qui les entoure.
     */
    fun places(traces: List<Trace>, values: Map<LocalDate, Int>, names: Collection<Place> = emptyList(), isMemorable: (Trace) -> Boolean = { false }): List<PlaceGroup> {
        val known = names.toList()
        val (near, free) = traces.groupBy { trace -> PlaceRules.nameAt(known, trace.place, trace.accuracy) { it } }.entries.partition { it.key != null }
        val named = near.map { (name, here) -> checkNotNull(name) to here }
        fun group(place: Place, here: List<Trace>, isNamed: Boolean) = PlaceGroup(PlaceRules.spot(place), place, here, values, isNamed, here.any(isMemorable))
        return named.map { (place, here) -> group(place, here, isNamed = true) } + join(free.flatMap { it.value }).map { (place, here) -> group(place, here, isNamed = false) }
    }

    /** Autour du lieu le plus fréquent d'abord, tout ce qui est à moins de [SAME_PLACE]. Toujours pareil, quel que soit l'ordre. */
    private fun join(traces: List<Trace>): List<Pair<Place, List<Trace>>> {
        if (traces.isEmpty()) return emptyList()
        val spots = traces.groupBy { it.place.latitude to it.place.longitude }.values
            .sortedWith(compareBy({ -it.size }, { it.first().place.latitude }, { it.first().place.longitude }))
        val widest = spots.maxOf { abs(it.first().place.latitude) }.coerceAtMost(MOST_LATITUDE)
        // Des cases assez larges pour que tout voisin soit dans une case voisine ; elles se rejoignent au changement de date.
        val count = (EQUATOR * cos(Math.toRadians(widest)) / SAME_PLACE).toInt().coerceAtLeast(1)
        fun column(place: Place) = (x(place.longitude) * count).toInt().mod(count)
        fun row(place: Place) = (y(place.latitude) * count).toInt()
        val cells = HashMap<Pair<Int, Int>, MutableList<List<Trace>>>()
        spots.forEach { spot -> spot.first().place.let { cells.getOrPut(column(it) to row(it)) { mutableListOf() } += spot } }
        val taken = HashSet<Pair<Double, Double>>()
        fun take(spot: List<Trace>) = spot.first().place.let { taken.add(it.latitude to it.longitude) }
        return spots.mapNotNull { spot ->
            if (!take(spot)) return@mapNotNull null
            val center = spot.first().place
            val around = (-1..1).map { (column(center) + it).mod(count) }.distinct().flatMap { column -> (-1..1).flatMap { cells[column to row(center) + it].orEmpty() } }
            center to spot + around.filter { PlaceRules.distance(it.first().place, center) < SAME_PLACE && take(it) }.flatten()
        }
    }

    /** Où [view] montre [place], en dp depuis le coin d'un écran de [width] sur [height] dp. Par le plus court, même au changement de date. */
    fun onScreen(view: MapView, place: Place, width: Double, height: Double): Pair<Double, Double> {
        val scale = worldSize(view.zoom)
        return width / 2 + turn(x(view.center.longitude), x(place.longitude)) * scale to height / 2 + (y(place.latitude) - y(view.center.latitude)) * scale
    }

    /** Côté du monde entier au [zoom], en dp. */
    fun worldSize(zoom: Double): Double = WORLD * 2.0.pow(zoom)

    /** Le coin nord-ouest d'un écran, en dp depuis celui du monde. */
    fun corner(view: MapView, width: Double, height: Double): Pair<Double, Double> = worldSize(view.zoom).let { x(view.center.longitude) * it - width / 2 to y(view.center.latitude) * it - height / 2 }

    /** Le lieu à ce point du monde, en dp au [zoom]. */
    fun placeOn(zoom: Double, right: Double, down: Double): Place = worldSize(zoom).let { placeAt(right / it, down / it) }

    /**
     * De quoi voir tous les [places] dans un écran de [width] sur [height] dp, en gardant [margin] dp de
     * côté et [above] en haut et en bas. Cherche le plus petit côté du monde qui les contient, même de part et d'autre du
     * changement de date. La carte ne recule pas au-delà de [farthest] : si tout ne tient pas, montre la partie où il y en a
     * le plus, sans couper une tache au bord.
     */
    fun fit(places: List<Place>, width: Double, height: Double, margin: Double = 48.0, above: Double = margin, farthest: Double = 0.0, closest: Double = 13.0): MapView {
        if (places.isEmpty()) return WORLD_VIEW
        val columns = places.map { x(it.longitude) }.distinct().sorted()
        // Le plus grand vide est ce qu'il ne faut pas montrer : on part juste après lui.
        val start = columns.indices.maxBy { i -> if (i == 0) columns[0] + 1 - columns.last() else columns[i] - columns[i - 1] }
        val first = columns[start]
        val wide = (columns[if (start == 0) columns.lastIndex else start - 1] - first).mod(1.0)
        val rows = places.map { y(it.latitude) }
        val (top, bottom) = rows.min() to rows.max()
        fun zoom(room: Double, free: Double, size: Double) = if (size <= 0) closest else log2(max(room - 2 * free, 1.0) / (size * WORLD))
        val zoom = min(zoom(width, margin, wide), zoom(height, above, bottom - top)).coerceIn(min(farthest, closest), closest)
        val room = (width - 2 * margin) / worldSize(zoom)
        if (wide <= room + TINY) return MapView(placeAt(first + wide / 2, (top + bottom) / 2), zoom)
        val all = places.map { (x(it.longitude) - first).mod(1.0) }
        val from = all.distinct().maxBy { left -> all.count { it in left..left + room } }
        val to = all.filter { it in from..from + room }.max()
        return MapView(placeAt(first + (from + to) / 2, (top + bottom) / 2), zoom)
    }

    /** Le zoom le plus lointain d'une carte de [height] dp de haut : le monde la remplit toujours. */
    fun farthest(height: Double): Double = max(0.0, log2(height / WORLD))

    private const val TINY = 1e-9

    /** Ce que [view] laisse voir dans un écran de [width] sur [height] dp, dont [hidden] dp du bas sont cachés par un panneau. */
    fun bounds(view: MapView, width: Double, height: Double, hidden: Double = 0.0): MapBounds {
        val scale = WORLD * 2.0.pow(view.zoom)
        val (x, y) = x(view.center.longitude) to y(view.center.latitude)
        val wide = width / scale
        val north = placeAt(x, y - height / scale / 2).latitude
        val south = placeAt(x, y + (height / 2 - hidden) / scale).latitude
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

    /** [view], qui montre à la place ce qui était [down] dp plus bas. */
    fun shift(view: MapView, down: Double): MapView = view.copy(center = placeAt(x(view.center.longitude), y(view.center.latitude) + down / worldSize(view.zoom)))

    /** La case de la carte [column], [row] au [zoom], comptée depuis le nord-ouest. */
    fun tile(zoom: Int, column: Int, row: Int, columns: Int = 1): MapBounds {
        val count = (1 shl zoom).toDouble()
        val (north, west) = placeAt(column / count, row / count)
        return MapBounds(placeAt(0.0, (row + 1) / count).latitude, west, north, (column + columns) / count * 360 - 180)
    }
}
