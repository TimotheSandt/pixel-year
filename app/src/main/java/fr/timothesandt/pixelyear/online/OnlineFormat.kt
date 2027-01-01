package fr.timothesandt.pixelyear.online

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

enum class OnlineService { CLAUDE, COMPATIBLE }

/** À qui le texte part. [address] : sans barre à la fin, toujours en HTTPS. */
data class OnlineTarget(val service: OnlineService, val address: String, val model: String) {
    val host: String get() = URI(address).host

    /** La machine et sa porte : la même clé ne sert pas à deux services d'un même ordinateur. */
    val server: String get() = URI(address).let { "${it.host.lowercase()}:${if (it.port < 0) HTTPS else it.port}" }
    val url: URL get() = URI(address + if (service == OnlineService.CLAUDE) "/v1/messages" else "/chat/completions").toURL()

    private companion object {
        const val HTTPS = 443
    }
}

/** Pourquoi il n'y a pas de rapport. Jamais le message du service : certains y recopient une partie de la clé. */
enum class OnlineFailure { NO_KEY, VAULT, KEY_REFUSED, NO_CREDIT, TOO_MANY, UNKNOWN_MODEL, TOO_LONG, REJECTED, SERVICE_DOWN, NO_NETWORK, TIMEOUT, NOT_SECURE, INTERRUPTED, CUT, DECLINED, UNREADABLE }

sealed interface OnlineAnswer {
    data class Text(val text: String) : OnlineAnswer

    /** [status] : le code HTTP du service, s'il a répondu. */
    data class Failed(val why: OnlineFailure, val status: Int? = null) : OnlineAnswer
}

/** Ce qui s'écrit et se lit : l'API Messages de Claude, et le format d'OpenAI, que beaucoup d'autres services acceptent. */
object OnlineFormat {
    const val CLAUDE_ADDRESS = "https://api.anthropic.com"

    /** Lu dans la documentation d'Anthropic le 1er janvier 2027. */
    const val CLAUDE_MODEL = "claude-opus-5-6"
    const val CLAUDE_CHEAPER = "claude-sonnet-5-6"
    private const val CLAUDE_VERSION = "2026-10-21"
    private const val OPENAI_HOST = "api.openai.com"

    /** Ce que le service peut écrire au plus, réflexion comprise. Un rapport de 300 mots en demande bien moins. */
    const val MOST_TOKENS = 16_000

    /** L'adresse de base, ou nul si elle ne convient pas. « /chat/completions », souvent copié avec, est enlevé. */
    fun address(typed: String): String? {
        val uri = try {
            URI(typed.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/'))
        } catch (_: URISyntaxException) {
            return null
        }
        val fits = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() && uri.userInfo == null && uri.query == null && uri.fragment == null
        return if (fits) uri.toString() else null
    }

    /** Une clé va dans un en-tête : ni espace, ni retour à la ligne, ni lettre accentuée. */
    fun isKey(key: String): Boolean = key.length in 1..1_000 && key.all { it in '!'..'~' }

    fun headers(target: OnlineTarget, key: String?): Map<String, String> = buildMap {
        put("Content-Type", "application/json; charset=utf-8")
        put("Accept", "application/json")
        // Sans cela, Android annonce le modèle du téléphone.
        put("User-Agent", "PixelYear")
        when (target.service) {
            OnlineService.CLAUDE -> {
                put("anthropic-version", CLAUDE_VERSION)
                key?.let { put("x-api-key", it) }
            }
            OnlineService.COMPATIBLE -> key?.let { put("Authorization", "Bearer $it") }
        }
    }

    /** [text] est tout ce qui part, avec le nom du modèle : aucune consigne cachée. */
    fun body(target: OnlineTarget, text: String): String = JSONObject()
        .put("model", target.model)
        .put(if (target.service == OnlineService.COMPATIBLE && target.host == OPENAI_HOST) "max_completion_tokens" else "max_tokens", MOST_TOKENS)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text)))
        .toString()

    fun read(target: OnlineTarget, status: Int, body: String): OnlineAnswer {
        if (status !in 200..299) return OnlineAnswer.Failed(failure(status, body), status)
        return try {
            val answer = JSONObject(body)
            if (target.service == OnlineService.CLAUDE) claude(answer) else compatible(answer)
        } catch (_: JSONException) {
            OnlineAnswer.Failed(OnlineFailure.UNREADABLE, status)
        }
    }

    private fun claude(answer: JSONObject): OnlineAnswer {
        val blocks = answer.getJSONArray("content")
        val text = (0 until blocks.length()).map(blocks::getJSONObject).filter { it.optString("type") == "text" }.joinToString("") { it.getString("text") }
        return when (answer.optString("stop_reason")) {
            "end_turn", "stop_sequence" -> finished(text)
            "max_tokens", "model_context_window_exceeded" -> OnlineAnswer.Failed(OnlineFailure.CUT)
            "refusal" -> OnlineAnswer.Failed(OnlineFailure.DECLINED)
            else -> OnlineAnswer.Failed(OnlineFailure.UNREADABLE)
        }
    }

    private fun compatible(answer: JSONObject): OnlineAnswer {
        val choice = answer.getJSONArray("choices").getJSONObject(0)
        val message = choice.getJSONObject("message")
        return when (choice.optString("finish_reason")) {
            "length" -> OnlineAnswer.Failed(OnlineFailure.CUT)
            "content_filter" -> OnlineAnswer.Failed(OnlineFailure.DECLINED)
            "stop" -> if (message.isNull("content")) OnlineAnswer.Failed(OnlineFailure.DECLINED) else finished(message.getString("content"))
            else -> OnlineAnswer.Failed(OnlineFailure.UNREADABLE)
        }
    }

    private fun finished(text: String) = if (text.isBlank()) OnlineAnswer.Failed(OnlineFailure.UNREADABLE) else OnlineAnswer.Text(text.trim())

    private fun failure(status: Int, body: String): OnlineFailure = when (status) {
        401, 403 -> OnlineFailure.KEY_REFUSED
        402 -> OnlineFailure.NO_CREDIT
        404 -> OnlineFailure.UNKNOWN_MODEL
        408, 504 -> OnlineFailure.TIMEOUT
        413 -> OnlineFailure.TOO_LONG
        // OpenAI répond aussi 429 quand le crédit est épuisé, et ne le dit que dans ce code.
        429 -> if (errorCode(body) == "insufficient_quota") OnlineFailure.NO_CREDIT else OnlineFailure.TOO_MANY
        in 500..599 -> OnlineFailure.SERVICE_DOWN
        else -> OnlineFailure.REJECTED
    }

    private fun errorCode(body: String): String? = try {
        JSONObject(body).optJSONObject("error")?.optString("code")
    } catch (_: JSONException) {
        null
    }
}

/** Ce qu'un envoi coûterait, en dollars. Une estimation : le service compte, pas l'app. */
data class OnlineCost(val likely: Double, val most: Double) {
    companion object {
        /** Dollars par million de jetons, lus et écrits, le 1er janvier 2027. */
        private val PRICES = mapOf(
            "claude-opus-5-6" to (4.0 to 20.0), "claude-opus-5-5" to (4.0 to 20.0),
            "claude-sonnet-5-6" to (2.0 to 10.0), "claude-sonnet-5-5" to (2.0 to 10.0),
            "claude-haiku-5-5" to (0.1 to 0.5),
        )
        private const val LETTERS_PER_TOKEN = 3

        /** Environ 300 mots, et autant de réflexion. */
        private const val LIKELY_TOKENS = 1_500

        /** Nul si l'app ne connaît pas les prix de ce modèle. */
        fun of(target: OnlineTarget, text: String): OnlineCost? {
            val (read, written) = PRICES[target.model]?.takeIf { target.service == OnlineService.CLAUDE } ?: return null
            fun dollars(tokens: Int) = (text.length / LETTERS_PER_TOKEN * read + tokens * written) / 1_000_000
            return OnlineCost(dollars(LIKELY_TOKENS), dollars(OnlineFormat.MOST_TOKENS))
        }
    }
}
