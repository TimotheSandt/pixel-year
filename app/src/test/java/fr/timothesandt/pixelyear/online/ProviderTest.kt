package fr.timothesandt.pixelyear.online

import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderTest {
    private fun connection(provider: Provider, model: String = "m", key: String? = "WXYZ") =
        Connection("a", provider, "Nom", provider.address ?: "https://ia.test/v1", model, key)

    @Test
    fun `chaque service connu a une adresse chiffree, une page de cle chiffree et un prix pour chaque modele conseille`() {
        Provider.entries.forEach { provider ->
            provider.address?.let { assertEquals(it, OnlineFormat.address(it, provider)) }
            provider.keyPage?.let { assertEquals(it, OnlineFormat.address(it)) }
            assertEquals("une clé obligatoire se crée quelque part", provider.needsKey, provider.keyPage != null)
            provider.suggested.forEach { assertEquals(it.price, provider.priceOf(it.model)) }
            assertEquals(provider.known.size, provider.known.distinctBy { it.model }.size)
        }
        assertEquals("seuls ces deux-là demandent leur adresse", listOf(Provider.OLLAMA, Provider.OTHER), Provider.entries.filter { it.address == null })
        assertEquals("claude-opus-5-6", Provider.CLAUDE.suggested.first().model)
    }

    @Test
    fun `cout - estime au plus large, et inconnu si le prix l'est`() {
        val cost = checkNotNull(Provider.CLAUDE.priceOf("claude-opus-5-6")).estimate("a".repeat(3_000))
        assertEquals(0.064, cost.likely, 0.0001)
        assertEquals(0.324, cost.most, 0.0001)
        // La seconde demande relit la première et sa réponse.
        val twice = checkNotNull(Provider.CLAUDE.priceOf("claude-opus-5-6")).estimate("a".repeat(3_000), tries = 2)
        assertEquals(0.064, twice.likely, 0.0001)
        assertEquals(0.712, twice.most, 0.0001)
        assertEquals("un prix inconnu d'un côté l'est pour le tout", Spent(3, 5, null), Spent(1, 2, 0.1) + Spent(2, 3, null))
        assertNull(Provider.CLAUDE.priceOf("autre"))
        val haiku = checkNotNull(Provider.CLAUDE.priceOf("claude-haiku-5-5"))
        assertEquals("cinq fois plus cher au-delà de 100 000 jetons lus", listOf(10, 50), listOf(haiku.dollars(100_000, 0), haiku.dollars(100_001, 0)).map { (it * 1_000).roundToInt() })
        assertNull(connection(Provider.OTHER, "claude-opus-5-6").price)
        assertEquals(Spent(1_000, 2_000, 0.044), Usage(1_000, 2_000).spent(Price(4.0, 20.0)))
        assertEquals("le coût du service passe avant le calcul", 0.5, Usage(1, 1, 0.5).spent(Price(4.0, 20.0)).dollars!!, 0.0)
        assertNull(Usage(1, 1).spent(null).dollars)
    }

    @Test
    fun `une connexion dit ce qui lui manque`() {
        assertTrue(connection(Provider.CLAUDE).isReady)
        assertEquals(setOf(Missing.KEY), connection(Provider.CLAUDE, key = null).missing)
        assertTrue("Ollama se passe de clé", connection(Provider.OLLAMA, key = null).isReady)
        assertEquals(setOf(Missing.MODEL), connection(Provider.OLLAMA, model = "", key = null).missing)
        assertTrue("la liste se lit sans modèle", connection(Provider.OLLAMA, model = "", key = null).canList)
        assertEquals(setOf(Missing.ADDRESS), connection(Provider.OTHER).copy(address = "").missing)
    }

    @Test
    fun `un prix ne suit pas vers un autre modele`() {
        val mine = connection(Provider.MISTRAL, "mistral-large-latest").copy(ownPrice = Price(9.0, 9.0))
        assertEquals(Price(9.0, 9.0), mine.price)
        assertEquals(Price(9.0, 9.0), mine.with("mistral-large-latest", null).price)
        assertEquals(Price(0.15, 0.6), mine.with("mistral-small-latest", null).price)
        assertEquals(Price(1.0, 2.0), mine.with("nouveau", Price(1.0, 2.0)).price)
        assertNull(mine.with("nouveau", null).price)
    }

    @Test
    fun `deux connexions n'ont jamais le meme nom`() {
        assertEquals("Claude", Connection.nameFor(" ", Provider.CLAUDE, "https://api.anthropic.com", emptyList()))
        assertEquals("Claude 3", Connection.nameFor("", Provider.CLAUDE, "https://api.anthropic.com", listOf("claude", "Claude 2")))
        assertEquals("pc.maison", Connection.nameFor("", Provider.OTHER, "https://pc.maison:8443/v1", emptyList()))
        assertNotNull(Connection.nameFor("a".repeat(500), Provider.OTHER, "https://pc.maison", emptyList()).takeIf { it.length <= Connection.LONGEST_NAME })
        assertEquals("dans une erreur, c'est le service qui parle", "Claude", connection(Provider.CLAUDE).service)
        assertEquals("Nom", connection(Provider.OTHER).service)
    }
}
