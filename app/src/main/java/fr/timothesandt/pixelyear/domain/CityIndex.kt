package fr.timothesandt.pixelyear.domain

import java.io.InputStream
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/** [distance] en kilomètres. [country] : code à deux lettres. */
data class City(val name: String, val country: String, val distance: Double)

/** Une ville trouvée par son nom, ou à écrire sur la carte. [people] en centaines d'habitants. */
data class Town(val name: String, val country: String, val place: Place, val people: Int)

/**
 * Les villes du monde, pour dire près de laquelle on est sans rien demander à personne. Communes françaises
 * (geo.api.gouv.fr, Licence Ouverte) et villes de tous les autres pays (GeoNames, CC BY 4.0), sous leur nom français
 * pour les plus connues.
 * Une ligne par ville, par latitude croissante : latitude et longitude en millièmes de degré, centaines d'habitants,
 * pays et nom, séparés par des tabulations.
 */
class CityIndex private constructor(
    private val latitudes: IntArray,
    private val longitudes: IntArray,
    private val people: IntArray,
    /** Début du pays et du nom de chaque ville dans [text]. */
    private val starts: IntArray,
    private val text: ByteArray,
) {
    val size: Int get() = latitudes.size

    /**
     * La ville la plus proche. Une grande compte d'un peu plus loin : à l'intérieur de Paris, la mairie d'une commune
     * voisine peut être plus près que Notre-Dame. Nul au milieu de nulle part.
     */
    fun nearest(place: Place): City? {
        val latitude = place.latitude * 1000
        val longitude = place.longitude * 1000
        val narrow = cos(Math.toRadians(place.latitude))
        var best = -1
        var bestScore = Double.MAX_VALUE
        var bestDistance = 0.0
        var i = latitudes.binarySearch((latitude - REACH / KILOMETRES).toInt()).let { if (it < 0) -it - 1 else it }
        while (i > 0 && i < size && latitudes[i - 1] == latitudes[i]) i--
        while (i < size && latitudes[i] <= latitude + REACH / KILOMETRES) {
            val aside = abs(longitudes[i] - longitude).let { if (it > HALF_TURN) 2 * HALF_TURN - it else it }
            val distance = hypot((latitudes[i] - latitude) * KILOMETRES, aside * KILOMETRES * narrow)
            if (distance <= REACH) {
                val score = distance / max(people[i], FEWEST).toDouble().pow(WEIGHT)
                if (score < bestScore) {
                    best = i
                    bestScore = score
                    bestDistance = distance
                }
            }
            i++
        }
        if (best < 0) return null
        return City(nameOf(best), countryOf(best), bestDistance)
    }

    private fun endOf(city: Int): Int = if (city + 1 < size) starts[city + 1] else text.size
    internal fun nameOf(city: Int): String = String(text, starts[city] + 2, endOf(city) - starts[city] - 2)
    internal fun countryOf(city: Int): String = String(text, starts[city], 2)
    internal fun townAt(city: Int) =
        Town(nameOf(city), countryOf(city), Place(latitudes[city] / 1000.0, longitudes[city] / 1000.0), people[city])

    /** La ville d'au moins [people] centaines d'habitants qui compte le plus autour de [place], jusqu'à une trentaine de kilomètres. */
    fun largeNear(place: Place, people: Int, except: String? = null): Town? {
        val (latitude, longitude) = place
        val wide = NEIGHBOURHOOD / cos(Math.toRadians(latitude.coerceIn(-80.0, 80.0)))
        val box = MapBounds(latitude - NEIGHBOURHOOD, (longitude - wide).let { if (it < -180) it + 360 else it }, latitude + NEIGHBOURHOOD, (longitude + wide).let { if (it > 180) it - 360 else it })
        // Deux fois moins à cinq kilomètres, neuf fois moins à vingt-cinq : la grande ville l'emporte sur ses quartiers.
        return largest(box, 12) { it.people >= people && it.name != except }
            .maxByOrNull { it.people / (1 + PlaceRules.distance(it.place, place) / 12_000).pow(2) }
    }

    internal fun placeOf(city: Int) = Triple(latitudes[city] / 1000.0, longitudes[city] / 1000.0, people[city])

    /** Les [limit] plus grandes villes de [bounds] que [accept] garde, pour les écrire sur la carte. */
    fun largest(bounds: MapBounds, limit: Int, accept: (Town) -> Boolean = { true }): List<Town> {
        val (south, north) = (bounds.south * 1000).toInt() to (bounds.north * 1000).toInt()
        val first = latitudes.binarySearch(south).let { if (it < 0) -it - 1 else it }
        // La plus petite des retenues en tête : elle cède sa place.
        val best = PriorityQueue<Int>(compareBy { people[it] })
        var i = first
        while (i > 0 && i < size && latitudes[i - 1] == latitudes[i]) i--
        while (i < size && latitudes[i] <= north) {
            val fits = best.size < limit || people[i] > people[best.element()]
            if (fits && Place(latitudes[i] / 1000.0, longitudes[i] / 1000.0) in bounds && accept(townAt(i))) {
                best += i
                if (best.size > limit) best.remove()
            }
            i++
        }
        return best.sortedByDescending { people[it] }.map(::townAt)
    }

    companion object {
        /** Kilomètres dans un millième de degré de latitude. */
        private const val KILOMETRES = 0.1112
        private const val HALF_TURN = 180_000
        private const val REACH = 50.0

        /** En degrés de latitude. */
        private const val NEIGHBOURHOOD = 0.3

        /**
         * Mesuré sur 7 500 adresses réelles : 73 à 89 % de communes justes, contre 32 à 88 % à la seule distance. Et sur
         * 50 endroits connus du reste du monde : 44 justes, les autres dans un quartier ou une ville voisine.
         */
        private const val WEIGHT = 0.3
        private const val FEWEST = 5

        fun read(input: InputStream): CityIndex {
            val all = input.readBytes()
            val count = all.count { it == NEW_LINE }
            val numbers = Array(3) { IntArray(count) }
            val starts = IntArray(count)
            val text = ByteArray(all.size)
            var (from, to) = 0 to 0
            for (city in 0 until count) {
                for (column in numbers) {
                    val negative = all[from] == MINUS
                    if (negative) from++
                    var value = 0
                    while (all[from] != TAB) value = value * 10 + (all[from++] - ZERO)
                    from++
                    column[city] = if (negative) -value else value
                }
                starts[city] = to
                while (all[from] != NEW_LINE) {
                    if (all[from] != TAB) text[to++] = all[from]
                    from++
                }
                from++
            }
            return CityIndex(numbers[0], numbers[1], numbers[2], starts, text.copyOf(to))
        }

        private const val NEW_LINE = '\n'.code.toByte()
        private const val TAB = '\t'.code.toByte()
        private const val MINUS = '-'.code.toByte()
        private const val ZERO = '0'.code.toByte()
    }
}
