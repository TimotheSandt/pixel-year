package fr.timothesandt.pixelyear.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class KeywordTagsTest {
    private val source = KeywordTags()

    private suspend fun names(text: String, vararg known: String) = source.suggest(TagInput(text, known.toList())).map { it.name }.toSet()

    private fun check(vararg cases: Pair<String, Set<String>>) = runTest {
        cases.forEach { (text, expected) -> assertEquals(text, expected, names(text)) }
    }

    @Test
    fun `synonymes, accents, majuscules et pluriels`() = check(
        "Foot avec Léo" to setOf("Sport"),
        "Du SPORT ce matin" to setOf("Sport"),
        "Réunion au bureau" to setOf("Travail"),
        "reunions toute la journee" to setOf("Travail"),
        "Repas chez mes grands-parents" to setOf("Famille"),
        "Ma sœur et ma soeur" to setOf("Famille"),
        "Soirée jeux vidéo" to setOf("Jeux"),
        "L'anniversaire d'un ami" to setOf("Fête", "Amis"),
        "Les chevaux du zoo" to setOf("Animaux"),
        "" to emptySet(),
        "Rien de spécial" to emptySet(),
    )

    @Test
    fun `un mot qui en contient un autre ne compte pas`() = check(
        "Le transport était long" to emptySet(),
        "Un problème familier" to emptySet(),
        "Au cours de la journée" to emptySet(),
        "Je suis amer" to emptySet(),
    )

    @Test
    fun `mer et mere ne se confondent pas`() = check(
        "Journée à la mer" to setOf("Nature"),
        "Vu ma mère" to setOf("Famille"),
        "Vu ma mere" to setOf("Famille"),
    )

    @Test
    fun `une negation ne propose rien`() = check(
        "Pas de sport" to emptySet(),
        "pas de sports aujourd'hui" to emptySet(),
        "Journée sans travail" to emptySet(),
        "Aucun ami disponible" to emptySet(),
        "Aucune réunion" to emptySet(),
        "Je n'ai pas eu le temps de faire du sport" to emptySet(),
        "Ni foot ni piscine" to emptySet(),
        "Pas de foot, de piscine et de vélo" to emptySet(),
        "Je ne fais plus de sport" to emptySet(),
        "Jamais vu mes amis" to emptySet(),
        "Foot annulé" to emptySet(),
        "Mes amis ne sont pas venus" to emptySet(),
        "Zéro sport" to emptySet(),
    )

    @Test
    fun `la negation s'arrete a sa phrase`() = check(
        "Pas de sport. Ciné le soir" to setOf("Cinéma"),
        "Pas de sport mais un bon resto" to setOf("Restaurant"),
        "Pas de pluie, balade en forêt" to setOf("Nature"),
        "Pas de travail et ciné avec des amis" to setOf("Cinéma", "Amis"),
        "Foot, pas terrible" to setOf("Sport"),
        "Foot annulé, puis ciné" to setOf("Cinéma"),
    )

    @Test
    fun `ce qui ressemble a une negation`() = check(
        "Pas mal de sport" to setOf("Sport"),
        "Pas que du sport" to setOf("Sport"),
        "10000 pas en randonnée" to setOf("Nature"),
        "Le plus beau voyage" to setOf("Voyage"),
        "Sans doute le meilleur film" to setOf("Cinéma"),
    )

    @Test
    fun `les tags de la personne se retrouvent par leur nom, avec son ecriture`() = runTest {
        assertEquals(setOf("Échecs"), names("Partie d'echec avec le voisin", "Échecs"))
        assertEquals(setOf("sport"), names("Foot avec Léo", "sport"))
        assertEquals(setOf("Chez Léo"), names("Soirée chez léo", "Chez Léo"))
        assertEquals(emptySet<String>(), names("Pas d'échecs", "Échecs"))
        assertEquals("trop court", emptySet<String>(), names("Il a dit oui", "A"))
    }

    @Test
    fun `une proposition refusee revient seulement si autre chose en parle`() = runTest {
        val first = source.suggest(TagInput("Foot au stade", emptyList()))
        val refusals = first.single().refused()
        suspend fun shown(text: String) = source.suggest(TagInput(text, emptyList())).visible(emptyList(), refusals).map { it.name }
        assertEquals(emptyList<String>(), shown("Foot au stade"))
        assertEquals(emptyList<String>(), shown("Foot au stade avec Léo"))
        assertEquals(listOf("Sport"), shown("Foot au stade, puis piscine"))
        assertEquals("déjà mis", emptyList<String>(), first.visible(listOf("SPORT"), emptySet()).map { it.name })
    }

    @Test
    fun `noms de tags`() {
        assertEquals("Jeux de rôle", TagRules.clean("  Jeux   de rôle "))
        assertEquals(TagRules.key("ETE"), TagRules.key("Été"))
        assertEquals(TagRules.MAX_LENGTH, TagRules.clean("x".repeat(80)).length)
        assertEquals("", TagRules.clean("  \n "))
    }
}
