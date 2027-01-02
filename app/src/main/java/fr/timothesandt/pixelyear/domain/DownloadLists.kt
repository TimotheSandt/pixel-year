package fr.timothesandt.pixelyear.domain

import java.util.Locale

/** Une carte détaillée que l'app sait prendre. [parent] : le pays ou le continent, pour distinguer deux mêmes noms. */
data class DetailedMap(val id: String, val name: String, val parent: String, val address: String, val bytes: Long, private val englishName: String) {
    private val searched = listOf(name, englishName, parent).map(TagRules::key)

    fun matches(words: String): Boolean = TagRules.key(words).let { wanted -> searched.any { it.startsWith(wanted) || " $wanted" in it || "-$wanted" in it } }

    companion object {
        const val PREFIX = "carte:"
        private const val SITE = "https://download.geofabrik.de/"

        /** Une ligne : chemin, taille en octets, pays (code ISO, ou rien), nom anglais, puis pays ou nom du parent. */
        fun of(line: String): DetailedMap? {
            val (path, bytes, country, name, parent) = line.split('\t').takeIf { it.size == 5 } ?: return null
            val address = "$SITE$path-shortbread-1.0.mbtiles"
            if (!DownloadRules.isAllowed(address)) return null
            return DetailedMap(PREFIX + path, countryName(country) ?: name, countryName(parent) ?: parent, address, bytes.toLongOrNull() ?: return null, name)
        }

        /** En français. Nul si [code] n'est pas un code de pays. */
        private fun countryName(code: String): String? = code.takeIf { it.length == 2 && it.all(Char::isUpperCase) }
            ?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.FRENCH) }?.takeIf { it.isNotBlank() && it != code }
    }
}

/** Les adresses d'un département français. */
data class DepartmentFile(val code: String, val name: String, val bytes: Long) {
    val id: String get() = PREFIX + code
    val address: String get() = "https://adresse.data.gouv.fr/data/ban/adresses/latest/csv/adresses-$code.csv.gz"

    fun matches(words: String): Boolean = TagRules.key(words).let { code.lowercase().startsWith(it) || TagRules.key(name).contains(it) }

    companion object {
        const val PREFIX = "adresses:"

        /** Une ligne : code, taille en octets, nom. */
        fun of(line: String): DepartmentFile? {
            val (code, bytes, name) = line.split('\t').takeIf { it.size == 3 } ?: return null
            return DepartmentFile(code, name, bytes.toLongOrNull() ?: return null)
        }
    }
}
