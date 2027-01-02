package fr.timothesandt.pixelyear.online

import fr.timothesandt.pixelyear.story.tell
import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.story.StoryFormat
import fr.timothesandt.pixelyear.story.FakeYear
import fr.timothesandt.pixelyear.story.FakeStoryteller
import fr.timothesandt.pixelyear.data.ReportPart
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AiFailure
import fr.timothesandt.pixelyear.report.AiState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLog
import java.net.SocketTimeoutException
import java.security.ProviderException
import java.time.LocalDateTime
import javax.crypto.KeyGenerator
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

@RunWith(AndroidJUnit4::class)
class OnlineWriterTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val online = app.onlineWriter
    private val key = "sk-ant-ceci-est-une-fausse-cle-WXYZ"
    private val answer = """{"content":[{"type":"text","text":"Ton année."}],"stop_reason":"end_turn","usage":{"input_tokens":1000,"output_tokens":2000}}"""
    private val compatible = """{"choices":[{"finish_reason":"stop","message":{"content":"Oui."}}],"usage":{"prompt_tokens":1000,"completion_tokens":2000,"cost":0.5}}"""
    private val services = mutableListOf<FakeService>()

    @Before
    fun setUp() {
        val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        app.connections.vault.secret = { secret }
        online.gateway.open = { error("connexion non prévue") }
        app.now = { LocalDateTime.of(2027, 1, 1, 12, 0) }
    }

    @After
    fun tearDown() {
        services.forEach { it.close() }
        app.database.close()
    }

    private fun serve(fake: FakeService) = fake.also {
        services += it
        online.gateway.open = it::open
    }
    private fun add(provider: Provider = Provider.CLAUDE, key: String = this.key, address: String = "https://ia.test/v1", model: String = "petit"): Connection {
        val added = checkNotNull(app.connections.add(provider, "", address, key))
        if (added.model.isEmpty()) app.connections.setModel(added.id, model)
        return checkNotNull(app.connections.find(added.id))
    }
    private fun send(connection: Connection, text: String = "Mon texte exact") = runBlocking { online.send("2026", text, connection).join() }
    private fun idle() = online.state.value as AiState.Idle

    @Test
    fun `un appui, une demande, et la reponse attend d'etre relue`() {
        val fake = serve(FakeService(body = answer))
        val claude = add()
        assertEquals("régler n'envoie rien", 0, fake.requests.size)
        send(claude, "Mon texte exact, « é »")
        val request = fake.requests.single()
        assertEquals("POST /v1/messages HTTP/1.1", request.line)
        assertEquals(key, request.headers["x-api-key"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertEquals("PixelYear", request.headers["user-agent"])
        assertEquals(OnlineFormat.body(claude.target, "Mon texte exact, « é »"), request.body)
        assertEquals(Triple("2026", "Ton année.", ReportAuthor.API), app.reports.incoming.value["2026"]?.let { Triple(it.scope, it.text, it.author) })
        assertEquals("ce que cela a vraiment coûté", AiState.Idle(null, "2026", Spent(1_000, 2_000, 0.044)), online.state.value)
    }

    @Test
    fun `chaque service compatible - sa demande, sa reponse, son cout, son refus`() {
        mapOf(
            Provider.GEMINI to ("/v1beta/openai/chat/completions" to 0.0165), Provider.OPENAI to ("/v1/chat/completions" to 0.022),
            Provider.MISTRAL to ("/v1/chat/completions" to 0.0049), Provider.OPENROUTER to ("/api/v1/chat/completions" to 0.5),
            Provider.OLLAMA to ("/v1/chat/completions" to null), Provider.OTHER to ("/v1/chat/completions" to null),
        ).forEach { (provider, expected) ->
            val (path, dollars) = expected
            val fake = serve(FakeService(body = compatible))
            val connection = add(provider)
            send(connection)
            val request = fake.requests.single()
            assertEquals("POST $path HTTP/1.1", request.line)
            assertEquals("Bearer $key", request.headers["authorization"])
            val body = JSONObject(request.body)
            assertEquals(connection.model, body.getString("model"))
            assertEquals("$provider", OnlineFormat.MOST_TOKENS, body.getInt(if (provider == Provider.OPENAI) "max_completion_tokens" else "max_tokens"))
            assertEquals("$provider", dollars, idle().spent?.dollars)
            assertEquals("$provider", provider == Provider.GEMINI, idle().spent?.atLeast)
            serve(FakeService(429, """{"error":{"code":"insufficient_quota"}}"""))
            send(connection)
            assertEquals(AiFailed(AiFailure.NO_CREDIT, 429, connection.id, service = connection.service), idle().failure)
        }
    }

    @Test
    fun `une erreur se dit, sans nouvel essai, ni redirection, ni autre service`() {
        val fake = serve(FakeService(302, headers = "Location: http://127.0.0.1:1/vol\r\n"))
        val claude = add()
        add(Provider.MISTRAL)
        send(claude)
        assertEquals(AiFailed(AiFailure.REJECTED, 302, claude.id, service = "Claude"), idle().failure)
        val refused = serve(FakeService(401, """{"error":{"message":"bad key $key"}}"""))
        send(claude)
        assertEquals(AiFailed(AiFailure.KEY_REFUSED, 401, claude.id, service = "Claude"), idle().failure)
        assertEquals(1 to 1, fake.requests.size to refused.requests.size)
        assertNull(app.reports.incoming.value["2026"])
    }

    @Test
    fun `une reponse coupee est comptee quand meme, et la demande renvoyee n'est pas une reponse`() {
        val claude = add()
        serve(FakeService(body = answer.replace("end_turn", "max_tokens")))
        send(claude)
        assertEquals(AiFailed(AiFailure.CUT, null, claude.id, Spent(1_000, 2_000, 0.044), "Claude"), idle().failure)
        serve(FakeService(body = answer))
        send(claude, "Ton année.")
        assertEquals(AiFailure.ECHO, idle().failure?.why)
        assertNull(app.reports.incoming.value["2026"])
    }

    @Test
    fun `pas de reseau, delai, certificat refuse`() {
        val claude = add()
        serve(FakeService()).close()
        send(claude)
        assertEquals(AiFailure.NO_NETWORK, idle().failure?.why)
        online.gateway.open = { throw SSLException("coupé en lisant la réponse") }
        send(claude)
        assertEquals("le texte est peut-être parti", AiFailure.INTERRUPTED, idle().failure?.why)
        online.gateway.open = { throw SocketTimeoutException() }
        send(claude)
        assertEquals(AiFailure.TIMEOUT, idle().failure?.why)
        online.gateway.open = { throw SSLHandshakeException("") }
        send(claude)
        assertEquals(AiFailure.NOT_SECURE, idle().failure?.why)
    }

    @Test
    fun `annuler coupe l'attente, et rien n'arrive`() {
        serve(FakeService(body = answer, beforeAnswer = { online.cancel() }))
        send(add())
        assertEquals(AiState.Idle(), online.state.value)
        assertNull(app.reports.incoming.value["2026"])
    }

    @Test
    fun `annuler pendant que la cle se dechiffre, ou juste avant l'envoi - rien ne part`() {
        val claude = add()
        val fake = serve(FakeService(body = answer))
        val works = app.connections.vault.secret
        app.connections.vault.secret = { works().also { online.cancel() } }
        send(claude)
        assertEquals("annulé pendant le déchiffrement", 0, fake.requests.size)
        app.connections.vault.secret = works
        online.gateway.open = { url -> fake.open(url).also { online.cancel() } }
        send(claude)
        assertEquals("annulé une fois la connexion prête", 0, fake.requests.size)
        assertEquals(AiState.Idle(), online.state.value)
    }

    @Test
    fun `annuler avant le depart ne laisse pas une attente sans fin`() {
        val later = StandardTestDispatcher()
        online.scope = CoroutineScope(SupervisorJob() + later)
        online.send("2026", "texte", add())
        assertTrue(online.state.value is AiState.Writing)
        online.cancel()
        later.scheduler.advanceUntilIdle()
        assertEquals(AiState.Idle(), online.state.value)
    }

    @Test
    fun `un envoi coupe par la fermeture de l'app laisse une trace, sans rien du texte`() {
        val claude = add()
        var closed: OnlineWriter? = null
        fun kept() = app.getSharedPreferences("sending", Context.MODE_PRIVATE).all
        serve(FakeService(body = answer, beforeAnswer = {
            assertEquals(mapOf("2026" to "Claude"), kept())
            closed = OnlineWriter(app)
        }))
        send(claude)
        assertEquals("rien ne reste une fois la réponse là", emptyMap<String, Any>(), kept())
        assertEquals("l'app rouverte le sait", mapOf("2026" to "Claude"), closed?.interrupted?.value)
        closed?.forgetInterrupted("2026")
        assertEquals(emptyMap<String, String>(), closed?.interrupted?.value)
        serve(FakeService(500))
        send(claude)
        assertEquals(emptyMap<String, Any>(), kept())
        serve(FakeService(body = answer, beforeAnswer = { online.cancel() }))
        send(claude)
        assertEquals("annulé : la personne l'a déjà lu", emptyMap<String, Any>(), kept())
    }

    @Test
    fun `la cle est chiffree, jamais montree en entier, et s'efface`() {
        ShadowLog.clear()
        serve(FakeService(body = answer))
        val claude = add()
        send(claude)
        runBlocking { online.test(claude).join() }
        assertEquals("WXYZ", claude.keyEnding)
        val kept = app.dataDir.walkTopDown().filter { it.isFile }.filter { key in it.readText(Charsets.ISO_8859_1) }.toList()
        assertEquals("aucun fichier de l'app ne la contient en clair", emptyList<Any>(), kept)
        assertFalse(key in app.connections.list.value.toString() || key in online.state.value.toString() || key in online.tests.value.toString())
        assertTrue(ShadowLog.getLogs().none { key in it.msg.orEmpty() })
        app.connections.forgetKey(claude.id)
        assertFalse(checkNotNull(app.connections.find(claude.id)).isReady)
        assertEquals(emptyMap<String, Any>(), app.getSharedPreferences("online_keys", Context.MODE_PRIVATE).all)
    }

    @Test
    fun `une cle illisible est oubliee, et rien ne part`() {
        val claude = add()
        val home = add(Provider.OLLAMA)
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        app.connections.vault.secret = { other }
        listOf(claude, home).forEach {
            send(it)
            assertEquals("même facultative, elle était attendue", AiFailure.NO_KEY, idle().failure?.why)
            assertNull(app.connections.find(it.id)?.keyEnding)
        }
    }

    @Test
    fun `une panne du coffre se dit, sans effacer la cle`() {
        val claude = add()
        val works = app.connections.vault.secret
        app.connections.vault.secret = { throw ProviderException("occupé") }
        send(claude)
        assertEquals(AiFailure.VAULT, idle().failure?.why)
        app.connections.vault.secret = works
        assertEquals(key, app.connections.vault.read(claude.id, claude.target.server))
    }

    @Test
    fun `sans cle, aucun en-tete n'en parle`() {
        val fake = serve(FakeService(body = compatible))
        send(add(Provider.OLLAMA, key = ""))
        assertFalse("authorization" in fake.requests.single().headers)
        assertEquals("Oui.", app.reports.incoming.value["2026"]?.text)
    }

    @Test
    fun `tester envoie une phrase fixe, et rien d'autre`() {
        val claude = add()
        val fake = serve(FakeService(body = answer))
        runBlocking { online.test(claude).join() }
        val sent = JSONObject(fake.requests.single().body)
        assertEquals(setOf("model", "max_tokens", "messages"), sent.keys().asSequence().toSet())
        assertEquals(OnlineFormat.TEST_TOKENS, sent.getInt("max_tokens"))
        assertEquals("Réponds seulement : prêt.", sent.getJSONArray("messages").getJSONObject(0).getString("content"))
        assertEquals(OnlineWriter.Test.Worked(claude, Spent(1_000, 2_000, 0.044)), online.tests.value[claude.id])
        assertEquals("ni rapport, ni état d'envoi", AiState.Idle() to null, online.state.value to app.reports.incoming.value["2026"])
        serve(FakeService(body = answer.replace("end_turn", "max_tokens")))
        runBlocking { online.test(claude).join() }
        assertTrue("coupée, mais elle a répondu", online.tests.value[claude.id] is OnlineWriter.Test.Worked)
        serve(FakeService(404))
        runBlocking { online.test(claude).join() }
        assertEquals(OnlineWriter.Test.Failed(claude, AiFailed(AiFailure.UNKNOWN_MODEL, 404, claude.id, service = "Claude")), online.tests.value[claude.id])
    }

    @Test
    fun `la liste se lit une fois, se garde six heures, et se relit sur demande`() {
        val router = add(Provider.OPENROUTER)
        fun read(again: Boolean = false) = runBlocking { online.readModels(router, again).join() }
        fun ids() = online.models.value[router.id]?.list?.models?.map { it.id }
        val fake = serve(FakeService(body = """{"data":[{"id":"a/b","name":"B","pricing":{"prompt":"0.000001","completion":"0.000002"}}]}"""))
        read()
        val request = fake.requests.single()
        assertEquals("GET /api/v1/models HTTP/1.1", request.line)
        assertEquals("" to "Bearer $key", request.body to request.headers["authorization"])
        assertEquals(listOf("a/b"), ids())
        app.now = { LocalDateTime.of(2027, 1, 1, 17, 59) }
        read()
        assertEquals("gardée, même avec une app rouverte", 1, fake.requests.size)
        assertEquals(Price(1.0, 2.0), ModelLists.read(app, router.id)?.models?.single()?.price)
        read(again = true)
        assertEquals(2, fake.requests.size)
        app.now = { LocalDateTime.of(2027, 1, 2, 0, 0) }
        serve(FakeService(500))
        read()
        assertEquals(AiFailed(AiFailure.SERVICE_DOWN, 500, router.id, service = "OpenRouter"), online.models.value[router.id]?.failed)
        assertEquals("l'ancienne sert encore", listOf("a/b"), ids())
    }

    @Test
    fun `la liste de Claude vient en plusieurs pages, et s'arrete`() {
        val claude = add()
        val fake = serve(FakeService(body = """{"data":[{"id":"claude-x"}],"has_more":true,"last_id":"claude-x"}"""))
        runBlocking { online.readModels(claude).join() }
        assertEquals("GET /v1/models?limit=1000 HTTP/1.1", fake.requests[0].line)
        assertEquals("GET /v1/models?limit=1000&after_id=claude-x HTTP/1.1", fake.requests[1].line)
        assertEquals("un service qui ne finit jamais ne tourne pas sans fin", 5, fake.requests.size)
        assertEquals(1, online.models.value[claude.id]?.list?.models?.size)
    }

    @Test
    fun `sans cle, la liste ne demande rien`() {
        val claude = add()
        app.connections.forgetKey(claude.id)
        runBlocking { online.readModels(checkNotNull(app.connections.find(claude.id))).join() }
        assertEquals(OnlineWriter.Models(), online.models.value[claude.id])
    }

    private val year = FakeYear.full()
    private val parts = setOf(ReportPart.FIGURES)
    private val order = checkNotNull(StoryRequest.of(year, parts, StoryFormat.JSON))
    private fun quoted(text: String) = JSONObject.quote(text)
    private fun claude(text: String, stop: String = "end_turn") = """{"content":[{"type":"text","text":${quoted(text)}}],"stop_reason":"$stop","usage":{"input_tokens":1000,"output_tokens":2000}}"""
    private fun other(text: String) = """{"choices":[{"finish_reason":"stop","message":{"content":${quoted(text)}}}],"usage":{"prompt_tokens":1000,"completion_tokens":2000}}"""
    private fun tell(connection: Connection, keys: List<String> = StoryRequest.keys(year, parts)) = runBlocking { online.send("2026", order, connection, year, keys).join() }

    @Test
    fun `chaque service - une demande, des stories, et la forme imposee a ceux qui savent`() {
        val good = FakeStoryteller.answer(order)
        Provider.entries.forEach { provider ->
            val fake = serve(FakeService(body = if (provider == Provider.CLAUDE) claude(good) else other(good)))
            tell(add(provider))
            val body = JSONObject(fake.requests.single().body)
            assertEquals("$provider", provider.schema, body.has("output_config") || body.has("response_format"))
            assertEquals(order, body.getJSONArray("messages").getJSONObject(0).getString("content"))
            assertNull("$provider", idle().failure)
            val answer = checkNotNull(app.reports.incoming.value["2026"])
            assertTrue("$provider", year.tell(answer.text, keys = answer.keys).byAi)
            app.reports.forgetIncoming(answer)
        }
    }

    @Test
    fun `forme refusee - rien n'est renvoye seul, et l'envoi suivant s'en passe`() {
        val openai = add(Provider.OPENAI)
        val fake = serve(FakeService(400, """{"error":{"message":"'response_format' of type 'json_schema' is not supported with this model"}}"""))
        tell(openai)
        assertEquals(AiFailed(AiFailure.NO_SCHEMA, 400, openai.id, service = "OpenAI"), idle().failure)
        assertEquals("aucun second envoi", 1, fake.requests.size)
        val next = serve(FakeService(body = other(FakeStoryteller.answer(order))))
        tell(openai)
        assertFalse(JSONObject(next.requests.single().body).has("response_format"))
        assertNull(idle().failure)
        assertTrue("un autre modèle sait peut-être", online.schemaFor(openai.copy(model = "autre")) != null)
    }

    @Test
    fun `rien d'utilisable - une seconde demande, comptee, et pas une troisieme`() {
        val claude = add()
        val fake = serve(FakeService(body = claude("Désolé, je préfère ne pas.")))
        tell(claude)
        assertEquals(2, fake.requests.size)
        val messages = JSONObject(fake.requests.last().body).getJSONArray("messages")
        assertEquals(listOf("user", "assistant", "user"), List(3) { messages.getJSONObject(it).getString("role") })
        assertEquals(order to "Désolé, je préfère ne pas.", messages.getJSONObject(0).getString("content") to messages.getJSONObject(1).getString("content"))
        assertEquals("les deux sont comptées", AiFailed(AiFailure.UNUSABLE, null, claude.id, Spent(2_000, 4_000, 0.088), "Claude"), idle().failure)
        assertNull(app.reports.incoming.value["2026"])
    }

    @Test
    fun `une correction reussie, et l'attente qui le dit`() {
        val claude = add()
        val seen = mutableListOf<Boolean>()
        val answers = ArrayDeque(listOf("{\"stories\": [", FakeStoryteller.answer(order)))
        fun trace() = app.getSharedPreferences("sending", Context.MODE_PRIVATE).all
        serve(FakeService(answer = {
            seen += (online.state.value as AiState.Writing).correcting
            assertEquals("une fermeture pendant l'une ou l'autre se saura", mapOf("2026" to "Claude"), trace())
            claude(answers.removeFirst())
        }))
        tell(claude)
        assertEquals(emptyMap<String, Any>(), trace())
        assertEquals(listOf(false, true), seen)
        assertEquals(AiState.Idle(null, "2026", Spent(2_000, 4_000, 0.088)), online.state.value)
        assertTrue(app.reports.incoming.value["2026"] != null)
    }

    @Test
    fun `une phrase refusee, une reponse coupee, un refus ou une panne ne valent pas une seconde demande`() {
        val claude = add()
        val late = checkNotNull(year.findings.find { it.key == "mois.5" }).number
        val partly = """{"stories":[{"id":"graphique:mois","phrase":"Un mois à part."},{"titre":"A","texte":"C’est 9,9 partout.","constats":[$late]}]}"""
        mapOf(claude(partly) to null, claude("{", "max_tokens") to AiFailure.CUT, claude("", "refusal") to AiFailure.DECLINED, claude(order) to AiFailure.ECHO).forEach { (body, why) ->
            val fake = serve(FakeService(body = body))
            tell(claude)
            assertEquals("$why", 1, fake.requests.size)
            assertEquals(why, idle().failure?.why)
        }
        val down = serve(FakeService(500))
        tell(claude)
        assertEquals(1, down.requests.size)
    }

    @Test
    fun `une des deux demandes ne dit pas ses jetons - le cout est un minimum, et il le dit`() {
        val claude = add()
        val silent = """{"content":[{"type":"text","text":"Non."}],"stop_reason":"end_turn"}"""
        val answers = ArrayDeque(listOf(claude("Non."), silent, silent, claude(FakeStoryteller.answer(order)), silent, silent))
        serve(FakeService(answer = { answers.removeFirst() }))
        tell(claude)
        assertEquals(Spent(1_000, 2_000, 0.044, partial = true), idle().failure?.spent)
        tell(claude)
        assertEquals(Spent(1_000, 2_000, 0.044, partial = true), idle().spent)
        tell(claude)
        assertNull("aucune des deux", idle().failure?.spent)
        // La seconde n'est jamais partie : rien ne manque au compte.
        val fake = serve(FakeService(body = claude("Non.")))
        var calls = 0
        online.gateway.open = { url -> if (calls++ == 0) fake.open(url) else throw java.net.UnknownHostException() }
        tell(claude)
        assertEquals(Spent(1_000, 2_000, 0.044), idle().failure?.spent)
    }

    @Test
    fun `annuler deux fois de suite ne laisse pas croire a un envoi coupe`() {
        val claude = add()
        val answers = CountDownLatch(1)
        serve(FakeService(500, beforeAnswer = { answers.await(20, TimeUnit.SECONDS) }))
        val first = online.send("2026", order, claude, year)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (app.getSharedPreferences("sending", Context.MODE_PRIVATE).all.isEmpty()) {
            check(System.nanoTime() < deadline) { "la trace de l'envoi n'a jamais été écrite" }
            Thread.sleep(5)
        }
        online.cancel()
        val second = online.send("2026", order, claude, year)
        online.cancel()
        answers.countDown()
        runBlocking { listOf(first, second).forEach { it.join() } }
        assertEquals(emptyMap<String, Any>(), app.getSharedPreferences("sending", Context.MODE_PRIVATE).all)
        assertEquals(AiState.Idle(), online.state.value)
    }

    @Test
    fun `un service qui n'a lu qu'un bout du texte se voit a son compte`() {
        val whole = add()
        val answer = claude(FakeStoryteller.answer(order))
        serve(FakeService(body = answer.replace("\"input_tokens\":1000", "\"input_tokens\":${order.length / 4}")))
        tell(whole)
        assertEquals(false, idle().spent?.unread)
        serve(FakeService(body = answer.replace("\"input_tokens\":1000", "\"input_tokens\":${order.length / 20}")))
        tell(whole)
        assertEquals(true, idle().spent?.unread)
    }

    @Test
    fun `une forme que Claude n'a pas su tenir est redemandee sans elle`() {
        val fake = serve(FakeService(body = claude("{", "schema_enforcement_failed")))
        tell(add())
        assertEquals(listOf(true, false), fake.requests.map { JSONObject(it.body).has("output_config") })
        assertEquals("sa réponse coupée n'est pas renvoyée", 1, JSONObject(fake.requests.last().body).getJSONArray("messages").length())
        assertEquals(AiFailure.UNUSABLE, idle().failure?.why)
    }

    @Test
    fun `annuler entre les deux demandes arrete tout`() {
        val fake = serve(FakeService(answer = { if ((online.state.value as? AiState.Writing)?.correcting == true) online.cancel(); claude("Non.") }))
        tell(add())
        assertEquals(2, fake.requests.size)
        assertEquals(AiState.Idle(), online.state.value)
    }
}
