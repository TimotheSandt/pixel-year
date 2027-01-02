package fr.timothesandt.pixelyear.domain

/** Un tag et sa note dans un classement. Deux notes ne se comparent que dans le même classement. */
data class TagScore(val name: String, val score: Double)

/** Un tag trouvé pour un texte ou une photo. [sure] : assez sûr pour être posé sans demander ; sinon, il est proposé. */
data class TagFound(val name: String, val sure: Boolean, val evidence: Set<String> = emptySet())

/**
 * Ce qu'un passage de « Créer tous les tags » pose ou propose. Les seuils viennent de la mesure du 1er janvier 2027
 * (`essai-tags-tout/`, hors du dépôt), pas d'une impression : les chiffres sont dans `STATUS.md`.
 */
object TagJudge {
    /**
     * Une photo reçoit son premier tag s'il a cette note et cette avance sur le deuxième. Une note seule, même réglée tag par
     * tag, se trompait plus : les notes de deux tags ne se comparent pas.
     */
    private const val PHOTO_SURE = 0.62
    private const val PHOTO_LEAD = 0.05
    private const val PHOTO_MAYBE = 0.64

    /** Pour un texte, l'IA seule est juste 89 fois sur 100 : sous les 90 demandés, elle ne fait que proposer. */
    private const val TEXT_MAYBE = 2.3

    /** Le même sens sous deux noms : celui des mots-clés et celui du modèle. */
    private val SAME = listOf("Animaux" to "animal", "Achats" to "courses", "Repos" to "sommeil")

    /**
     * [words] : trouvés dans [text] par mots-clés, posés s'ils sont clairs. [scores] : notes de l'IA, vides sans elle ; elle ne
     * propose que son premier tag. [known] : tags de la personne.
     */
    fun text(text: String, words: List<TagSuggestion>, scores: List<TagScore>, known: List<String>): List<TagFound> {
        val found = words.map { TagFound(shown(it.name, known), sure = it.clear, evidence = it.evidence) }
        val guessed = scores.take(1).filter { it.score >= TEXT_MAYBE && KeywordTags.isPlain(text) }.map { TagFound(shown(it.name, known), sure = false) }
        return (found + guessed).distinctBy { TagRules.key(it.name) }
    }

    /** [scores] : du plus au moins probable. Le seuil a été mesuré pour les tags de base ; un tag que seule la personne connaît est proposé. */
    fun photo(scores: List<TagScore>, known: List<String>, base: Collection<String>): List<TagFound> {
        val lead = (scores.getOrNull(0)?.score ?: return emptyList()) - (scores.getOrNull(1)?.score ?: 0.0)
        val found = scores.take(2).mapIndexedNotNull { rank, tag ->
            val sure = rank == 0 && tag.score >= PHOTO_SURE && lead >= PHOTO_LEAD && tag.name in base
            if (sure || tag.score >= PHOTO_MAYBE) TagFound(shown(tag.name, known), sure) else null
        }.distinctBy { TagRules.key(it.name) }
        // « Mer et plage » est à la personne : pas la peine de lui proposer « Plage » en plus.
        val theirs = known.map(TagRules::key).toSet()
        return if (found.any { !it.sure && TagRules.key(it.name) in theirs }) found.filter { it.sure || TagRules.key(it.name) in theirs } else found
    }

    /** Le nom que la personne lui donne déjà, d'un côté ou de l'autre ; sinon celui des mots-clés. */
    private fun shown(name: String, known: List<String>): String {
        val key = TagRules.key(name)
        val names = SAME.firstOrNull { (words, model) -> key == TagRules.key(words) || key == TagRules.key(model) }?.toList() ?: listOf(name)
        return names.firstNotNullOfOrNull { same -> known.find { TagRules.key(it) == TagRules.key(same) } } ?: names.first().replaceFirstChar(Char::uppercase)
    }
}
