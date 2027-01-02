package fr.timothesandt.pixelyear.online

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
    private val claude = OnlineTarget(OnlineService.CLAUDE, OnlineFormat.CLAUDE_ADDRESS, OnlineFormat.CLAUDE_MODEL)
    private val other = OnlineTarget(OnlineService.COMPATIBLE, "https://ia.test/v1", "petit")

    private fun failed(why: OnlineFailure, status: Int? = null) = OnlineAnswer.Failed(why, status)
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
        for ((target, limit) in listOf(claude to "max_tokens", other to "max_tokens", OnlineTarget(OnlineService.COMPATIBLE, "https://api.openai.com/v1", "m") to "max_completion_tokens")) {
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
        assertEquals(failed(OnlineFailure.CUT), read("max_tokens"))
        assertEquals("un refus arrive avec un code 200", failed(OnlineFailure.DECLINED), read("refusal", "[]"))
        assertEquals(failed(OnlineFailure.UNREADABLE), read("end_turn", "[]"))
        assertEquals(failed(OnlineFailure.UNREADABLE), read("tool_use"))
        assertEquals(failed(OnlineFailure.UNREADABLE, 200), OnlineFormat.read(claude, 200, "<html>"))
    }

    @Test
    fun `format d'OpenAI - texte, coupe, refus`() {
        fun read(reason: String, content: String = "\" Ton année. \"") =
            OnlineFormat.read(other, 200, """{"choices":[{"finish_reason":"$reason","message":{"role":"assistant","content":$content}}]}""")
        assertEquals(OnlineAnswer.Text("Ton année."), read("stop"))
        assertEquals(failed(OnlineFailure.CUT), read("length"))
        assertEquals(failed(OnlineFailure.DECLINED), read("content_filter"))
        assertEquals(failed(OnlineFailure.DECLINED), read("stop", "null"))
        assertEquals(failed(OnlineFailure.UNREADABLE, 200), OnlineFormat.read(other, 200, """{"choices":[]}"""))
    }

    @Test
    fun `chaque code a sa raison`() {
        mapOf(
            400 to OnlineFailure.REJECTED, 401 to OnlineFailure.KEY_REFUSED, 402 to OnlineFailure.NO_CREDIT, 403 to OnlineFailure.KEY_REFUSED,
            404 to OnlineFailure.UNKNOWN_MODEL, 413 to OnlineFailure.TOO_LONG, 429 to OnlineFailure.TOO_MANY, 302 to OnlineFailure.REJECTED,
            500 to OnlineFailure.SERVICE_DOWN, 504 to OnlineFailure.TIMEOUT, 529 to OnlineFailure.SERVICE_DOWN,
        ).forEach { (status, why) -> assertEquals(failed(why, status), OnlineFormat.read(claude, status, "")) }
        assertEquals(failed(OnlineFailure.NO_CREDIT, 429), OnlineFormat.read(other, 429, """{"error":{"code":"insufficient_quota"}}"""))
    }

    @Test
    fun `cout - connu pour Claude seulement`() {
        val cost = checkNotNull(OnlineCost.of(claude, "a".repeat(3_000)))
        assertEquals(0.034, cost.likely, 0.0001)
        assertEquals(0.324, cost.most, 0.0001)
        assertNull(OnlineCost.of(claude.copy(model = "autre"), "a"))
        assertNull(OnlineCost.of(other.copy(model = OnlineFormat.CLAUDE_MODEL), "a"))
    }
}
