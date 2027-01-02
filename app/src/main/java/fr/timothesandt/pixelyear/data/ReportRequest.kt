package fr.timothesandt.pixelyear.data

/** Ce que la personne accepte de confier à une IA. Les photos n'en font jamais partie. */
enum class ReportPart {
    /** Moyennes, mois et catégories, avec le nom des catégories. */
    FIGURES,
    TAGS,

    /** Tout ce qu'elle a écrit cette année-là, en entier : journées, moments et périodes. Elle peut en retirer un par un. */
    TEXTS,

    /** Le nom des villes, jamais une adresse, un point ou un nom donné à un endroit. */
    CITIES;

    companion object {
        /** Coché au départ, sauf les lieux : une IA qui ne lit pas les textes n'a que des chiffres à raconter (demande de Timothe). */
        val DEFAULT = setOf(FIGURES, TAGS, TEXTS)
    }
}
