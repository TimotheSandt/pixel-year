package fr.timothesandt.pixelyear.online

import fr.timothesandt.pixelyear.report.AiFailure
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLEncoder

/** À qui la demande part. [address] : sans barre à la fin, toujours en HTTPS. */
data class OnlineTarget(val provider: Provider, val address: String, val model: String) {
    val host: String get() = URI(address).host

    /** La machine et sa porte : la même clé ne sert pas à deux services d'un même ordinateur. */
    val server: String get() = URI(address).let { "${it.host.lowercase()}:${if (it.port < 0) HTTPS else it.port}" }
    private val isClaude get() = provider.format == WireFormat.CLAUDE
    val url: URL get() = URI(address + if (isClaude) "/v1/messages" else "/chat/completions").toURL()

    /** La liste des modèles. Celle de Claude se lit par pages : [after] est le dernier déjà lu. */
    fun listUrl(after: String? = null): URL {
        val page = if (isClaude) "/v1/models?limit=1000" + after?.let { "&after_id=" + URLEncoder.encode(it, "UTF-8") }.orEmpty() else "/models"
        return URI(address + page).toURL()
    }

    private companion object {
        const val HTTPS = 443
    }
}

/** Ce que le service dit avoir compté, en jetons. [dollars] : seulement s'il donne lui-même le coût. [atLeast] : voir [Spent]. */
data class Usage(val read: Int, val written: Int, val dollars: Double? = null, val atLeast: Boolean = false) {
    fun spent(price: Price?) = Spent(read, written, dollars ?: price?.dollars(read, written), atLeast)
}

sealed interface OnlineAnswer {
    val usage: Usage?

    data class Text(val text: String, override val usage: Usage? = null) : OnlineAnswer

    /** [status] : le code HTTP du service, s'il a répondu. */
    data class Failed(val why: AiFailure, val status: Int? = null, override val usage: Usage? = null) : OnlineAnswer
}

/** Un modèle dans la liste d'un service. */
data class ListedModel(val id: String, val name: String, val price: Price? = null)

/** [next] : à demander ensuite, ou nul si tout est là. */
data class ModelPage(val models: List<ListedModel>, val next: String?)

/** Ce qui s'écrit et se lit : l'API Messages de Claude, et le format d'OpenAI, que beaucoup d'autres services acceptent. */
object OnlineFormat {
    private const val CLAUDE_VERSION = "2026-10-21"
    private const val OPENAI_HOST = "api.openai.com"
    private const val GEMINI_PREFIX = "models/"

    /** La demande de « Tester » : rien de la personne. */
    const val TEST_TEXT = "Réponds seulement : prêt."

    /** Une IA qui réfléchit en dépense quelques centaines avant le premier mot. */
    const val TEST_TOKENS = 1_000

    /** Ce que le service peut écrire au plus, réflexion comprise. Un rapport de 300 mots en demande bien moins. */
    const val MOST_TOKENS = 16_000

    /**
     * L'adresse de base, ou nul si elle ne convient pas. « /chat/completions », souvent copié avec, est enlevé. Ollama répond
     * sous « /v1 », que sa propre documentation ne montre pas toujours.
     */
    fun address(typed: String, provider: Provider = Provider.OTHER): String? {
        val uri = try {
            URI(typed.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/'))
        } catch (_: URISyntaxException) {
            return null
        }
        val fits = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() && uri.userInfo == null && uri.query == null && uri.fragment == null
        return if (!fits) null else if (provider == Provider.OLLAMA && uri.path.isNullOrEmpty()) "$uri/v1" else uri.toString()
    }

    /** Une clé va dans un en-tête : ni espace, ni retour à la ligne, ni lettre accentuée. */
    fun isKey(key: String): Boolean = key.length in 1..1_000 && key.all { it in '!'..'~' }

    /** [sends] : la demande a un contenu. */
    fun headers(target: OnlineTarget, key: String?, sends: Boolean = true): Map<String, String> = buildMap {
        if (sends) put("Content-Type", "application/json; charset=utf-8")
        put("Accept", "application/json")
        // Sans cela, Android annonce le modèle du téléphone.
        put("User-Agent", "PixelYear")
        when (target.provider.format) {
            WireFormat.CLAUDE -> {
                put("anthropic-version", CLAUDE_VERSION)
                key?.let { put("x-api-key", it) }
            }
            WireFormat.OPENAI -> key?.let { put("Authorization", "Bearer $it") }
        }
    }

    fun body(target: OnlineTarget, text: String, most: Int = MOST_TOKENS, schema: String? = null): String = body(target, listOf(text), most, schema)

    /**
     * [turns] : ce que dit la personne, puis l'IA, tour à tour. C'est tout ce qui part, avec le nom du modèle : aucune consigne
     * cachée. [schema] : la forme de la réponse, toujours la même, sans rien de la personne.
     */
    fun body(target: OnlineTarget, turns: List<String>, most: Int = MOST_TOKENS, schema: String? = null): String = JSONObject()
        .put("model", target.model)
        .put(if (target.host == OPENAI_HOST) "max_completion_tokens" else "max_tokens", most)
        .put("messages", JSONArray(turns.mapIndexed { i, said -> JSONObject().put("role", if (i % 2 == 0) "user" else "assistant").put("content", said) }))
        .apply {
            if (schema == null) return@apply
            when (target.provider.format) {
                WireFormat.CLAUDE -> put("output_config", JSONObject().put("format", JSONObject().put("type", "json_schema").put("schema", JSONObject(schema))))
                WireFormat.OPENAI -> put(
                    "response_format",
                    JSONObject().put("type", "json_schema").put("json_schema", JSONObject().put("name", "recap").put("strict", true).put("schema", JSONObject(schema))),
                )
            }
        }
        .toString()

    /** [schema] : la demande imposait une forme. */
    fun read(target: OnlineTarget, status: Int, body: String, schema: Boolean = false): OnlineAnswer {
        if (status !in 200..299) return OnlineAnswer.Failed(if (schema && refusesSchema(status, body)) AiFailure.NO_SCHEMA else failure(status, body), status)
        return try {
            val answer = JSONObject(body)
            if (target.provider.format == WireFormat.CLAUDE) claude(answer) else compatible(answer, target.provider)
        } catch (_: JSONException) {
            OnlineAnswer.Failed(AiFailure.UNREADABLE, status)
        }
    }

    private fun claude(answer: JSONObject): OnlineAnswer {
        val usage = answer.optJSONObject("usage")?.usage("input_tokens", "output_tokens")
        return when (answer.optString("stop_reason")) {
            "end_turn", "stop_sequence" -> finished(answer.getJSONArray("content").written(), usage)
            "max_tokens", "model_context_window_exceeded" -> OnlineAnswer.Failed(AiFailure.CUT, usage = usage)
            "refusal" -> OnlineAnswer.Failed(AiFailure.DECLINED, usage = usage)
            // Comptée, mais sa réponse ne suit pas la forme imposée et peut s'arrêter n'importe où.
            "schema_enforcement_failed" -> OnlineAnswer.Failed(AiFailure.UNUSABLE, usage = usage)
            else -> OnlineAnswer.Failed(AiFailure.UNREADABLE, usage = usage)
        }
    }

    private fun compatible(answer: JSONObject, provider: Provider): OnlineAnswer {
        val usage = answer.optJSONObject("usage")?.let { sent ->
            // Seul OpenRouter donne un coût, en crédits d'un dollar. Ailleurs, l'unité de ce champ serait inconnue.
            sent.usage("prompt_tokens", "completion_tokens")?.copy(dollars = sent.optDouble("cost").takeIf { provider == Provider.OPENROUTER && it >= 0 && it.isFinite() })
                ?.let { if (provider == Provider.GEMINI) it.withThinking(sent.optInt("total_tokens")) else it }
        }
        val choice = answer.getJSONArray("choices").getJSONObject(0)
        return when (choice.optString("finish_reason")) {
            "length", "model_length" -> OnlineAnswer.Failed(AiFailure.CUT, usage = usage)
            "content_filter" -> OnlineAnswer.Failed(AiFailure.DECLINED, usage = usage)
            "stop" -> when (val content = choice.getJSONObject("message").opt("content")) {
                null, JSONObject.NULL -> OnlineAnswer.Failed(AiFailure.DECLINED, usage = usage)
                // Mistral sépare ainsi la réflexion de la réponse.
                is JSONArray -> finished(content.written(), usage)
                is String -> finished(content, usage)
                else -> OnlineAnswer.Failed(AiFailure.UNREADABLE, usage = usage)
            }
            else -> OnlineAnswer.Failed(AiFailure.UNREADABLE, usage = usage)
        }
    }

    /**
     * Google facture la réflexion, mais sa documentation ne dit pas si ce format la met dans « completion_tokens » (lu le 1er
     * janvier 2027). L'écart avec le total la montre, s'il y en a un. Dans tous les cas, ce n'est qu'un minimum.
     */
    private fun Usage.withThinking(total: Int) = copy(written = maxOf(written, total - read), atLeast = true)

    /** Les morceaux de texte, sans la réflexion. */
    private fun JSONArray.written(): String = objects().filter { it.optString("type") == "text" }.joinToString("") { it.getString("text") }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

    private fun JSONObject.usage(read: String, written: String): Usage? {
        val counts = optInt(read, -1) to optInt(written, -1)
        return if (counts.first < 0 || counts.second < 0) null else Usage(counts.first, counts.second)
    }

    private fun finished(text: String, usage: Usage?) = if (text.isBlank()) OnlineAnswer.Failed(AiFailure.UNREADABLE, usage = usage) else OnlineAnswer.Text(text.trim(), usage)

    /** Nul si ce n'est pas une liste. Ce qui ne sait pas écrire de texte en est retiré, quand cela se voit. */
    fun models(target: OnlineTarget, body: String): ModelPage? = try {
        val answer = JSONObject(body)
        val models = answer.getJSONArray("data").objects().filter { it.canWrite() }.mapNotNull { model ->
            val id = model.optString("id").removePrefix(GEMINI_PREFIX).takeIf(::isModel) ?: return@mapNotNull null
            val name = listOf("display_name", "name").firstNotNullOfOrNull { field -> (model.opt(field) as? String)?.takeIf { it.isNotBlank() } }
            ListedModel(id, name?.removePrefix(GEMINI_PREFIX)?.take(LONGEST_MODEL) ?: id, if (target.provider == Provider.OPENROUTER) model.price() else null)
        }.distinctBy { it.id }
        ModelPage(models, answer.optString("last_id").takeIf { answer.optBoolean("has_more") && it.isNotEmpty() })
    } catch (_: JSONException) {
        null
    }

    fun isModel(id: String): Boolean = id.length in 1..LONGEST_MODEL && id.none { it.isWhitespace() || it.isISOControl() }

    private fun JSONObject.canWrite(): Boolean {
        val outputs = optJSONObject("architecture")?.optJSONArray("output_modalities")
        if (outputs != null && (0 until outputs.length()).none { outputs.optString(it) == "text" }) return false
        if (optJSONObject("capabilities")?.optBoolean("completion_chat", true) == false) return false
        return NOT_WRITERS.none { it in optString("id").lowercase() }
    }

    /** OpenRouter écrit des dollars par jeton, en texte. Moins un : le prix dépend du modèle qu'il choisira. */
    private fun JSONObject.price(): Price? {
        val pricing = optJSONObject("pricing") ?: return null
        fun perMillion(field: String) = (pricing.opt(field) as? String)?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }?.movePointRight(6)?.toDouble()
        return Price(perMillion("prompt") ?: return null, perMillion("completion") ?: return null)
    }

    fun listFailure(status: Int, body: String): AiFailure = if (status == 404 || status == 405) AiFailure.NO_LIST else failure(status, body)

    private const val LONGEST_MODEL = 200
    private val NOT_WRITERS = listOf("embed", "whisper", "transcribe", "tts", "dall-e", "image", "moderation", "realtime", "audio", "sora", "veo-", "-ocr")

    /** Chaque service le dit à sa façon, toujours en nommant ce qu'il refuse. Ce message n'est que cherché, jamais montré. */
    private fun refusesSchema(status: Int, body: String): Boolean = status in setOf(400, 404, 422) && SCHEMA_WORDS.any { it in body.lowercase() }

    private val SCHEMA_WORDS = listOf("response_format", "output_config", "output_format", "schema", "structured output", "structured_output", "requested parameters")

    private val LONG_WORDS = listOf("context_length", "context length", "context window", "too long", "too many tokens", "maximum context", "input token count")

    private fun failure(status: Int, body: String): AiFailure = when (status) {
        401, 403 -> AiFailure.KEY_REFUSED
        402 -> AiFailure.NO_CREDIT
        404 -> AiFailure.UNKNOWN_MODEL
        408, 504 -> AiFailure.TIMEOUT
        413 -> AiFailure.TOO_LONG
        // Ces services disent qu'un texte dépasse ce que le modèle peut lire par un refus ordinaire.
        400, 422 -> if (LONG_WORDS.any { it in body.lowercase() }) AiFailure.TOO_LONG else AiFailure.REJECTED
        // OpenAI répond aussi 429 quand le crédit est épuisé, et ne le dit que dans ce code.
        429 -> if (errorCode(body) == "insufficient_quota") AiFailure.NO_CREDIT else AiFailure.TOO_MANY
        in 500..599 -> AiFailure.SERVICE_DOWN
        else -> AiFailure.REJECTED
    }

    private fun errorCode(body: String): String? = try {
        JSONObject(body).optJSONObject("error")?.optString("code")
    } catch (_: JSONException) {
        null
    }
}
