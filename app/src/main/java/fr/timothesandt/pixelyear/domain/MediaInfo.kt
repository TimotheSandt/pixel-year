package fr.timothesandt.pixelyear.domain

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Coordonnées en degrés, positives au nord et à l'est. Altitude en mètres. */
data class Place(val latitude: Double, val longitude: Double, val altitude: Double? = null) {
    init {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Lieu impossible" }
    }

    /** « 48,85837° N, 2,29448° E ». */
    fun format(): String {
        fun side(value: Double, positive: Char, negative: Char) =
            "%.5f° %c".format(Locale.FRENCH, abs(value), if (value >= 0) positive else negative)
        return side(latitude, 'N', 'S') + ", " + side(longitude, 'E', 'O')
    }

    companion object {
        fun of(latitude: Double?, longitude: Double?, altitude: Double? = null): Place? =
            if (latitude == null || longitude == null || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) null else Place(latitude, longitude, altitude)

        /** Le lieu d'une vidéo : « +48.8584+002.2945/ », parfois suivi de l'altitude. */
        fun ofIso6709(text: String): Place? = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)?""").find(text.trim())
            ?.groupValues?.let { (_, latitude, longitude, altitude) -> of(latitude.toDoubleOrNull(), longitude.toDoubleOrNull(), altitude.toDoubleOrNull()) }
    }
}

/**
 * Ce que le fichier d'origine disait d'une photo ou d'une vidéo : les champs EXIF sous leur nom technique, et ceux
 * de [Key], lus ailleurs. Tout vient d'un fichier étranger : rien n'est garanti présent, ni sensé. Une valeur qui ne
 * se comprend pas est gardée dans [fields] et absente des propriétés ci-dessous, jamais remplacée.
 */
class MediaInfo private constructor(val fields: Map<String, String>) {
    /** Champs qui ne viennent pas de l'EXIF. */
    object Key {
        const val NAME = "FileName"
        const val TYPE = "FileType"
        const val SIZE = "FileSize"

        /** Dimensions des pixels rangés dans le fichier, avant de le tourner. */
        const val WIDTH = "Width"
        const val HEIGHT = "Height"

        /** Lieu déjà lu, en degrés. */
        const val LATITUDE = "Latitude"
        const val LONGITUDE = "Longitude"
        const val ALTITUDE = "Altitude"

        /** Date donnée par la galerie, en millisecondes : le fichier n'en a pas toujours. */
        const val GALLERY_DATE = "GalleryDate"
        const val VIDEO_DATE = "VideoDate"
        const val DURATION = "Duration"
        const val ROTATION = "Rotation"
        const val FRAME_RATE = "FrameRate"
        const val BITRATE = "Bitrate"
        const val VIDEO_CODEC = "VideoCodec"
        const val AUDIO_CODEC = "AudioCodec"
        const val HDR = "Hdr"
    }

    val name: String? get() = fields[Key.NAME]
    val size: Long? get() = fields[Key.SIZE]?.toLongOrNull()?.takeIf { it > 0 }
    val place: Place? get() = Place.of(number(Key.LATITUDE), number(Key.LONGITUDE), number(Key.ALTITUDE))

    /** Dimensions telles qu'on la voit, une fois droite. */
    val dimensions: Pair<Int, Int>?
        get() {
            val width = fields[Key.WIDTH]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val height = fields[Key.HEIGHT]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val turned = fields["Orientation"] in setOf("5", "6", "7", "8") || fields[Key.ROTATION] in setOf("90", "270")
            return if (turned) height to width else width to height
        }

    /** L'heure de la prise de vue là où elle a été prise, et son décalage s'il est connu. */
    val takenAt: Pair<LocalDateTime, ZoneOffset?>?
        get() {
            fields["DateTimeOriginal"]?.let { text ->
                attempt { LocalDateTime.parse(text.trim(), EXIF_DATE) }?.let { return it to attempt { ZoneOffset.of(fields["OffsetTimeOriginal"].orEmpty().trim()) } }
            }
            return null
        }

    /** Instant de la prise de vue d'après la vidéo ou la galerie, quand il n'y a pas de date EXIF. */
    val instant: Instant?
        get() = fields[Key.VIDEO_DATE]?.let { text -> attempt { LocalDateTime.parse(text.take(15), VIDEO_DATE).toInstant(ZoneOffset.UTC) } }
            // Zéro dans ces formats : 1904 ou 1970, donc une date absente.
            ?.takeIf { it > Instant.EPOCH.plusSeconds(YEAR) }
            ?: fields[Key.GALLERY_DATE]?.toLongOrNull()?.takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    /** Date et heure à montrer, avec leur décalage si le fichier le donne. */
    fun shownDate(zone: ZoneId): Pair<LocalDateTime, ZoneOffset?>? = takenAt ?: instant?.let { LocalDateTime.ofInstant(it, zone) to null }

    /** Marque et modèle, sans répéter la marque : « samsung SM-G991B », mais « Google Pixel 8 ». */
    val camera: String?
        get() {
            val make = fields["Make"]?.trim().orEmpty()
            val model = fields["Model"]?.trim().orEmpty()
            return (if (model.startsWith(make, ignoreCase = true)) model else "$make $model").trim().ifEmpty { null }
        }
    val lens: String? get() = fields["LensModel"]?.trim()?.ifEmpty { null }

    /** « f/1,8 · 1/100 s · ISO 50 · 6,9 mm (24 mm en 24×36) ». */
    val exposure: String?
        get() = listOfNotNull(
            number("FNumber")?.takeIf { it > 0 }?.let { "f/${short(it)}" },
            number("ExposureTime")?.takeIf { it > 0 }?.let { if (it < 0.3) "1/${(1 / it).roundToInt()} s" else "${short(it)} s" },
            (fields["PhotographicSensitivity"] ?: fields["ISOSpeedRatings"])?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let { "ISO $it" },
            number("FocalLength")?.takeIf { it > 0 }?.let { focal ->
                val equivalent = fields["FocalLengthIn35mmFilm"]?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                "${short(focal)} mm" + equivalent?.let { " ($it mm en 24×36)" }.orEmpty()
            },
        ).joinToString(" · ").ifEmpty { null }

    val duration: Long? get() = fields[Key.DURATION]?.toLongOrNull()?.takeIf { it > 0 }

    /** « H.265 · 30 images/s · 12,5 Mbit/s · HDR ». */
    val videoFormat: String?
        get() = listOfNotNull(
            fields[Key.VIDEO_CODEC],
            number(Key.FRAME_RATE)?.takeIf { it > 0 }?.let { "${short(it)} images/s" },
            number(Key.BITRATE)?.takeIf { it > 0 }?.let { "${short(it / 1_000_000)} Mbit/s" },
            fields[Key.HDR],
        ).joinToString(" · ").ifEmpty { null }

    /** Un nombre, écrit en décimal ou en fraction comme dans l'EXIF. */
    private fun number(key: String): Double? {
        val text = fields[key]?.trim() ?: return null
        val value = if ('/' in text) {
            val (top, bottom) = text.split('/', limit = 2).map { it.toDoubleOrNull() }
            if (top == null || bottom == null || bottom == 0.0) null else top / bottom
        } else {
            text.toDoubleOrNull()
        }
        return value?.takeIf { it.isFinite() }
    }

    private fun short(value: Double): String = "%.1f".format(Locale.FRENCH, value).removeSuffix(",0")

    override fun equals(other: Any?) = other is MediaInfo && other.fields == fields
    override fun hashCode() = fields.hashCode()
    override fun toString() = "MediaInfo$fields"

    companion object {
        private const val MAX_FIELDS = 300
        private const val MAX_VALUE = 1_000
        private const val MAX_TOTAL = 24_000
        private const val YEAR = 366L * 24 * 3600
        private val EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
        private val VIDEO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)

        /** Borne et nettoie ce qui vient d'un fichier : une image piégée ne doit pas remplir la base. */
        fun of(fields: Map<String, String?>): MediaInfo {
            var left = MAX_TOTAL
            return MediaInfo(
                buildMap {
                    for ((key, raw) in fields) {
                        val value = raw?.filter { it == '\n' || !it.isISOControl() }?.trim()?.take(MAX_VALUE)
                        if (value.isNullOrEmpty() || key.length > MAX_KEY || size >= MAX_FIELDS) continue
                        left -= key.length + value.length
                        if (left < 0) break
                        put(key, value)
                    }
                },
            )
        }

        private const val MAX_KEY = 60

        private inline fun <T> attempt(read: () -> T): T? = try {
            read()
        } catch (_: DateTimeException) {
            null
        }
    }
}
