package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import kotlinx.coroutines.runBlocking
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
import javax.crypto.KeyGenerator
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

@RunWith(AndroidJUnit4::class)
class OnlineWriterTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val online = app.onlineWriter
    private val key = "sk-ant-ceci-est-une-fausse-cle-WXYZ"
    private val answer = """{"content":[{"type":"text","text":"Ton année."}],"stop_reason":"end_turn"}"""
    private var service: FakeService? = null

    @Before
    fun setUp() {
        val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        online.vault.secret = { secret }
        online.gateway.open = { error("connexion non prévue") }
    }

    @After
    fun tearDown() {
        service?.close()
        app.database.close()
    }

    private fun serve(fake: FakeService) = fake.also {
        service = it
        online.gateway.open = it::open
    }
    private fun saveClaude() = online.save(OnlineFormat.CLAUDE_ADDRESS, OnlineFormat.CLAUDE_MODEL, key)
    private fun send(text: String = "Mon texte exact") = runBlocking { online.send(2026, text, checkNotNull(online.setup.value.target)).join() }
    private fun failure() = (online.state.value as OnlineWriter.State.Idle).failure

    @Test
    fun `un appui, une demande, et la reponse attend d'etre relue`() {
        val fake = serve(FakeService(body = answer))
        saveClaude()
        assertEquals("régler n'envoie rien", 0, fake.requests.size)
        send("Mon texte exact, « é »")
        val request = fake.requests.single()
        assertEquals("POST /v1/messages HTTP/1.1", request.line)
        assertEquals(key, request.headers["x-api-key"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertEquals("PixelYear", request.headers["user-agent"])
        assertEquals(OnlineFormat.body(checkNotNull(online.setup.value.target), "Mon texte exact, « é »"), request.body)
        assertEquals(Triple(2026, "Ton année.", ReportAuthor.API), app.reports.incoming.value[2026]?.let { Triple(it.year, it.text, it.author) })
    }

    @Test
    fun `une erreur se dit, sans nouvel essai ni redirection`() {
        val fake = serve(FakeService(302, headers = "Location: http://127.0.0.1:1/vol\r\n"))
        saveClaude()
        send()
        assertEquals(OnlineAnswer.Failed(OnlineFailure.REJECTED, 302), failure())
        fake.close()
        val refused = serve(FakeService(401, """{"error":{"message":"bad key $key"}}"""))
        send()
        assertEquals(OnlineAnswer.Failed(OnlineFailure.KEY_REFUSED, 401), failure())
        assertEquals(1 to 1, fake.requests.size to refused.requests.size)
        assertNull(app.reports.incoming.value[2026])
    }

    @Test
    fun `pas de reseau, delai, certificat refuse`() {
        saveClaude()
        serve(FakeService()).close()
        send()
        assertEquals(OnlineFailure.NO_NETWORK, failure()?.why)
        online.gateway.open = { throw SSLException("coupé en lisant la réponse") }
        send()
        assertEquals("le texte est peut-être parti", OnlineFailure.INTERRUPTED, failure()?.why)
        online.gateway.open = { throw SocketTimeoutException() }
        send()
        assertEquals(OnlineFailure.TIMEOUT, failure()?.why)
        online.gateway.open = { throw SSLHandshakeException("") }
        send()
        assertEquals(OnlineFailure.NOT_SECURE, failure()?.why)
    }

    @Test
    fun `annuler coupe l'attente, et rien n'arrive`() {
        serve(FakeService(body = answer, beforeAnswer = { online.cancel() }))
        saveClaude()
        send()
        assertEquals(OnlineWriter.State.Idle(), online.state.value)
        assertNull(app.reports.incoming.value[2026])
    }

    @Test
    fun `la cle est chiffree, jamais montree en entier, et s'efface`() {
        ShadowLog.clear()
        serve(FakeService(body = answer))
        saveClaude()
        send()
        assertEquals("WXYZ", online.setup.value.keyEnding)
        val kept = app.dataDir.walkTopDown().filter { it.isFile }.filter { key in it.readText(Charsets.ISO_8859_1) }.toList()
        assertEquals("aucun fichier de l'app ne la contient en clair", emptyList<Any>(), kept)
        assertTrue(app.getSharedPreferences("online_keys", Context.MODE_PRIVATE).all.values.none { key in it.toString() })
        assertFalse(key in online.setup.value.toString() || key in online.state.value.toString())
        assertTrue(ShadowLog.getLogs().none { key in it.msg.orEmpty() })
        online.forgetKey()
        assertNull(online.setup.value.target)
        assertEquals(emptyMap<String, Any>(), app.getSharedPreferences("online_keys", Context.MODE_PRIVATE).all)
    }

    @Test
    fun `une cle illisible est oubliee, et rien ne part`() {
        saveClaude()
        val target = checkNotNull(online.setup.value.target)
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        online.vault.secret = { other }
        runBlocking { online.send(2026, "texte", target).join() }
        assertEquals(OnlineFailure.NO_KEY, failure()?.why)
        assertNull(online.setup.value.keyEnding)
    }

    @Test
    fun `une panne du coffre se dit, sans effacer la cle ni fermer l'app`() {
        saveClaude()
        val works = online.vault.secret
        online.vault.secret = { throw ProviderException("occupé") }
        send()
        assertEquals(OnlineFailure.VAULT, failure()?.why)
        assertFalse(online.save(OnlineFormat.CLAUDE_ADDRESS, OnlineFormat.CLAUDE_MODEL, "nouvelle"))
        online.vault.secret = works
        assertEquals("l'ancienne est toujours là", key, online.vault.read(OnlineService.CLAUDE))
    }

    @Test
    fun `une cle ne suit pas vers un autre serveur`() {
        online.choose(OnlineService.COMPATIBLE)
        assertNull("rien n'est réglé au départ", online.setup.value.target)
        online.save("https://ia.test/v1", "petit", key)
        online.save("https://ia.test/v2", "grand", "")
        assertEquals("WXYZ", online.setup.value.keyEnding)
        online.save("https://IA.test:443/v2", "grand", "")
        assertEquals("la même machine, écrite autrement", "WXYZ", online.setup.value.keyEnding)
        online.save("https://ia.test:8443/v2", "grand", "")
        assertNull("une autre porte est un autre service", online.setup.value.keyEnding)
        online.save("https://ia.test:8443/v2", "grand", key)
        online.save("https://autre.test/v1", "grand", "")
        assertNull(online.setup.value.keyEnding)
        val fake = serve(FakeService(body = """{"choices":[{"finish_reason":"stop","message":{"content":"Oui."}}]}"""))
        send()
        assertFalse("sans clé, aucun en-tête", "authorization" in fake.requests.single().headers)
        assertEquals("Oui.", app.reports.incoming.value[2026]?.text)
    }
}
