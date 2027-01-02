package fr.timothesandt.pixelyear.domain

/** D'où un fichier peut venir, et la place qu'il lui faut. */
object DownloadRules {
    /**
     * Les seuls sites où l'app prend un fichier, quand la personne touche « Télécharger ». `huggingface.co` renvoie ensuite vers
     * son propre hébergeur : Android suit ce renvoi, et l'empreinte du fichier dit s'il est le bon.
     */
    val SITES = setOf("huggingface.co", "download.geofabrik.de", "adresse.data.gouv.fr")

    /** Une adresse chiffrée d'un de ces sites, sans rien d'autre : ni identifiant, ni question, ni autre porte. */
    fun isAllowed(address: String): Boolean {
        val site = SITES.find { address.startsWith("https://$it/") } ?: return false
        val path = address.removePrefix("https://$site/").removeSuffix("?download=true")
        return path.isNotEmpty() && ".." !in path && path.all { it.isLetterOrDigit() && it.code < 128 || it in "/-_." }
    }

    /** Un fichier se déplace par morceaux : il n'existe jamais deux fois en entier. */
    const val PIECE = 32L shl 20

    /** Ce que le téléphone garde libre en plus. */
    const val MARGIN = 200_000_000L

    /** Place à avoir pour un fichier de [bytes], qui en prendra [working] de plus une fois en service. */
    fun room(bytes: Long, working: Long = 0): Long = bytes + maxOf(PIECE, working) + MARGIN
}
