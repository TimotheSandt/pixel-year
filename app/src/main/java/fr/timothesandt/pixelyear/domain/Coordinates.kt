package fr.timothesandt.pixelyear.domain

/** Lire des coordonnées collées : décimales, degrés et minutes, ou lien d'une autre app de cartes. Rien n'est ouvert. */
object Coordinates {
    private const val NUMBER = """([+-]?\d{1,3}(?:\.\d+)?)"""
    private const val PRECISE = """([+-]?\d{1,3}\.\d+)"""
    private const val COMMA = "(?:,|%2C)\\s*"

    /** Dans un lien, du plus sûr au moins sûr : le point désigné avant le centre de la carte. */
    private val LINKS = listOf(
        Regex("!3d$NUMBER!4d$NUMBER"),
        Regex("""[?&]mlat=$NUMBER&mlon=$NUMBER"""),
        Regex("[?&](?:q|query|ll|sll|center|destination|daddr)=(?:loc:)?$NUMBER$COMMA$NUMBER"),
        // « geo:0,0?q=Tour Eiffel » ne désigne aucun point : c'est une recherche.
        Regex("^geo:(?!0(?:\\.0+)?,0(?:\\.0+)?\\?)$NUMBER,$NUMBER"),
        Regex("@$NUMBER,$NUMBER"),
        Regex("#(?:map=)?[\\d.]+/$NUMBER/$NUMBER"),
    )

    private val DECIMALS = listOf(
        Regex("""^$PRECISE\s*[,;\s]\s*$PRECISE$"""),
        // Avec des virgules décimales, le séparateur ne peut pas être une virgule seule.
        Regex("""^([+-]?\d{1,3},\d+)\s*(?:;|,\s|\s)\s*([+-]?\d{1,3},\d+)$"""),
    )

    private const val ANGLE = """([+-]?\d{1,3}(?:[.,]\d+)?)\s*(?:°|D)?\s*(?:(\d{1,2}(?:[.,]\d+)?)\s*'\s*)?(?:(\d{1,2}(?:[.,]\d+)?)\s*"\s*)?"""
    private val SIDE_AFTER = Regex("^$ANGLE([NS])\\s*[,;]?\\s*$ANGLE([EWO])$")
    private val SIDE_BEFORE = Regex("^([NS])\\s*$ANGLE[,;]?\\s*([EWO])\\s*$ANGLE$")
    private val DEGREES = Regex("^([+-]?\\d{1,3}(?:[.,]\\d+)?)\\s*°\\s*[,;]?\\s*([+-]?\\d{1,3}(?:[.,]\\d+)?)\\s*°$")

    /** Nul si [text] n'est pas clairement des coordonnées : « 12, 5 » peut être autre chose. */
    fun parse(text: String): Place? {
        val raw = text.trim().take(LONGEST)
        if ("://" in raw || raw.startsWith("geo:")) {
            return LINKS.firstNotNullOfOrNull { link -> link.find(raw)?.groupValues?.let { place(number(it[1]), number(it[2])) } }
        }
        val plain = raw.uppercase().removeSurrounding("(", ")").replace(Regex("[’′`´]"), "'").replace(Regex("[”″“]|''"), "\"").replace('º', '°').replace('−', '-')
            .replace(Regex("""\s+"""), " ").trim()
        (DECIMALS + DEGREES).forEach { form -> form.find(plain)?.groupValues?.let { return place(number(it[1]), number(it[2])) } }
        SIDE_AFTER.find(plain)?.groupValues?.let { return place(angle(it[1], it[2], it[3], it[4]), angle(it[5], it[6], it[7], it[8])) }
        SIDE_BEFORE.find(plain)?.groupValues?.let { return place(angle(it[2], it[3], it[4], it[1]), angle(it[6], it[7], it[8], it[5])) }
        return null
    }

    private fun number(text: String): Double? = text.replace(',', '.').toDoubleOrNull()

    private fun angle(degrees: String, minutes: String, seconds: String, side: String): Double? {
        val (whole, minute, second) = listOf(degrees, minutes.ifEmpty { "0" }, seconds.ifEmpty { "0" }).map { number(it) ?: return null }
        // Un signe et un côté à la fois ne veulent rien dire.
        if (whole < 0 || minute >= 60 || second >= 60) return null
        return (whole + minute / 60 + second / 3600) * if (side in "SWO") -1 else 1
    }

    private fun place(latitude: Double?, longitude: Double?): Place? = Place.of(latitude, longitude)
    private const val LONGEST = 2000
}
