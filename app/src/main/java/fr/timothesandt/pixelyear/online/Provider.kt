package fr.timothesandt.pixelyear.online

/** La façon de parler à un service : celle de Claude, ou celle d'OpenAI, que presque tous les autres acceptent. */
enum class WireFormat { CLAUDE, OPENAI }

/** Dollars par million de jetons, [read] pour ce qui est envoyé et [written] pour ce que l'IA écrit, réflexion comprise. */
/** [beyond] : combien de fois plus cher quand une demande dépasse [LONG] jetons lus. */
data class Price(val read: Double, val written: Double, val beyond: Double = 1.0) {
    /**
     * Une estimation : le service compte, pas l'app. [likely] et [most] : jetons que l'IA écrirait. [tries] : demandes au plus.
     * La seconde relit la première et sa réponse.
     */
    fun estimate(text: String, likely: Int = LIKELY_TOKENS, most: Int = OnlineFormat.MOST_TOKENS, tries: Int = 1): CostEstimate {
        val read = tokens(text)
        return CostEstimate(dollars(read, likely), (0 until tries).sumOf { dollars(read + most * it, most) })
    }

    fun dollars(read: Int, written: Int): Double = (read * this.read + written * this.written) / 1_000_000 * if (read > LONG) beyond else 1.0

    companion object {
        private const val LETTERS_PER_TOKEN = 3
        private const val LONG = 100_000

        /** Plutôt trop que pas assez : en français, un jeton fait trois à quatre lettres. */
        fun tokens(text: String): Int = text.length / LETTERS_PER_TOKEN

        /** Une quinzaine de stories, et autant de réflexion. */
        private const val LIKELY_TOKENS = 3_000
    }
}

data class CostEstimate(val likely: Double, val most: Double)

/** Ce qu'une demande a vraiment compté, d'après le service. [dollars] : nul si l'app ne connaît pas le prix. [atLeast] : le service peut compter plus qu'il ne le dit. [partial] : une des deux demandes est partie sans qu'il dise ce qu'elle a compté. [unread] : il dit avoir lu bien moins que le texte envoyé. */
data class Spent(val read: Int, val written: Int, val dollars: Double?, val atLeast: Boolean = false, val partial: Boolean = false, val unread: Boolean = false) {
    operator fun plus(other: Spent?): Spent =
        if (other == null) this else Spent(read + other.read, written + other.written, dollars?.let { mine -> other.dollars?.let { mine + it } }, atLeast || other.atLeast, partial || other.partial, unread || other.unread)
}

/** Un modèle que l'app connaît, avec son prix. [suggested] : proposé, le premier d'abord. Les autres ne servent qu'à leur prix. */
data class KnownPrice(val model: String, val price: Price, val suggested: Boolean = true)

/**
 * Les services que l'app sait relier. Les écrans sont tirés de cette table : en ajouter un demande une ligne ici, et ses
 * phrases dans `ui/ai/ProviderTexts.kt`.
 *
 * [schema] : il sait imposer la forme d'une réponse. Aux autres, elle est demandée dans le texte.
 * [title] : nul si la personne le nomme elle-même. [address] : nulle si elle la donne. [keyPage] : où créer une clé, ouverte
 * dans le navigateur.
 */
enum class Provider(
    val title: String?,
    val format: WireFormat,
    val address: String?,
    val needsKey: Boolean,
    val keyPage: String?,
    val known: List<KnownPrice> = emptyList(),
    val schema: Boolean = false,
) {
    // Au-delà de 100 000 jetons lus, Haiku coûte cinq fois plus.
    CLAUDE(
        "Claude", WireFormat.CLAUDE, "https://api.anthropic.com", needsKey = true, "https://platform.claude.com/keys/api-keys",
        listOf(
            KnownPrice("claude-opus-5-6", Price(4.0, 20.0)), KnownPrice("claude-sonnet-5-6", Price(2.0, 10.0)),
            KnownPrice("claude-haiku-5-5", Price(0.1, 0.5, beyond = 5.0)), KnownPrice("claude-fable-5-2", Price(8.0, 40.0)),
            KnownPrice("claude-opus-5-5", Price(4.0, 20.0), suggested = false), KnownPrice("claude-sonnet-5-5", Price(2.0, 10.0), suggested = false),
        ),
        schema = true,
    ),
    GEMINI(
        "Gemini", WireFormat.OPENAI, "https://generativelanguage.googleapis.com/v1beta/openai", needsKey = true, "https://aistudio.google.com/apikey",
        listOf(
            KnownPrice("gemini-3.8-flash", Price(1.5, 7.5)), KnownPrice("gemini-4-neon", Price(3.0, 15.0)),
            KnownPrice("gemini-4-carbon", Price(4.0, 20.0)), KnownPrice("gemini-helium", Price(1.5, 7.5)),
        ),
    ),
    OPENAI(
        "OpenAI", WireFormat.OPENAI, "https://api.openai.com/v1", needsKey = true, "https://platform.openai.com/api-keys",
        listOf(KnownPrice("gpt-6.2-sol", Price(2.0, 10.0)), KnownPrice("gpt-6.3-astra", Price(8.0, 40.0)), KnownPrice("gpt-6-luna", Price(0.1, 0.5))), schema = true,
    ),
    MISTRAL(
        "Mistral", WireFormat.OPENAI, "https://api.mistral.ai/v1", needsKey = true, "https://console.mistral.ai/api-keys",
        listOf(KnownPrice("mistral-large-latest", Price(0.7, 2.1)), KnownPrice("mistral-small-latest", Price(0.15, 0.6))), schema = true,
    ),

    /** Ses prix viennent avec sa liste. */
    OPENROUTER("OpenRouter", WireFormat.OPENAI, "https://openrouter.ai/api/v1", needsKey = true, "https://openrouter.ai/keys", schema = true),
    OLLAMA("Ollama", WireFormat.OPENAI, address = null, needsKey = false, keyPage = null),
    OTHER(title = null, WireFormat.OPENAI, address = null, needsKey = false, keyPage = null);

    val suggested: List<KnownPrice> get() = known.filter { it.suggested }

    fun priceOf(model: String): Price? = known.find { it.model == model }?.price

    companion object {
        /** Jour où les prix et les modèles de cette table ont été lus chez chaque service. */
        const val PRICES_READ_ON = "2027-01-01"
    }
}
