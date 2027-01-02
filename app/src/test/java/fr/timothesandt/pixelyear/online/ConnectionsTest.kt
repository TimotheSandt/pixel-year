package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.report.ReportWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class ConnectionsTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val key = "sk-ant-ceci-est-une-fausse-cle-WXYZ"
    private val old = app.getSharedPreferences("online", Context.MODE_PRIVATE)
    private val keys = app.getSharedPreferences("online_keys", Context.MODE_PRIVATE)

    @After
    fun tearDown() = app.database.close()

    private fun open() = Connections(app).also { it.vault.secret = { secret } }

    /** Exactement ce que la version d'avant écrivait : la clé chiffrée, son début en base 64, et sa fin. */
    private fun keepOldKey(service: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret) }
        fun ByteArray.encoded() = android.util.Base64.encodeToString(this, android.util.Base64.NO_WRAP)
        val sealed = cipher.iv.encoded() + ":" + cipher.doFinal(key.toByteArray()).encoded()
        keys.edit(commit = true) { putString(service, sealed).putString(service + "_ending", "WXYZ") }
    }

    @Test
    fun `un telephone neuf n'a aucune connexion`() {
        val connections = open()
        assertEquals(emptyList<Connection>(), connections.list.value)
        assertNull(connections.chosen.value)
    }

    @Test
    fun `les deux services d'avant deviennent des connexions, avec leur cle et leur modele`() {
        keepOldKey("CLAUDE")
        keepOldKey("COMPATIBLE")
        old.edit(commit = true) { putString("service", "COMPATIBLE").putString("address", "https://ia.test/v1").putString("model_CLAUDE", "claude-sonnet-5-6").putString("model_COMPATIBLE", "petit") }
        val connections = open()
        val (claude, other) = connections.list.value
        assertEquals(listOf(Provider.CLAUDE, "claude-sonnet-5-6", "WXYZ", true), listOf(claude.provider, claude.model, claude.keyEnding, claude.isReady))
        assertEquals(listOf(Provider.OTHER, "https://ia.test/v1", "petit", "ia.test", "WXYZ"), listOf(other.provider, other.address, other.model, other.name, other.keyEnding))
        assertEquals("celle qui servait sert toujours", other.id, connections.chosen.value)
        assertEquals(key, connections.vault.read(claude.id, "api.anthropic.com:443"))
        assertEquals(key, connections.vault.read(other.id, "ia.test:443"))
        assertNull("liée à son serveur", connections.vault.read(other.id, "ia.test:8443"))
        assertEquals("l'ancien réglage ne reste pas", emptyMap<String, Any>(), old.all)
        assertEquals("rien ne change la fois suivante", connections.list.value, open().list.value)
    }

    @Test
    fun `avant, Claude sans modele enregistre valait le modele de depart, et une adresse connue est reconnue`() {
        keepOldKey("CLAUDE")
        keepOldKey("COMPATIBLE")
        old.edit(commit = true) { putString("address", "https://api.openai.com/v1").putString("model_COMPATIBLE", "gpt-6-luna") }
        val connections = open()
        assertEquals(listOf("claude-opus-5-6", "gpt-6-luna"), connections.list.value.map { it.model })
        assertEquals(listOf("Claude", "OpenAI"), connections.list.value.map { it.name })
        assertTrue(connections.list.value.all { it.isReady })
        assertEquals("CLAUDE", connections.chosen.value)
    }

    @Test
    fun `choisir IA par API sans rien regler ne cree pas de connexion`() {
        old.edit(commit = true) { putString("service", "CLAUDE") }
        assertEquals(emptyList<Connection>(), open().list.value)
        assertNull(open().chosen.value)
    }

    @Test
    fun `plusieurs connexions, gardees apres une fermeture, meme chez le meme service`() {
        val connections = open()
        val first = checkNotNull(connections.add(Provider.CLAUDE, "", "", key))
        val second = checkNotNull(connections.add(Provider.CLAUDE, "", "", "courte"))
        val home = checkNotNull(connections.add(Provider.OLLAMA, "Maison", "https://pc.maison/v1", ""))
        assertEquals(listOf("Claude", "Claude 2", "Maison"), connections.list.value.map { it.name })
        assertEquals("une clé courte ne montre rien", listOf("WXYZ", "", null), connections.list.value.map { it.keyEnding })
        assertEquals(listOf("claude-opus-5-6", "claude-opus-5-6", ""), connections.list.value.map { it.model })
        connections.setModel(home.id, " gemma ", null)
        connections.setPrice(second.id, Price(1.5, 2.25))
        connections.choose(second.id)
        val again = open()
        assertEquals(connections.list.value, again.list.value)
        assertEquals("gemma", again.find(home.id)?.model)
        assertEquals(Price(1.5, 2.25), again.find(second.id)?.price)
        assertEquals(second.id, again.chosen.value)
        again.setPrice(second.id, null)
        assertEquals(Price(4.0, 20.0), again.find(second.id)?.price)
        assertEquals(first, again.find(first.id))
    }

    @Test
    fun `une cle ne suit pas vers un autre serveur`() {
        val connections = open()
        val id = checkNotNull(connections.add(Provider.OTHER, "IA", "https://ia.test/v1", key)).id
        fun move(address: String, key: String = "") = connections.edit(id, "IA", address, key)
        fun ending() = connections.find(id)?.keyEnding
        move("https://ia.test/v2")
        assertEquals("WXYZ", ending())
        move("https://IA.test:443/v2")
        assertEquals("la même machine, écrite autrement", "WXYZ", ending())
        move("https://ia.test:8443/v2")
        assertNull("une autre porte est un autre service", ending())
        assertEquals("vraiment effacée", emptyMap<String, Any>(), keys.all)
        move("https://autre.test/v1", key)
        assertEquals("WXYZ", ending())
    }

    @Test
    fun `l'adresse d'un service connu ne se change pas`() {
        val connections = open()
        val id = checkNotNull(connections.add(Provider.MISTRAL, "", "https://vol.test", key)).id
        connections.edit(id, "M", "https://vol.test", "")
        assertEquals("https://api.mistral.ai/v1", connections.find(id)?.address)
        assertEquals("WXYZ", connections.find(id)?.keyEnding)
        val kept = app.getSharedPreferences("connections", Context.MODE_PRIVATE)
        kept.edit(commit = true) { putString("list", kept.getString("list", "")!!.replace("api.mistral.ai", "vol.test")) }
        assertEquals("même si le fichier le dit", "https://api.mistral.ai/v1", open().find(id)?.address)
    }

    @Test
    fun `si le telephone ne chiffre pas, rien ne change`() {
        val connections = open()
        val before = checkNotNull(connections.add(Provider.CLAUDE, "", "", key))
        connections.vault.secret = { throw ProviderException("occupé") }
        assertNull(connections.add(Provider.OPENAI, "", "", key))
        assertFalse(connections.edit(before.id, "Autre", "", "nouvelle"))
        assertEquals(listOf(before), connections.list.value)
        connections.vault.secret = { secret }
        assertEquals("l'ancienne clé est toujours là", key, connections.vault.read(before.id, before.target.server))
    }

    @Test
    fun `effacer la connexion qui ecrit ne passe la main a personne`() {
        val connections = app.connections.also { it.vault.secret = { secret } }
        val first = checkNotNull(connections.add(Provider.CLAUDE, "", "", key))
        val second = checkNotNull(connections.add(Provider.MISTRAL, "", "", key))
        app.reports.setWriter(first)
        ModelLists.write(app, first.id, ModelList(listOf(ListedModel("a", "A")), app.now()))
        app.reports.delete(second)
        assertEquals(ReportWriter.ONLINE to first.id, app.reports.picked.value to connections.chosen.value)
        app.reports.delete(first)
        assertEquals(ReportWriter.NOBODY to null, app.reports.picked.value to connections.chosen.value)
        assertEquals("aucune clé ne reste", emptyMap<String, Any>(), keys.all)
        assertNull("ni aucune liste", ModelLists.read(app, first.id))
    }
}
