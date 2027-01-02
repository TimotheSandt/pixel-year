package fr.timothesandt.pixelyear.data

/** Ce que la personne accepte de confier à une IA. Les photos n'en font jamais partie. */
enum class ReportPart {
    /** Moyennes, mois et catégories, avec le nom des catégories. */
    FIGURES,
    TAGS,

    /** Ses propres textes : ceux des moments marquants, de la meilleure journée et de la plus dure. */
    TEXTS,

    /** Le nom des villes, jamais une adresse, un point ou un nom donné à un endroit. */
    CITIES;

    companion object {
        /** Coché au départ : rien d'écrit par la personne, et aucun lieu. */
        val DEFAULT = setOf(FIGURES)
    }
}
