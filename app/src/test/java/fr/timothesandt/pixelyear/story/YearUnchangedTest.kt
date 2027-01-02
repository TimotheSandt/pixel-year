package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.ReportPart
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Le récap d'année comme il était avant les récaps de mois et « depuis le début » : sa demande a été mesurée, et d'anciens récaps
 * gardés citent ses clés. Un changement voulu se relit, puis s'accepte en copiant `build/recap-annee.txt` à la place de la référence.
 */
class YearUnchangedTest {
    private val all = ReportPart.entries.toSet()

    private fun StoryTopics.told() = topics.joinToString("\n") { topic ->
        val scene = topic.scene.let { if (it is Scene.Pixels) "Pixels ${it.average}" else "$it" }
        "${topic.id} | ${topic.title} | $scene | ${topic.facts} | ${topic.dates.size} ${topic.dates.hashCode()} | ${topic.note} | ${topic.part} | ${topic.quote}"
    } + "\n" + findings.joinToString("\n") { "${it.number} ${it.key} ${it.about} ${it.mood} ${it.fact} ${it.part} ${it.dates.size} ${it.dates.hashCode()}" } + "\n" + classic().stories.joinToString { it.key }

    @Test
    fun `la demande, les stories et les constats d'une annee n'ont pas bouge`() {
        val ongoing = FakeYear.simple(List(40) { 40 + it }) { if (it == 7) "Première neige, on a marché longtemps." else null }
        val now = listOf(FakeYear.full(), FakeYear.written(), ongoing, FakeYear.withMoments()).joinToString("\n\n====\n\n") { year ->
            (StoryFormat.entries.map { StoryRequest.of(year, all, it) } + StoryRequest.of(year, setOf(ReportPart.FIGURES), StoryFormat.LINES) + StoryRequest.keys(year, all).joinToString() + year.told()).joinToString("\n\n----\n\n")
        }
        File("build/recap-annee.txt").apply { parentFile?.mkdirs() }.writeText(now)
        assertEquals(checkNotNull(javaClass.getResource("/story/recap-annee.txt")).readText(), now)
    }
}
