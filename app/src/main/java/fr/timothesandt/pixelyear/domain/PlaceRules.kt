package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Un endroit déjà utilisé : son nom s'il en a un, ses journées, et la dernière. */
data class KnownPlace(val place: Place, val name: String?, val days: Int, val last: LocalDate?)

/** Nommer un endroit sans jamais toucher à ses coordonnées. */
object PlaceRules {
    /** Autour d'un nom donné par la personne, en mètres, sans compter l'imprécision de la mesure. */
    const val NAME_RADIUS = 100.0
    private const val MOST_ACCURACY = 100.0
    const val LONGEST_NAME = 60
    const val LONGEST_ADDRESS = 300
    private const val EARTH = 6_371_000.0
    private val SPOT = Regex("""-?\d{1,2}\.\d{4},-?\d{1,3}\.\d{4}""")

    /** En mètres, au plus court, même de part et d'autre du changement de date. */
    fun distance(a: Place, b: Place): Double {
        val (from, to) = Math.toRadians(a.latitude) to Math.toRadians(b.latitude)
        val half = sin((to - from) / 2).pow(2) + cos(from) * cos(to) * sin(Math.toRadians(b.longitude - a.longitude) / 2).pow(2)
        return 2 * EARTH * asin(sqrt(half.coerceIn(0.0, 1.0)))
    }

    /** Ce qui identifie un point pour son adresse : à une dizaine de mètres près. */
    fun spot(place: Place): String = "%.4f,%.4f".format(Locale.ROOT, place.latitude, place.longitude)
    fun isSpot(text: String): Boolean = SPOT.matches(text)

    /** Le plus proche des [names] qui vaut pour [place], mesuré à [accuracy] mètres près. */
    fun <T> nameAt(names: List<T>, place: Place, accuracy: Double?, where: (T) -> Place): T? {
        val reach = NAME_RADIUS + (accuracy ?: 0.0).coerceIn(0.0, MOST_ACCURACY)
        return names.map { it to distance(where(it), place) }.filter { it.second <= reach }.minByOrNull { it.second }?.first
    }

    private const val RECENT = 8

    /**
     * Les endroits nommés, les plus utilisés d'abord, puis les derniers où la personne a noté quelque chose. [noted] :
     * du plus récent au plus ancien. Deux mesures proches ne font qu'un endroit, à sa dernière position.
     */
    fun known(names: List<Pair<String, Place>>, noted: List<Pair<LocalDate, Place>>): List<KnownPlace> {
        val (named, free) = noted.groupBy { (_, place) -> nameAt(names, place, null) { it.second } }.entries.partition { it.key != null }
        val visits = named.associate { (name, here) -> name to here.map { it.first }.distinct() }
        val mine = names.map { name -> visits[name].orEmpty().let { KnownPlace(name.second, name.first, it.size, it.maxOrNull()) } }
            .sortedWith(compareByDescending<KnownPlace> { it.days }.thenByDescending { it.last }.thenBy { it.name })
        val recent = mutableListOf<Pair<Place, MutableSet<LocalDate>>>()
        free.flatMap { it.value }.forEach { (date, place) ->
            val same = recent.find { distance(it.first, place) <= NAME_RADIUS }
            if (same != null) same.second += date else if (recent.size < RECENT) recent += place to mutableSetOf(date)
        }
        return mine + recent.map { (place, days) -> KnownPlace(place, null, days.size, days.max()) }
    }

    /** « de Lyon », « d'Écully », « du Mans », « des Abymes » : pour écrire « près de… ». */
    fun of(city: String): String = when {
        city.startsWith("Le ") -> "du " + city.drop(3)
        city.startsWith("Les ") -> "des " + city.drop(4)
        city.first().lowercaseChar() in "aàâäeéèêëiîïoôöuùûüœ" -> "d’$city"
        else -> "de $city"
    }
}
