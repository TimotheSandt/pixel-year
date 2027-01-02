package fr.timothesandt.pixelyear.domain

import java.io.InputStream
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Un lieu trouvé par son nom. [alias] : l'autre nom qui a répondu, s'il ne s'appelle pas ainsi chez nous. [near] : la
 * grande ville voisine, pour un quartier ou pour départager deux homonymes. [days] : les journées notées là.
 */
data class FoundTown(
    val town: Town,
    val region: String?,
    val alias: String? = null,
    val isQuarter: Boolean = false,
    val near: String? = null,
    val days: Int = 0,
) {
    /** Jusqu'où s'étend le lieu, en mètres, à peu près : GeoNames n'en donne que le centre et les habitants. */
    val reach: Double get() = if (isQuarter) QUARTER_REACH else TOWN_REACH + sqrt(town.people * 100.0) * PER_ROOT

    private companion object {
        const val QUARTER_REACH = 1500.0
        const val TOWN_REACH = 2500.0
        const val PER_ROOT = 5.0
    }
}

/** Ce qui fait passer un lieu devant les autres : près de [around], ou là où la personne est déjà allée. */
class SearchContext(val around: Place? = null, used: List<Place> = emptyList()) {
    private val cells = used.mapTo(HashSet()) { cell(it.latitude, it.longitude) }

    fun isUsed(place: Place): Boolean = cells.isNotEmpty() &&
        (-1..1).any { down -> (-1..1).any { right -> cell(place.latitude + down * CELL, place.longitude + right * CELL) in cells } }

    private fun cell(latitude: Double, longitude: Double): Long = floor(latitude / CELL).toLong() * 10_000 + floor(longitude / CELL).toLong()

    private companion object {
        /** Environ cinq kilomètres. */
        const val CELL = 0.05
    }
}

/**
 * Chercher une ville ou un quartier par un de ses noms, dans toutes les langues connues, même mal écrit. Complète
 * [CityIndex] avec un fichier qui ne sert qu'à cela (GeoNames, CC BY 4.0), à ne garder en mémoire que le temps de chercher.
 *
 * Rangé par colonnes, qui se compriment bien mieux que des lignes. Les régions, une par ligne, puis une ligne vide. Les
 * numéros de région des villes, dans l'ordre de [CityIndex] (-1 si inconnue), puis leurs autres noms, une ligne par ville.
 * Puis les quartiers : leurs latitudes et leurs longitudes, en millièmes de degré et en écart avec le précédent, leurs
 * centaines d'habitants, leurs régions, leurs pays collés, et enfin leurs noms, un par ligne.
 */
class PlaceSearch private constructor(
    private val cities: CityIndex,
    private val regions: List<String>,
    /** Région de chaque lieu : les villes, puis les quartiers. */
    private val regionOf: ShortArray,
    private val latitudes: IntArray,
    private val longitudes: IntArray,
    private val people: IntArray,
    /** Noms tels qu'ils s'écrivent, séparés par des tabulations : autres noms d'une ville, ou pays et nom d'un quartier. */
    private val written: ByteArray,
    private val writtenAt: IntArray,
    /** Noms tels qu'on les cherche, entre deux fins de ligne. Le premier d'un lieu est celui de chez nous. */
    private val names: ByteArray,
    private val namesAt: IntArray,
) {
    val size: Int get() = regionOf.size

    /** Place occupée, en octets. */
    val bytes: Long get() = names.size + written.size + 2L * size + 4L * (namesAt.size + writtenAt.size + 3 * latitudes.size)

    private fun isQuarter(entry: Int) = entry >= cities.size
    private fun raw(entry: Int) = String(written, writtenAt[entry], writtenAt[entry + 1] - writtenAt[entry])
    private fun townOf(entry: Int): Town {
        if (!isQuarter(entry)) return cities.townAt(entry)
        val at = entry - cities.size
        return raw(entry).let { Town(it.drop(2), it.take(2), Place(latitudes[at] / 1000.0, longitudes[at] / 1000.0), people[at]) }
    }

    /** [grade] : à quel point le nom répond à la demande. [at] : où, dans [names]. */
    private class Hit(val entry: Int, val grade: Double, val at: Int)

    /** Les lieux qui répondent à [query], le plus probable d'abord. [countryName] donne le nom d'un pays d'après son code. */
    fun search(query: String, context: SearchContext = SearchContext(), limit: Int = 30, countryName: (String) -> String = { it }): List<FoundTown> {
        val key = keyOf(query)
        if (key.isEmpty() || key.length > LONGEST) return emptyList()
        val hits = HashMap<Int, Hit>()
        exact(key, hits)
        val words = key.split(' ')
        // « Paris Texas », « Saint-Denis, Réunion » : la fin dit où.
        if (words.size > 1 && hits.values.none { it.grade >= FULL_ALIAS }) {
            for (kept in words.size - 1 downTo 1) {
                val where = words.drop(kept)
                val found = HashMap<Int, Hit>().also { exact(words.take(kept).joinToString(" "), it) }
                found.values.filter { it.grade >= START_ALIAS && isIn(it.entry, where, countryName) }.forEach { hits.merge(it.entry, it, ::better) }
                if (hits.isNotEmpty()) return ranked(hits.values, context, limit)
            }
        }
        if (hits.size < FEW && key.length >= SHORTEST_FUZZY) close(key, hits)
        return ranked(hits.values, context, limit)
    }

    private fun better(a: Hit, b: Hit) = if (b.grade > a.grade) b else a

    private fun isIn(entry: Int, where: List<String>, countryName: (String) -> String): Boolean {
        val country = if (isQuarter(entry)) raw(entry).take(2) else cities.countryOf(entry)
        val place = " " + keyOf("${regions.getOrNull(regionOf[entry].toInt()).orEmpty()} ${countryName(country)} $country")
        return where.all { " $it" in place }
    }

    private fun entryAt(at: Int): Int = namesAt.binarySearch(at).let { if (it < 0) -it - 2 else it }

    /** Tous les noms dont un mot commence par [key]. */
    private fun exact(key: String, hits: HashMap<Int, Hit>) {
        val wanted = key.encodeToByteArray()
        val (first, last) = wanted.first() to names.size - wanted.size
        var at = 1
        while (at < last) {
            if (names[at] == first && names[at - 1] <= SPACE && matches(wanted, at)) {
                val starts = names[at - 1] == LINE
                val whole = names[at + wanted.size] == LINE
                val entry = entryAt(at)
                val own = at == namesAt[entry]
                val grade = when {
                    starts && whole -> if (own) FULL else FULL_ALIAS
                    starts -> if (own) START else START_ALIAS
                    else -> if (at < ownEnd(entry)) WORD else WORD_ALIAS
                }
                hits.merge(entry, Hit(entry, grade, at), ::better)
            }
            at++
        }
    }

    /** Où finit le premier nom de [entry], celui de chez nous. */
    private fun ownEnd(entry: Int): Int {
        var at = namesAt[entry]
        while (names[at] != LINE) at++
        return at
    }

    private fun matches(wanted: ByteArray, at: Int): Boolean {
        for (i in 1 until wanted.size) if (names[at + i] != wanted[i]) return false
        return true
    }

    /** Les noms presque pareils : une lettre fausse, en trop, oubliée ou échangée avec sa voisine ; deux dans un long nom. */
    private fun close(key: String, hits: HashMap<Int, Hit>) {
        val wanted = key.encodeToByteArray()
        val most = if (key.length < LONG_FUZZY) 1 else 2
        val rows = Array(3) { IntArray(wanted.size + 1) }
        for (at in 1 until names.size - 1) {
            if (names[at - 1] > SPACE) continue
            // Une faute dès la première lettre en laisse une juste à côté : de quoi écarter presque tout sans calculer.
            val first = names[at]
            val second = names[at + 1]
            if (first != wanted[0] && first != wanted[1] && second != wanted[0] && second != wanted[1]) continue
            val wrong = errors(wanted, at, most, rows)
            if (wrong > most) continue
            val entry = entryAt(at)
            val starts = names[at - 1] == LINE
            // Tout le nom est presque pareil, et pas seulement son début.
            val whole = starts && (-wrong..wrong).any { names.getOrNull(at + wanted.size + it) == LINE }
            val own = at < ownEnd(entry)
            val grade = if (whole) CLOSE_NAME else if (starts) START else WORD
            hits.merge(entry, Hit(entry, grade - wrong - if (own) 0.0 else WORD, at), ::better)
        }
    }

    /** Le moins d'erreurs entre [wanted] et un début du texte à partir de [from], ou plus que [most] : abandonné. */
    private fun errors(wanted: ByteArray, from: Int, most: Int, rows: Array<IntArray>): Int {
        val size = wanted.size
        for (i in 0..size) rows[0][i] = i
        var best = if (size <= most) size else most + 1
        for (row in 1..size + most) {
            val at = from + row - 1
            if (at >= names.size || names[at] == LINE) break
            val letter = names[at]
            val now = rows[row % 3]
            val before = rows[(row + 2) % 3]
            val older = rows[(row + 1) % 3]
            val low = maxOf(1, row - most)
            val high = min(size, row + most)
            // Hors de cette bande, il y a déjà trop d'erreurs.
            now[low - 1] = if (low == 1) row else most + 1
            var least = now[low - 1]
            for (i in low..high) {
                var cost = before[i - 1] + if (wanted[i - 1] == letter) 0 else 1
                if (i < row + most) cost = min(cost, before[i] + 1)
                cost = min(cost, now[i - 1] + 1)
                if (row > 1 && i > 1 && wanted[i - 1] == names[at - 1] && wanted[i - 2] == letter) cost = min(cost, older[i - 2] + 1)
                now[i] = cost
                least = min(least, cost)
            }
            if (high < size) now[high + 1] = most + 1
            if (high == size) best = min(best, now[size])
            if (least > most) break
        }
        return best
    }

    private fun ranked(hits: Collection<Hit>, context: SearchContext, limit: Int): List<FoundTown> {
        val best = PriorityQueue<Pair<Hit, Double>>(compareBy({ it.second }, { -it.first.entry }))
        for (hit in hits) {
            val score = score(hit, context)
            if (best.size == limit && score <= best.element().second) continue
            best += hit to score
            if (best.size > limit) best.remove()
        }
        val sorted = best.sortedWith(compareBy({ -it.second }, { it.first.entry })).map { it.first }
        val found = sorted.map { hit -> FoundTown(townOf(hit.entry), regions.getOrNull(regionOf[hit.entry].toInt()), aliasOf(hit), isQuarter(hit.entry)) }
        val same = found.groupingBy { Triple(it.town.name, it.region, it.town.country) }.eachCount()
        return found.map { if (it.isQuarter || same.getValue(Triple(it.town.name, it.region, it.town.country)) > 1) it.copy(near = bigNeighbour(it.town)) else it }
    }

    private fun score(hit: Hit, context: SearchContext): Double {
        val at = hit.entry - cities.size
        val (latitude, longitude, crowd) = if (at < 0) cities.placeOf(hit.entry) else Triple(latitudes[at] / 1000.0, longitudes[at] / 1000.0, people[at])
        val place = Place(latitude, longitude)
        val near = context.around?.let { from ->
            val aside = abs(from.longitude - longitude).let { if (it > 180) 360 - it else it }
            CLOSEST / (1 + hypot(from.latitude - latitude, aside * cos(Math.toRadians(latitude))) * KILOMETRES / CLOSE)
        } ?: 0.0
        return hit.grade + log10(crowd * 100.0 + FEWEST) + near + (if (context.isUsed(place)) USED else 0.0) - if (at < 0) 0.0 else QUARTER
    }

    /** Le nom qui a répondu, tel qu'il s'écrit, si ce n'est pas le premier. */
    private fun aliasOf(hit: Hit): String? {
        if (isQuarter(hit.entry)) return null
        val rank = (namesAt[hit.entry] until hit.at).count { names[it] == LINE }
        return if (rank == 0) null else raw(hit.entry).split('\t').getOrNull(rank - 1)
    }

    private fun bigNeighbour(town: Town): String? = cities.largeNear(town.place, town.people + 1, town.name)?.name

    companion object {
        private const val LINE = '\n'.code.toByte()
        private const val SPACE = ' '.code.toByte()
        private const val TAB = '\t'.code.toByte()
        private const val MINUS = '-'.code.toByte()
        private const val ZERO = '0'.code.toByte()

        /** La ligne vide, les régions des villes, et les cinq colonnes des quartiers. */
        private const val OTHER_LINES = 7

        // Ce que vaut chaque façon de répondre. Dix fois plus d'habitants valent un point.
        private const val FULL = 4.0
        private const val FULL_ALIAS = 3.6
        private const val CLOSE_NAME = 2.5
        private const val START = 1.5
        private const val START_ALIAS = 0.7
        private const val WORD = 0.4
        private const val WORD_ALIAS = 0.0
        private const val USED = 1.5
        private const val QUARTER = 0.3

        /** Tout près vaut autant que mille fois plus d'habitants, et moitié moins à [CLOSE] kilomètres. */
        private const val CLOSEST = 3.0
        private const val CLOSE = 30.0
        private const val KILOMETRES = 111.2
        private const val FEWEST = 30.0

        /** En dessous, la demande est sans doute mal écrite. */
        private const val FEW = 5
        private const val SHORTEST_FUZZY = 4
        private const val LONG_FUZZY = 9
        private const val LONGEST = 60

        /** « Saint-Étienne » et « saint etienne », « Łódź » et « lodz » se cherchent pareil. */
        fun keyOf(name: String): String = StringBuilder().appendKey(name).toString()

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

        /** Gardé par lettre : sans cela, les noms prendraient des secondes. Un accent séparé de sa lettre disparaît. */
        private val PLAIN = arrayOfNulls<String>(Char.MAX_VALUE.code + 1)
        private val LETTERS = mapOf('ß' to "ss", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'æ' to "ae", 'ı' to "i")
        private fun plain(letter: Char): String = PLAIN[letter.code] ?: run {
            val folded = fold(letter.toString()).map { LETTERS[it] ?: it.toString() }.joinToString("")
            (if (folded.all(Char::isLetterOrDigit)) folded else " ").also { PLAIN[letter.code] = it }
        }

        /** Un tableau d'octets qui grandit. */
        private class Bytes(size: Int) {
            var all = ByteArray(size)
            var size = 0
            fun add(byte: Byte) {
                if (size == all.size) all = all.copyOf(size * 3 / 2)
                all[size++] = byte
            }

            fun add(text: CharSequence) = text.toString().encodeToByteArray().forEach(::add)
        }

        fun read(cities: CityIndex, input: InputStream): PlaceSearch {
            val all = input.readBytes()
            var at = 0
            fun line(): String {
                val from = at
                while (all[at] != LINE) at++
                return String(all, from, at++ - from)
            }
            fun numbers(count: Int) = IntArray(count) {
                val negative = all[at] == MINUS
                if (negative) at++
                var value = 0
                while (all[at] != TAB && all[at] != LINE) value = value * 10 + (all[at++] - ZERO)
                check(all[at++] == (if (it == count - 1) LINE else TAB)) { "Ce fichier ne va pas avec ces villes" }
                if (negative) -value else value
            }
            val regions = generateSequence { line().ifEmpty { null } }.toList()
            val (names, written) = Bytes(all.size) to Bytes(all.size)
            val rest = all.count { it == LINE } - regions.size - cities.size - OTHER_LINES
            val total = cities.size + rest
            val (namesAt, writtenAt) = IntArray(total) to IntArray(total + 1)
            val cityRegions = numbers(cities.size)
            val key = StringBuilder()
            fun name(text: String) {
                key.clear()
                names.add(key.appendKey(text).ifEmpty { "?" })
                names.add(LINE)
            }
            names.add(LINE)
            for (city in 0 until cities.size) {
                namesAt[city] = names.size
                writtenAt[city] = written.size
                name(cities.nameOf(city))
                val others = line()
                if (others.isEmpty()) continue
                others.split('\t').forEach(::name)
                written.add(others)
            }
            val (latitudes, longitudes) = numbers(rest) to numbers(rest)
            for (i in 1 until rest) {
                latitudes[i] += latitudes[i - 1]
                longitudes[i] += longitudes[i - 1]
            }
            val people = numbers(rest)
            val quarterRegions = numbers(rest)
            val countries = line()
            check(countries.length == 2 * rest) { "Ce fichier ne va pas avec ces villes" }
            for (i in 0 until rest) {
                val entry = cities.size + i
                namesAt[entry] = names.size
                writtenAt[entry] = written.size
                val quarter = line()
                name(quarter)
                written.add(countries.substring(2 * i, 2 * i + 2))
                written.add(quarter)
            }
            writtenAt[total] = written.size
            val regionOf = ShortArray(total) { (if (it < cities.size) cityRegions[it] else quarterRegions[it - cities.size]).toShort() }
            return PlaceSearch(
                cities, regions, regionOf, latitudes, longitudes, people,
                written.all.copyOf(written.size), writtenAt, names.all.copyOf(names.size), namesAt,
            )
        }
    }
}
