package fr.timothesandt.pixelyear.domain

import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Les adresses d'un département, triées par latitude pour trouver la plus proche sans tout lire en mémoire.
 * Fabriqué d'après un fichier CSV de la Base Adresse Nationale.
 * En-tête (marque, adresses, voies, taille des textes), puis par colonnes : latitudes et longitudes en millionièmes de
 * degré, numéros, voies ; puis par voie le début de son texte ; puis les textes.
 */
class AddressIndex(private val data: ByteBuffer) {
    /** [number] : avec « bis » ou « ter ». Vide si l'adresse n'en a pas. [distance] en mètres. */
    data class Found(val number: String, val street: String, val town: String, val distance: Double) {
        val text: String get() = "$number $street, $town".trim()
    }

    val size: Int
    private val streets: Int

    init {
        if (data.capacity() < HEADER || data.getInt(0) != MARK) throw IOException("Ce n'est pas un fichier d'adresses")
        size = data.getInt(4)
        streets = data.getInt(8)
        if (size < 0 || streets < 0 || HEADER + 16L * size + 4L * streets + data.getInt(12) != data.capacity().toLong()) throw IOException("Fichier d'adresses incomplet")
    }

    private fun latitude(i: Int) = data.getInt(HEADER + 4 * i)
    private fun longitude(i: Int) = data.getInt(HEADER + 4 * (size + i))
    private fun number(i: Int) = data.getInt(HEADER + 4 * (2 * size + i))
    private fun street(i: Int) = data.getInt(HEADER + 4 * (3 * size + i))

    /** La plus proche à moins de [REACH] mètres : au-delà, ce serait l'adresse d'un autre. */
    fun nearest(place: Place): Found? {
        val (latitude, longitude) = place.latitude * MICRO to place.longitude * MICRO
        val narrow = cos(Math.toRadians(place.latitude))
        val margin = REACH / METRES
        var (low, high) = 0 to size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (latitude(middle) < latitude - margin) low = middle + 1 else high = middle
        }
        var best = -1
        var nearest = REACH
        var i = low
        while (i < size && latitude(i) <= latitude + margin) {
            val aside = abs(longitude(i) - longitude) * METRES * narrow
            if (aside <= nearest) {
                val distance = hypot((latitude(i) - latitude) * METRES, aside)
                if (distance <= nearest) {
                    best = i
                    nearest = distance
                }
            }
            i++
        }
        if (best < 0) return null
        val (name, town) = streetText(street(best)).split('\t')
        val number = number(best)
        val suffix = SUFFIXES.getOrElse(number and 0xFF) { "" }
        return Found(if (number < 0) "" else "${number shr 8} $suffix".trim(), name, town, nearest)
    }

    private fun streetText(street: Int): String {
        val offsets = HEADER + 16 * size
        val texts = offsets + 4 * streets
        val start = data.getInt(offsets + 4 * street)
        val end = if (street + 1 < streets) data.getInt(offsets + 4 * (street + 1)) else data.capacity() - texts
        return String(ByteArray(end - start) { data.get(texts + start + it) })
    }

    class NotAddresses : IOException("Colonnes inconnues")
    class TooMany : IOException("Trop d'adresses")

    /** [department] : code du département de la première adresse. */
    data class Built(val department: String, val count: Int)

    companion object {
        const val REACH = 75.0
        private const val MICRO = 1_000_000.0
        private const val METRES = 0.1112
        private const val MARK = 0x50594131
        private const val HEADER = 16

        /** Le plus peuplé des départements en a 1,1 million. La France entière ne tiendrait pas en mémoire. */
        private const val MOST = 2_000_000

        /** Au-delà, ce ne sont plus des numéros mais des repères pour les lieux sans numéro. */
        private const val HIGHEST = 5_000
        private val SUFFIXES = listOf("", "bis", "ter", "quater", "quinquies") + ('A'..'Z').map(Char::toString)

        /** Lit le CSV et écrit le fichier trié. [onRow] : appelé régulièrement, pour montrer où on en est ou s'arrêter. */
        fun build(csv: BufferedReader, onRow: () -> Unit = {}): Pair<Built, (DataOutputStream) -> Unit> {
            val header = fields(csv.readLine() ?: throw NotAddresses()).map { it.removePrefix("\uFEFF") }
            val (number, suffix, street, postcode, town) = listOf("numero", "rep", "nom_voie", "code_postal", "nom_commune").map(header::indexOf)
            val (longitude, latitude, code) = listOf("lon", "lat", "code_insee").map(header::indexOf)
            if (minOf(minOf(number, suffix, street), minOf(postcode, town, longitude), minOf(latitude, code)) < 0) throw NotAddresses()
            var columns = Array(4) { IntArray(1 shl 16) }
            val known = LinkedHashMap<String, Int>()
            var count = 0
            var department = ""
            while (true) {
                val row = fields(csv.readLine() ?: break)
                val place = Place.of(row.getOrNull(latitude)?.toDoubleOrNull(), row.getOrNull(longitude)?.toDoubleOrNull()) ?: continue
                val name = row[street].replace('\t', ' ').trim()
                if (name.isEmpty()) continue
                if (count == MOST) throw TooMany()
                if (count == columns[0].size) columns = Array(4) { columns[it].copyOf(count * 2) }
                if (department.isEmpty()) department = row[code].let { it.take(if (it.startsWith("97") || it.startsWith("98")) 3 else 2) }
                columns[0][count] = Math.round(place.latitude * MICRO).toInt()
                columns[1][count] = Math.round(place.longitude * MICRO).toInt()
                columns[2][count] = row[number].toIntOrNull()?.takeIf { it in 1..<HIGHEST }?.let { (it shl 8) + suffixOf(row[suffix]) } ?: -1
                columns[3][count] = known.getOrPut("$name\t${row[postcode]} ${row[town]}".trim()) { known.size }
                count++
                if (count % 5_000 == 0) onRow()
            }
            if (count == 0 || !department.matches(Regex("[0-9AB]{2,3}"))) throw NotAddresses()
            val order = LongArray(count) { (columns[0][it].toLong() shl 32) or it.toLong() }.apply { sort() }
            val texts = known.keys.map(String::encodeToByteArray)
            return Built(department, count) to { output ->
                intArrayOf(MARK, count, texts.size, texts.sumOf { it.size }).forEach(output::writeInt)
                columns.forEach { column -> order.forEach { output.writeInt(column[it.toInt()]) } }
                var start = 0
                texts.forEach {
                    output.writeInt(start)
                    start += it.size
                }
                texts.forEach(output::write)
            }
        }

        private fun suffixOf(text: String): Int = SUFFIXES.indexOfFirst { it.equals(text.trim(), ignoreCase = true) }.coerceAtLeast(0)

        /** Séparés par des points-virgules, parfois entre guillemets, où un guillemet s'écrit deux fois. */
        private fun fields(line: String): List<String> {
            if ('"' !in line) return line.split(';')
            val all = mutableListOf<String>()
            val current = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                when {
                    line[i] == '"' && quoted && line.getOrNull(i + 1) == '"' -> {
                        current.append('"')
                        i++
                    }
                    line[i] == '"' -> quoted = !quoted
                    line[i] == ';' && !quoted -> {
                        all += current.toString()
                        current.clear()
                    }
                    else -> current.append(line[i])
                }
                i++
            }
            return all + current.toString()
        }
    }
}
