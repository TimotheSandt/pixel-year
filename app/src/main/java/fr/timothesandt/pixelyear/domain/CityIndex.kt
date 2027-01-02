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
    private fun nameOf(city: Int): String = String(text, starts[city] + 2, endOf(city) - starts[city] - 2)
    private fun countryOf(city: Int): String = String(text, starts[city], 2)
    private fun townAt(city: Int) =
        Town(nameOf(city), countryOf(city), Place(latitudes[city] / 1000.0, longitudes[city] / 1000.0), people[city])

    /** Prépare la recherche avant la première lettre : elle demande de relire tous les noms. */
    fun prepare() {
        searchable
    }

    /** Tous les noms tels qu'on les cherche, chacun entre deux espaces. */
    private val searchable: Searchable by lazy {
        val all = StringBuilder(text.size)
        val begins = IntArray(size)
        for (city in 0 until size) {
            begins[city] = all.length
            all.append(' ').appendKey(nameOf(city)).append(' ')
        }
        Searchable(all.toString(), begins)
    }

    private class Searchable(val names: String, val begins: IntArray)

    /**
     * Les villes dont un mot commence par [query], sans compter accents, majuscules ni traits d'union. Celles qui
     * s'appellent exactement ainsi d'abord, puis les plus peuplées.
     */
    fun search(query: String, limit: Int = 30): List<Town> {
        val key = StringBuilder().appendKey(query).toString()
        if (key.isEmpty()) return emptyList()
        val (names, begins) = searchable.names to searchable.begins
        val found = LinkedHashSet<Int>()
        var at = names.indexOf(" $key")
        while (at >= 0) {
            found += begins.binarySearch(at).let { if (it < 0) -it - 2 else it }
            at = names.indexOf(" $key", at + 1)
        }
        fun isExact(city: Int) = names.startsWith(" $key ", begins[city]) && begins[city] + key.length + 2 == (begins.getOrNull(city + 1) ?: names.length)
        return found.sortedWith(compareBy({ !isExact(it) }, { -people[it] })).take(limit).map(::townAt)
    }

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

        /** « Saint-Étienne » et « saint etienne » se cherchent pareil. */
        private fun StringBuilder.appendKey(name: String): StringBuilder {
            val start = length
            var gap = false
            for (letter in name) {
                val plain = plain(letter)
                when {
                    plain == " " -> gap = length > start
                    plain.isNotEmpty() -> {
                        if (gap) append(' ')
                        gap = false
                        append(plain)
                    }
                }
            }
            return this
        }

        /** Gardé par lettre : sans cela, les 250 000 noms prendraient des secondes. Un accent séparé de sa lettre disparaît. */
        private val PLAIN = arrayOfNulls<String>(Char.MAX_VALUE.code + 1)
        private fun plain(letter: Char): String = PLAIN[letter.code]
            ?: fold(letter.toString()).let { if (it.all(Char::isLetterOrDigit)) it else " " }.also { PLAIN[letter.code] = it }

        private const val NEW_LINE = '\n'.code.toByte()
        private const val TAB = '\t'.code.toByte()
        private const val MINUS = '-'.code.toByte()
        private const val ZERO = '0'.code.toByte()
    }
}
