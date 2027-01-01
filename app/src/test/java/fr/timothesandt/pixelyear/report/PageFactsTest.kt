package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.domain.Evolution
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.TagGap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PageFactsTest {
    private val first = LocalDate.of(2026, 1, 1)

    private fun recap(days: List<Triple<Int, Int, String?>>, periods: List<PeriodRecord> = emptyList()) = YearRecap.of(
        YearSource(
            2026, days.map { (day, score, text) -> DayRecord(DayEntity(first.plusDays(day.toLong()), score, text), emptyList()) },
            MemorableThresholds(), 2026, emptyList(), periods, LocalDate.of(2026, 12, 31),
        ),
        emptyList(),
    )
    private inline fun <reified T : RecapPage> YearRecap.facts() = checkNotNull(pages.filterIsInstance<T>().single().facts(this))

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
    fun `mois - le plus haut, le plus bas et les sauts`() {
        val facts = recap(listOf(0 to 50, 31 to 80, 59 to 60).flatMap { (start, score) -> List(6) { Triple(start + it, score, null) } }).facts<RecapPage.Months>()
        assertEquals(
            listOf(
                "Le mois le mieux noté est [février (8,0)].", "Le mois le moins bien noté est [janvier (5,0)].",
                "C’est [de janvier (5,0) à février (8,0)] que ta moyenne monte le plus.", "C’est [de février (8,0) à mars (6,0)] que ta moyenne baisse le plus.",
            ),
            facts.sentences,
        )
        assertEquals(listOf(1, -1, 2, -2), facts.meaning.values.toList())
        assertEquals(listOf("février (8,0)", "janvier (5,0)"), facts.required)
    }

    @Test
    fun `un nom de categorie ou de tag ne fabrique pas un bloc`() {
        val none = recap(listOf(Triple(0, 50, null)))
        val category = RecapPage.Categories(listOf(CriterionEntity(1, "Travail] bravo [", 0) to Evolution(50, 20, emptyList(), 40, 60))).facts(none)
        assertEquals(listOf("[Travail) bravo ( (4,0 puis 6,0)] est en hausse."), category?.sentences)
        val tags = RecapPage.Tags(listOf(TagEntity(1, "Plage [x]", "plage") to TagGap(1, 9, 80, 60)), emptyList()).facts(none)
        assertEquals(listOf("Les journées avec [« Plage (x) » (8,0 contre 6,0)] sont mieux notées que les autres."), tags?.sentences)
    }

    @Test
    fun `moments - une periode qui deborde de l'annee, et l'apostrophe`() {
        val period = PeriodRecord(PeriodEntity(1, LocalDate.of(2025, 12, 20), LocalDate.of(2026, 4, 2), null, "Secret", manuallyMemorable = true))
        val facts = recap(listOf(Triple(200, 95, "Secret"), Triple(210, 2, "Secret")), listOf(period)).facts<RecapPage.Memorables>()
        assertEquals(
            listOf(
                "Tu as gardé [3 moments] de cette année.", "Ils vont de [janvier à juillet].",
                "Il y a des journées bien notées et des journées dures.", "Il y a aussi une période de plusieurs jours.",
            ),
            facts.sentences,
        )
        val spring = recap(listOf(Triple(95, 95, null), Triple(200, 95, null))).facts<RecapPage.Memorables>()
        assertEquals("Ils vont d’[avril à juillet].", spring.sentences[1])
    }

    @Test
    fun `les phrases de l'app passent leur propre controle, et rien n'est demande s'il n'y a rien a relier`() {
        val recap = recap(List(200) { Triple(it, 20 + it * 7 % 70, null) } + Triple(300, 99, null) + Triple(301, 1, null))
        recap.pages.mapNotNull { it.facts(recap) }.forEach { assertTrue("${it.kind}", PageCheck.accepts(it.sentences.joinToString(" "), it)) }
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
