package fr.timothesandt.pixelyear.online

import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.report.AiFailure
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OnlineFormatTest {
    private val claude = OnlineTarget(Provider.CLAUDE, "https://api.anthropic.com", "claude-opus-5-6")
    private val other = OnlineTarget(Provider.OTHER, "https://ia.test/v1", "petit")

    private fun at(provider: Provider) = OnlineTarget(provider, checkNotNull(provider.address), "m")
    private fun failed(why: AiFailure, status: Int? = null) = OnlineAnswer.Failed(why, status)
    private fun JSONObject.fields() = keys().asSequence().toSet()

    @Test
    fun `seule une adresse chiffree et simple est acceptee`() {
        assertEquals("https://api.openai.com/v1", OnlineFormat.address(" https://api.openai.com/v1/ "))
        assertEquals("https://api.openai.com/v1", OnlineFormat.address("https://api.openai.com/v1/chat/completions"))
        assertEquals("https://pc.maison:8443", OnlineFormat.address("https://pc.maison:8443"))
        listOf("http://192.168.1.2:11434/v1", "api.openai.com", "", "https://", "https://moi:secret@ia.test", "https://ia.test/?cle=1", "ftp://ia.test", "https://ia .test", "file:///etc")
            .forEach { assertNull(it, OnlineFormat.address(it)) }
    }

    @Test
    fun `une cle ne peut pas ajouter un en-tete`() {
        assertTrue(OnlineFormat.isKey("sk-ant-abc_123"))
        listOf("", "a b", "a\nX-Autre: 1", "é", "a".repeat(1_001)).forEach { assertFalse(it, OnlineFormat.isKey(it)) }
    }

    @Test
    fun `la demande ne contient que le modele, la limite et le texte montre`() {
        val text = "MES CHIFFRES « à garder »\n\"guillemets\""
        for ((target, limit) in listOf(claude to "max_tokens", other to "max_tokens", at(Provider.OPENAI) to "max_completion_tokens", at(Provider.GEMINI) to "max_tokens", at(Provider.MISTRAL) to "max_tokens", at(Provider.OPENROUTER) to "max_tokens")) {
            val body = JSONObject(OnlineFormat.body(target, text))
            assertEquals(setOf("model", limit, "messages"), body.fields())
            val messages = body.getJSONArray("messages")
            assertEquals(1, messages.length())
            assertEquals("user" to text, messages.getJSONObject(0).let { it.getString("role") to it.getString("content") })
        }
        assertEquals("https://api.anthropic.com/v1/messages", claude.url.toString())
        assertEquals("https://ia.test/v1/chat/completions", other.url.toString())
        assertEquals("cle", OnlineFormat.headers(claude, "cle")["x-api-key"])
        assertEquals("Bearer cle", OnlineFormat.headers(other, "cle")["Authorization"])
        assertFalse("Authorization" in OnlineFormat.headers(other, null))
    }

    @Test
    fun `claude - texte, coupe, refus`() {
        fun read(reason: String, content: String = """[{"type":"thinking","thinking":""},{"type":"text","text":" Ton année. "}]""") =
            OnlineFormat.read(claude, 200, """{"content":$content,"stop_reason":"$reason","inconnu":1}""")
        assertEquals(OnlineAnswer.Text("Ton année."), read("end_turn"))
        assertEquals(failed(AiFailure.CUT), read("max_tokens"))
        assertEquals("un refus arrive avec un code 200", failed(AiFailure.DECLINED), read("refusal", "[]"))
        assertEquals(failed(AiFailure.UNREADABLE), read("end_turn", "[]"))
        assertEquals(failed(AiFailure.UNREADABLE), read("tool_use"))
        assertEquals(failed(AiFailure.UNREADABLE, 200), OnlineFormat.read(claude, 200, "<html>"))
    }

    @Test
    fun `format d'OpenAI - texte, coupe, refus`() {
        fun read(reason: String, content: String = "\" Ton année. \"") =
            OnlineFormat.read(other, 200, """{"choices":[{"finish_reason":"$reason","message":{"role":"assistant","content":$content}}]}""")
        assertEquals(OnlineAnswer.Text("Ton année."), read("stop"))
        assertEquals(failed(AiFailure.CUT), read("length"))
        assertEquals(failed(AiFailure.DECLINED), read("content_filter"))
        assertEquals(failed(AiFailure.DECLINED), read("stop", "null"))
        assertEquals(failed(AiFailure.UNREADABLE, 200), OnlineFormat.read(other, 200, """{"choices":[]}"""))
    }

    @Test
    fun `chaque code a sa raison`() {
        mapOf(
            400 to AiFailure.REJECTED, 401 to AiFailure.KEY_REFUSED, 402 to AiFailure.NO_CREDIT, 403 to AiFailure.KEY_REFUSED,
            404 to AiFailure.UNKNOWN_MODEL, 413 to AiFailure.TOO_LONG, 429 to AiFailure.TOO_MANY, 302 to AiFailure.REJECTED,
            500 to AiFailure.SERVICE_DOWN, 504 to AiFailure.TIMEOUT, 529 to AiFailure.SERVICE_DOWN,
        ).forEach { (status, why) -> assertEquals(failed(why, status), OnlineFormat.read(claude, status, "")) }
        assertEquals(failed(AiFailure.NO_CREDIT, 429), OnlineFormat.read(other, 429, """{"error":{"code":"insufficient_quota"}}"""))
    }

    @Test
    fun `chaque service a son adresse, sa liste et sa facon de donner la cle`() {
        mapOf(
            Provider.CLAUDE to ("https://api.anthropic.com/v1/messages" to "https://api.anthropic.com/v1/models?limit=1000"),
            Provider.GEMINI to ("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions" to "https://generativelanguage.googleapis.com/v1beta/openai/models"),
            Provider.OPENAI to ("https://api.openai.com/v1/chat/completions" to "https://api.openai.com/v1/models"),
            Provider.MISTRAL to ("https://api.mistral.ai/v1/chat/completions" to "https://api.mistral.ai/v1/models"),
            Provider.OPENROUTER to ("https://openrouter.ai/api/v1/chat/completions" to "https://openrouter.ai/api/v1/models"),
        ).forEach { (provider, urls) ->
            assertEquals(urls, at(provider).let { it.url.toString() to it.listUrl().toString() })
            val headers = OnlineFormat.headers(at(provider), "cle", sends = false)
            assertEquals(if (provider == Provider.CLAUDE) "cle" else "Bearer cle", headers[if (provider == Provider.CLAUDE) "x-api-key" else "Authorization"])
            assertFalse("rien à décrire : une lecture n'a pas de contenu", "Content-Type" in headers)
        }
        assertEquals("https://api.anthropic.com/v1/models?limit=1000&after_id=a%26b", at(Provider.CLAUDE).listUrl("a&b").toString())
    }

    @Test
    fun `l'adresse d'Ollama est completee, celle d'un autre service ne change pas`() {
        assertEquals("https://pc.maison:11434/v1", OnlineFormat.address("https://pc.maison:11434/", Provider.OLLAMA))
        assertEquals("https://pc.maison/ia/v1", OnlineFormat.address("https://pc.maison/ia/v1", Provider.OLLAMA))
        assertNull("pas de http, même chez soi", OnlineFormat.address("http://192.168.1.2:11434", Provider.OLLAMA))
    }

    @Test
    fun `ce que la demande a compte se lit, meme quand la reponse est inutilisable`() {
        val claudeUsage = """"usage":{"input_tokens":21,"output_tokens":305}"""
        assertEquals(OnlineAnswer.Text("Oui.", Usage(21, 305)), OnlineFormat.read(claude, 200, """{"content":[{"type":"text","text":"Oui."}],"stop_reason":"end_turn",$claudeUsage}"""))
        assertEquals(OnlineAnswer.Failed(AiFailure.CUT, usage = Usage(21, 305)), OnlineFormat.read(claude, 200, """{"content":[],"stop_reason":"max_tokens",$claudeUsage}"""))
        val body = """{"choices":[{"finish_reason":"stop","message":{"content":"Oui."}}],"usage":{"prompt_tokens":10,"completion_tokens":4,"cost":0.0125}}"""
        assertEquals(OnlineAnswer.Text("Oui.", Usage(10, 4, 0.0125)), OnlineFormat.read(at(Provider.OPENROUTER), 200, body))
        assertEquals("ailleurs, l'unité de « cost » est inconnue", OnlineAnswer.Text("Oui.", Usage(10, 4)), OnlineFormat.read(other, 200, body))
        assertEquals(OnlineAnswer.Text("Oui."), OnlineFormat.read(other, 200, """{"choices":[{"finish_reason":"stop","message":{"content":"Oui."}}],"usage":{"prompt_tokens":-1}}"""))
    }

    @Test
    fun `Mistral separe la reflexion de la reponse`() {
        val body = """{"choices":[{"finish_reason":"stop","message":{"content":[{"type":"thinking","thinking":[{"type":"text","text":"Voyons"}]},{"type":"text","text":"Oui."}]}}]}"""
        assertEquals(OnlineAnswer.Text("Oui."), OnlineFormat.read(at(Provider.MISTRAL), 200, body))
        assertEquals(failed(AiFailure.CUT), OnlineFormat.read(at(Provider.MISTRAL), 200, """{"choices":[{"finish_reason":"model_length","message":{"content":""}}]}"""))
    }

    @Test
    fun `listes des modeles - noms, prix par million, et rien qui n'ecrive pas`() {
        assertEquals(
            ModelPage(listOf(ListedModel("claude-opus-5-6", "Claude Opus 5.6")), "claude-opus-5-6"),
            OnlineFormat.models(claude, """{"data":[{"id":"claude-opus-5-6","display_name":"Claude Opus 5.6"}],"has_more":true,"last_id":"claude-opus-5-6"}"""),
        )
        assertEquals(listOf("gemini-helium"), OnlineFormat.models(at(Provider.GEMINI), """{"data":[{"id":"models/gemini-helium"},{"id":"models/gemini-embedding-2"}]}""")?.models?.map { it.id })
        assertEquals(listOf("mistral-large-latest"), OnlineFormat.models(at(Provider.MISTRAL), """{"data":[{"id":"mistral-large-latest","name":null},{"id":"x","capabilities":{"completion_chat":false}}]}""")?.models?.map { it.name })
        val listed = OnlineFormat.models(
            at(Provider.OPENROUTER),
            """{"data":[{"id":"a/b","name":"A: B","pricing":{"prompt":"0.00000015","completion":"0.0000006"}},{"id":"auto","name":"Auto","pricing":{"prompt":"-1","completion":"-1"}},
                {"id":"c/gratuit","name":"C","pricing":{"prompt":"0","completion":"0"}},{"id":"d/dessin","name":"D","architecture":{"output_modalities":["image"]}},{"id":"a b","name":"espace"}]}""",
        )?.models
        assertEquals(listOf(ListedModel("a/b", "A: B", Price(0.15, 0.6)), ListedModel("auto", "Auto"), ListedModel("c/gratuit", "C", Price(0.0, 0.0))), listed)
        listOf("<html>", "{}", """{"data":{}}""", """{"data":[1]}""").forEach { assertNull(it, OnlineFormat.models(other, it)) }
        assertEquals(AiFailure.NO_LIST, OnlineFormat.listFailure(404, ""))
        assertEquals(AiFailure.KEY_REFUSED, OnlineFormat.listFailure(401, ""))
    }

    @Test
    fun `la forme imposee - a la facon de chaque service, et seulement ceux qui savent`() {
        fun body(provider: Provider) = JSONObject(OnlineFormat.body(OnlineTarget(provider, provider.address ?: "https://ia.test/v1", "m"), "Texte", schema = StoryRequest.SCHEMA.takeIf { provider.schema }))
        val claude = body(Provider.CLAUDE).getJSONObject("output_config").getJSONObject("format")
        assertEquals("json_schema", claude.getString("type"))
        assertEquals(JSONObject(StoryRequest.SCHEMA).toString(), claude.getJSONObject("schema").toString())
        listOf(Provider.OPENAI, Provider.MISTRAL, Provider.OPENROUTER).forEach {
            val format = body(it).getJSONObject("response_format")
            assertEquals("json_schema", format.getString("type"))
            assertEquals(JSONObject(StoryRequest.SCHEMA).toString(), format.getJSONObject("json_schema").getJSONObject("schema").toString())
            assertTrue(format.getJSONObject("json_schema").getBoolean("strict"))
        }
        listOf(Provider.GEMINI, Provider.OLLAMA, Provider.OTHER).forEach { assertEquals("$it", setOf("model", "max_tokens", "messages"), body(it).keys().asSequence().toSet()) }
    }

    @Test
    fun `une forme refusee se reconnait, sans confondre avec une autre erreur`() {
        val openai = OnlineTarget(Provider.OPENAI, "https://api.openai.com/v1", "m")
        fun why(status: Int, body: String, schema: Boolean = true) = (OnlineFormat.read(openai, status, body, schema) as OnlineAnswer.Failed).why
        assertEquals(AiFailure.NO_SCHEMA, why(400, """{"error":{"message":"Invalid parameter: 'response_format' of type 'json_schema' is not supported with this model.","param":"response_format"}}"""))
        assertEquals(AiFailure.NO_SCHEMA, why(404, """{"error":{"message":"No endpoints found that can handle the requested parameters."}}"""))
        assertEquals("trop long, dit par un refus ordinaire", AiFailure.TOO_LONG, why(400, """{"error":{"message":"This model's maximum context length is 8192 tokens","code":"context_length_exceeded"}}""", schema = false))
        assertEquals("rien d'imposé", AiFailure.REJECTED, why(400, """{"error":{"message":"response_format"}}""", schema = false))
        assertEquals(AiFailure.UNKNOWN_MODEL, why(404, """{"error":{"message":"The model does not exist"}}"""))
        assertEquals(AiFailure.KEY_REFUSED, why(401, """{"error":{"message":"response_format"}}"""))
        val claude = OnlineTarget(Provider.CLAUDE, "https://api.anthropic.com", "m")
        assertEquals(OnlineAnswer.Failed(AiFailure.UNUSABLE, usage = Usage(1, 2)), OnlineFormat.read(claude, 200, """{"content":[],"stop_reason":"schema_enforcement_failed","usage":{"input_tokens":1,"output_tokens":2}}"""))
    }

    @Test
    fun `Gemini - la reflexion comptee a part est ajoutee, et le cout reste un minimum`() {
        fun usage(sent: String) = (OnlineFormat.read(at(Provider.GEMINI), 200, """{"choices":[{"finish_reason":"stop","message":{"content":"Oui."}}],"usage":$sent}""") as OnlineAnswer.Text).usage
        assertEquals(Usage(10, 500, atLeast = true), usage("""{"prompt_tokens":10,"completion_tokens":4,"total_tokens":510}"""))
        assertEquals(Usage(10, 4, atLeast = true), usage("""{"prompt_tokens":10,"completion_tokens":4,"total_tokens":14}"""))
        assertEquals(Usage(10, 4, atLeast = true), usage("""{"prompt_tokens":10,"completion_tokens":4}"""))
    }
}
