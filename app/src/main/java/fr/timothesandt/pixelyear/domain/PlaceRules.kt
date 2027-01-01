package fr.timothesandt.pixelyear.domain

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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

    /** « de Lyon », « d'Écully », « du Mans », « des Abymes » : pour écrire « près de… ». */
    fun of(city: String): String = when {
        city.startsWith("Le ") -> "du " + city.drop(3)
        city.startsWith("Les ") -> "des " + city.drop(4)
        city.first().lowercaseChar() in "aàâäeéèêëiîïoôöuùûüœ" -> "d’$city"
        else -> "de $city"
    }
}
