package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.TagGap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PageFactsTest {
    private val first = LocalDate.of(2026, 1, 1)

    private fun recap(days: List<Triple<Int, Int, String?>>) = YearRecap.of(
        YearSource(
            2026, days.map { (day, score, text) -> DayRecord(DayEntity(first.plusDays(day.toLong()), score, text), emptyList()) },
            MemorableThresholds(), 2026, emptyList(), emptyList(), LocalDate.of(2026, 12, 31),
        ),
        emptyList(),
    )
    private inline fun <reified T : RecapPage> YearRecap.facts() = checkNotNull(pages.filterIsInstance<T>().single().facts())

    @Test
    fun `moyenne - extremes, moities et ecart, jamais un texte`() {
        val facts = recap(List(12) { Triple(it, if (it < 6) 20 else 80, "Secret $it") }).facts<RecapPage.Overview>()
        assertEquals(
            listOf(
                "Tu as noté [12 journées sur 365].", "Ta moyenne est de [5,0 sur 10].",
                "La seconde moitié de tes journées est mieux notée que la première [2,0 puis 8,0].", "Tes notes ont beaucoup varié.",
            ),
            facts.sentences,
        )
        assertEquals("six jours à égalité : aucun n'est la meilleure journée", listOf(null, null, 3), facts.meaning.values.toList())
        assertEquals(listOf("5,0 sur 10"), facts.required)
    }

    @Test
    fun `un nom de tag ne fabrique pas un bloc`() {
        val tags = RecapPage.Tags(listOf(TagEntity(1, "Plage [x]") to TagGap(1, 9, 80, 60)), emptyList()).facts()
        assertEquals(listOf("Les journées avec [« Plage (x) » (8,0 contre 6,0)] sont mieux notées que les autres."), tags?.sentences)
    }

    @Test
    fun `les phrases de l'app passent leur propre controle, et rien n'est demande s'il n'y a rien a relier`() {
        val recap = recap(List(200) { Triple(it, 20 + it * 7 % 70, null) } + Triple(300, 99, null) + Triple(301, 1, null))
        recap.pages.mapNotNull { it.facts() }.forEach { assertTrue("${it.kind}", PageCheck.accepts(it.sentences.joinToString(" "), it)) }
        val single = PageFacts(PageKind.TAGS, listOf("Les journées avec [« a » (8,0 contre 6,0)] sont mieux notées que les autres."), mapOf("« a » (8,0 contre 6,0)" to 1), emptyList())
        assertNull(PagePrompt.of(single, 0))
    }

    @Test
    fun `le debut ecrit par l'app n'est jamais double`() {
        val facts = recap(listOf(Triple(0, 90, null), Triple(1, 20, null))).facts<RecapPage.Overview>()
        val prompt = checkNotNull(PagePrompt.of(facts, 1))
        val start = "Ta moyenne est de [5,5 sur 10], pour [2 journées sur 365] dans ton carnet."
        assertTrue(prompt.message, prompt.message.startsWith("Début : $start\nFaits : Ta meilleure journée est [le 1er janvier (9,0)]."))
        assertEquals("$start Suite.", prompt.complete(" Suite. "))
        assertEquals("$start Suite.", prompt.complete("$start Suite."))
    }
}
