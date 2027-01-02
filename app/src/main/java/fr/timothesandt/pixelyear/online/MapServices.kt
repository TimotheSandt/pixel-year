package fr.timothesandt.pixelyear.online

import fr.timothesandt.pixelyear.domain.Place
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.floor
import org.json.JSONException
import org.json.JSONObject

/**
 * Les seuls services que la carte en ligne peut joindre, et tout ce qu'elle a le droit de leur demander. Changer de service
 * se fait ici, et dans les textes de l'accord, qui les nomment. [MapGate] refuse le reste avant de se connecter.
 */
enum class MapService(val host: String, private val paths: Regex, val takesQuestion: Boolean = false) {
    /** Les rues : OpenFreeMap, sans compte ni clé. */
    STREETS("tiles.openfreemap.org", Regex("/planet(/[A-Za-z0-9_-]+/\\d{1,2}/\\d{1,6}/\\d{1,6}\\.pbf)?")),

    /** L'image satellite : seulement l'année 2016 d'EOxCloudless (CC BY 4.0), les autres ont une licence non commerciale. */
    SATELLITE("tiles.maps.eox.at", Regex("/wmts/1\\.0\\.0/s2cloudless_3857/default/g/(\\d|1[0-3])/\\d{1,5}/\\d{1,5}\\.jpg")),

    /** La recherche de rues et de commerces : [FINDER]. */
    SEARCH("photon.komoot.io", Regex("/api/"), takesQuestion = true);

    fun allows(path: String, hasQuestion: Boolean): Boolean = paths.matches(path) && hasQuestion == takesQuestion
}

object MapServices {
    /** Dit où sont les carrés de la semaine : leur adresse change à chaque mise à jour des données. */
    const val STREETS = "https://tiles.openfreemap.org/planet"

    /** Ligne puis colonne. */
    const val SATELLITE = "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg"

    /** Au-delà, le service agrandit la même image : comparé à Paris et à Singapour le 1er janvier 2027. */
    const val SATELLITE_ZOOM = 13

    val FINDER: PlaceFinder = Photon
}

/** Un lieu trouvé en ligne. Ses textes viennent d'un inconnu : bornés, sans caractère caché. */
data class OnlinePlace(val title: String, val detail: String, val place: Place, val zoom: Double)

/** Un service de recherche de lieux. */
interface PlaceFinder {
    /** Tout ce qui part est dans cette adresse : [words], la langue de l'app, et [around] arrondi par [coarse]. */
    fun address(words: String, around: Place?): String

    @Throws(JSONException::class)
    fun read(body: String): List<OnlinePlace>

    companion object {
        /** Un quart de degré, soit 28 km au plus : de quoi trier, pas de quoi situer quelqu'un. */
        private const val STEP = 0.25

        /** Le milieu d'une grande case, le même pour tous ceux qui y regardent. */
        fun coarse(place: Place): Place {
            fun middle(value: Double) = (floor(value / STEP) + 0.5) * STEP
            return Place(middle(place.latitude), middle(place.longitude))
        }
    }
}

/** Photon, de Komoot, sur les données d'OpenStreetMap. Usage raisonnable demandé : une demande par toucher, jamais plus. */
internal object Photon : PlaceFinder {
    private const val MOST = 10
    private const val LONGEST = 120
    private val HIDDEN = Regex("[\\p{Cntrl}\\p{Cf}]+")

    override fun address(words: String, around: Place?): String {
        val near = around?.let(PlaceFinder::coarse)?.let { "&lat=%.3f&lon=%.3f".format(Locale.ROOT, it.latitude, it.longitude) }.orEmpty()
        return "https://${MapService.SEARCH.host}/api/?q=${URLEncoder.encode(words, "UTF-8")}&lang=fr&limit=$MOST$near"
    }

    override fun read(body: String): List<OnlinePlace> {
        val features = JSONObject(body).getJSONArray("features")
        return (0 until minOf(features.length(), MOST)).mapNotNull { one(features.getJSONObject(it)) }.distinctBy { it.title to it.detail }
    }

    /** Nul si ce lieu n'a pas de nom ou pas de position possible : les autres restent utiles. */
    private fun one(feature: JSONObject): OnlinePlace? {
        val point = feature.getJSONObject("geometry").getJSONArray("coordinates")
        val (longitude, latitude) = point.getDouble(0) to point.getDouble(1)
        if (!(latitude in -90.0..90.0 && longitude in -180.0..180.0)) return null
        val about = feature.getJSONObject("properties")
        fun text(key: String) = (about.opt(key) as? String)?.replace(HIDDEN, " ")?.trim()?.take(LONGEST)?.takeIf { it.isNotEmpty() }
        val street = text("street")?.let { listOfNotNull(text("housenumber"), it).joinToString(" ") }
        val title = text("name") ?: street ?: return null
        val city = listOfNotNull(text("postcode"), text("city")).joinToString(" ").takeIf { it.isNotEmpty() }
        val region = if (city == null) text("state") else null
        return OnlinePlace(title, listOfNotNull(street, city, region, text("country")).filter { it != title }.distinct().joinToString(", "), Place(latitude, longitude), zoom(text("type")))
    }

    private fun zoom(type: String?): Double = when (type) {
        "house" -> 17.0
        "street" -> 16.0
        "locality", "district" -> 14.0
        "city" -> 12.0
        "county" -> 9.0
        "state" -> 7.0
        "country" -> 5.0
        else -> 15.0
    }
}
