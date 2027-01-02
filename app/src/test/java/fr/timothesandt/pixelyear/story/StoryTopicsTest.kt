package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.domain.StoryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryTopicsTest {
    private val full = FakeYear.full()
    private fun StoryTopics.ids() = topics.map { it.id }

    @Test
    fun `annee vide, ou de quatre jours - aucune story`() {
        listOf(FakeYear.simple(emptyList(), FakeYear.first), FakeYear.simple(listOf(50, 60, 70, 80))).forEach {
            assertFalse(it.isEnough)
            assertEquals(emptyList<YearStory>(), it.classic().stories)
            assertNull(StoryRequest.of(it, ReportPart.entries.toSet(), StoryFormat.LINES))
        }
        assertTrue("à partir de cinq", FakeYear.simple(listOf(50, 60, 70, 80, 50)).isEnough)
    }

    @Test
    fun `dix jours - peu de stories, et le dire`() {
        val few = FakeYear.simple(listOf(50, 62, 75, 80, 71, 40, 30, 55, 60, 65)) { if (it == 3) "Première neige, on a marché longtemps." else null }
        assertEquals(listOf("graphique:annee", "graphique:serie", "citation:jour-2026-01-04"), few.ids())
        val year = checkNotNull(few.topic("graphique:annee"))
        assertEquals("10 jours, un par un", year.title)
        assertTrue(checkNotNull(year.note).startsWith("Peu de jours"))
        assertEquals("jamais complétées pour atteindre quatre", 4, few.classic().stories.size)
        assertTrue(few.classic().stories.last() is YearStory.Closing)
    }

    @Test
    fun `une annee pleine a tous ses sujets, sans double et vingt au plus`() {
        val expected = listOf(
            "graphique:annee", "graphique:mois", "graphique:meilleur-mois", "graphique:serie", "graphique:tag:1", "graphique:tag:2", "graphique:tags", "graphique:ensemble:3-2",
            "graphique:semaine", "graphique:endroits", "photos:annee", "graphique:nuits", "graphique:categories", "graphique:periodes", "graphique:remontee",
            "graphique:memorables", "citation:jour-2026-07-18", "graphique:annee-avant",
        )
        assertEquals(emptyList<String>(), expected - full.ids().toSet())
        assertEquals(full.ids().size, full.ids().distinct().size)
        val stories = full.classic().stories
        assertTrue("${stories.size}", stories.size in StoryRules.FEWEST..StoryRules.MOST)
        assertEquals(stories.size, stories.map { it.key }.distinct().size)
        assertTrue(stories.filterIsInstance<YearStory.Classic>().all { it.phrase == null })
        // Ce qui n'est dit qu'une fois reste, même quand il y a plus de sujets que de places.
        (listOf("graphique:nuits", "graphique:memorables", "graphique:annee-avant") + full.topics.filter { it.quote != null }.take(2).map { it.id }).forEach { id -> assertTrue(id, stories.any { it.key == id }) }
    }

    @Test
    fun `chaque story a ses faits et ses jours`() {
        full.topics.filter { it.quote == null }.forEach { topic ->
            val shown = topic.facts.size + when (val scene = topic.scene) {
                is Scene.Tiles -> scene.rows.size
                is Scene.Bars -> scene.rows.size
                else -> 0
            }
            assertTrue("${topic.id} : ${topic.facts}", shown >= 2 && topic.facts.size <= 4)
            assertTrue(topic.id, topic.dates.isNotEmpty())
            assertEquals(topic.id, topic.dates.sorted().distinct(), topic.dates)
            assertTrue("${topic.id} sans unité", topic.facts.all { it.label.isNotBlank() && it.value.isNotBlank() })
        }
    }

    @Test
    fun `constats numerotes de un en un, cles uniques, jamais une moyenne sous cinq jours`() {
        assertEquals((1..full.findings.size).toList(), full.findings.map { it.number })
        assertEquals(full.findings.size, full.findings.map { it.key }.distinct().size)
        full.findings.filter { "de moyenne" in it.text && "mois." !in it.key }.forEach { assertTrue(it.text, it.dates.size >= StoryRules.AVERAGE_DAYS) }
        assertTrue(full.findings.any { it.key == "tag.2.semaine" })
        assertTrue("sommeil et énergie vont ensemble", full.findings.any { it.key == "categories.1-2" })
    }

    @Test
    fun `mois a egalite nommes, serie a egalite dite`() {
        // Janvier, février et mars : 31, 28 et 31 jours. Janvier et mars à égalité.
        val tied = FakeYear.simple(List(90) { if (it in 31..58) 50 else 60 })
        assertEquals("Janvier et mars, à égalité", tied.topic("graphique:meilleur-mois")?.title)
        assertTrue(checkNotNull(tied.topic("graphique:mois")).facts.first().label.endsWith("tes meilleurs mois"))
        assertTrue(tied.findings.none { it.text.contains("le meilleur mois") })
        val series = FakeYear.simple(listOf(75, 75, 75, 40, 75, 75, 75, 40, 40))
        assertEquals("Tes plus belles séries", series.topic("graphique:serie")?.title)
        assertTrue(checkNotNull(series.topic("graphique:serie")).facts.any { it.value == "2" })
        assertNull("deux mois seulement : la story des mois a déjà tout dit", FakeYear.simple(List(59) { if (it < 31) 50 else 60 }).topic("graphique:meilleur-mois"))
        assertNull("tous pareils : aucun meilleur", FakeYear.simple(List(90) { 60 }).topic("graphique:mois"))
    }

    @Test
    fun `sans categorie de sommeil, ou sans annee d'avant, pas de story inventee`() {
        val without = StoryTopics.of(full.recap)
        assertNull(without.topic("graphique:nuits"))
        assertNull(without.topic("graphique:annee-avant"))
        assertNotNull(full.topic("GRAPHIQUE:NUITS"))
    }

    @Test
    fun `la demande ne contient que ce qui est coche, et jamais une photo`() {
        fun asked(vararg parts: ReportPart) = checkNotNull(StoryRequest.of(full, parts.toSet(), StoryFormat.LINES))
        val figures = asked(ReportPart.FIGURES)
        val secrets = mapOf("Randonnée" to ReportPart.TAGS, "Travail tard" to ReportPart.TAGS, "Télétravail" to ReportPart.TAGS, "Annecy" to ReportPart.CITIES, "Lyon" to ReportPart.CITIES, "étoiles." to ReportPart.TEXTS, "à oublier" to ReportPart.TEXTS, "Vacances" to null)
        secrets.forEach { (word, _) -> assertFalse("$word dans les chiffres", word in figures) }
        secrets.forEach { (word, part) ->
            if (part == null) return@forEach
            // « Randonnée » est aussi dans un texte écrit par la personne.
            val others = ReportPart.entries.toSet() - part - if (word == "Randonnée") setOf(ReportPart.TEXTS) else emptySet()
            assertFalse("$word sans ${part.name}", word in checkNotNull(StoryRequest.of(full, others, StoryFormat.JSON)))
            assertTrue("$word avec ${part.name}", word in asked(ReportPart.FIGURES, part))
        }
        ReportPart.entries.toSet().let { all -> assertFalse(".jpg" in checkNotNull(StoryRequest.of(full, all, StoryFormat.LINES))) }
        assertTrue("citation:1" !in asked(ReportPart.FIGURES, ReportPart.TAGS))
    }
}
