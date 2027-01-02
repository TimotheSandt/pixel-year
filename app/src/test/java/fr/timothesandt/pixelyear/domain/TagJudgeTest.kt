package fr.timothesandt.pixelyear.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Des textes inventés, différents de ceux de la mesure. */
class TagJudgeTest {
    private suspend fun words(text: String, known: List<String> = emptyList()) = KeywordTags().suggest(TagInput(text, known))
    private suspend fun sure(text: String) = TagJudge.text(text, words(text), emptyList(), emptyList()).filter { it.sure }.map { it.name }
    private suspend fun offered(text: String) = TagJudge.text(text, words(text), emptyList(), emptyList()).filter { !it.sure }.map { it.name }

    @Test
    fun `un mot clair pose le tag`() = runTest {
        assertEquals(listOf("Sport"), sure("Deux heures de piscine"))
        assertEquals(listOf("Sport"), sure("Je voulais rester au lit, finalement piscine"))
        assertEquals(listOf("Maladie"), sure("Pas de sport, mais la grippe"))
    }

    @Test
    fun `un souhait, un projet, un rendez-vous manque ou un mot a deux sens sont seulement proposes`() = runTest {
        mapOf(
            "J'aimerais aller au concert" to "Musique", "On devait aller au resto" to "Restaurant", "Annulé la piscine" to "Sport",
            "Réunion demain" to "Travail", "Ma copine est passée" to "Amis", "Tout le monde dans la cuisine" to "Cuisine", "Moins de stress" to "Stress",
        ).forEach { (text, tag) ->
            assertEquals(text, emptyList<String>(), sure(text))
            assertEquals(text, listOf(tag), offered(text))
        }
    }

    @Test
    fun `l'IA ne fait que proposer pour un texte, et se tait devant une negation`() = runTest {
        val scores = listOf(TagScore("plage", 9.0), TagScore("soleil", 8.0))
        assertEquals(listOf(TagFound("Plage", sure = false)), TagJudge.text("Les vagues", emptyList(), scores, emptyList()))
        assertEquals(emptyList<TagFound>(), TagJudge.text("Je n'ai pas vu les vagues", emptyList(), scores, emptyList()))
        assertEquals(emptyList<TagFound>(), TagJudge.text("Les vagues", emptyList(), listOf(TagScore("plage", 1.0)), emptyList()))
        assertTrue(KeywordTags.isPlain("Les vagues, puis une glace"))
        listOf("Je n'y crois", "sans elle", "j'aimerais y être", "moins de bruit").forEach { assertFalse(it, KeywordTags.isPlain(it)) }
    }

    @Test
    fun `pour une photo, il faut une bonne note et de l'avance sur le deuxieme`() {
        fun of(first: Double, second: Double) = TagJudge.photo(listOf(TagScore("plage", first), TagScore("voyage", second), TagScore("soleil", 0.1)), emptyList(), BASE)
        assertEquals(TagFound("Plage", sure = true), of(0.9, 0.3).single())
        assertEquals("deux tags au coude à coude", listOf(false, false), of(0.9, 0.899).map { it.sure })
        assertEquals(emptyList<TagFound>(), of(0.3, 0.2))
        assertEquals("juste au-dessus des deux seuils", listOf(TagFound("Plage", sure = true)), of(0.625, 0.57))
        assertEquals("sous les deux", emptyList<TagFound>(), of(0.615, 0.5))
    }

    @Test
    fun `un tag de la personne n'est jamais pose par l'IA, seulement propose`() {
        val found = TagJudge.photo(listOf(TagScore("Mon jardin", 0.95), TagScore("plage", 0.2)), listOf("Mon jardin"), BASE)
        assertEquals(listOf(TagFound("Mon jardin", sure = false)), found)
        val close = TagJudge.photo(listOf(TagScore("plage", 0.72), TagScore("Mer et plage", 0.70)), listOf("Mer et plage"), BASE)
        assertEquals("le sien plutôt qu'un nouveau", listOf(TagFound("Mer et plage", sure = false)), close)
    }

    @Test
    fun `le nom de la personne passe avant, et deux noms pour la meme chose n'en font qu'un`() {
        fun named(tag: String, vararg known: String) = TagJudge.photo(listOf(TagScore(tag, 0.95), TagScore("ville", 0.2)), known.toList(), BASE).single().name
        assertEquals("Animaux", named("animal"))
        assertEquals("Animal", named("animal", "Animal"))
        assertEquals("ANIMAUX", named("animal", "ANIMAUX"))
        assertEquals("plage", named("plage", "plage"))
        assertEquals("Neige", named("neige"))
    }

    private companion object {
        val BASE = setOf("plage", "voyage", "soleil", "animal", "ville", "neige")
    }
}
