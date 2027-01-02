package fr.timothesandt.pixelyear.domain

import java.text.Normalizer

object TagRules {
    const val MAX_LENGTH = 30

    /** Le nom tel qu'on le garde. Vide, il n'est pas utilisable. */
    fun clean(name: String): String = name.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH).trim()

    /** Deux noms de même clé sont le même tag : ni les majuscules ni les accents ne comptent. */
    fun key(name: String): String = fold(clean(name))
}

/** En minuscules et sans accents. */
internal fun fold(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .replace("œ", "oe")
    .replace("æ", "ae")

/** Un tag à proposer. [evidence] : ce qui l'a fait trouver, pour savoir si un refus vaut encore. */
data class TagSuggestion(
    val name: String,
    val evidence: Set<String>,
    /** Rien ne laisse penser à un autre sens, à un souhait ou à un projet. Ne change rien pour qui choisit lui-même. */
    val clear: Boolean = true,
)

/** La personne n'a pas voulu du tag [key], trouvé grâce à [evidence]. */
data class TagRefusal(val key: String, val evidence: String)

/** Ce qu'on sait d'une journée ou d'une période pour lui trouver des tags. */
data class TagInput(
    val text: String,
    /** Les tags qui existent déjà, tels que la personne les a écrits. */
    val known: List<String>,
)

/** D'où viennent les propositions. Ne décide jamais : la personne choisit ce qui est ajouté. */
fun interface TagSource {
    suspend fun suggest(input: TagInput): List<TagSuggestion>
}

/**
 * Les propositions à montrer : ni les tags déjà mis, ni ceux refusés. Un refus tient tant que rien de nouveau
 * ne parle du même tag.
 */
fun List<TagSuggestion>.visible(tags: Collection<String>, refusals: Set<TagRefusal>): List<TagSuggestion> {
    val present = tags.map(TagRules::key).toSet()
    return filter { suggestion ->
        val key = TagRules.key(suggestion.name)
        key !in present && suggestion.evidence.any { TagRefusal(key, it) !in refusals }
    }
}

fun TagSuggestion.refused(): Set<TagRefusal> = evidence.map { TagRefusal(TagRules.key(name), it) }.toSet()
