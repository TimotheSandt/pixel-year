package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.StoryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.system.measureTimeMillis

class AllTopicsTest {
    private val parts = ReportPart.entries.toSet()
    private val three = StoryTopics.of(FakeLife.of(3))
    private fun StoryTopics.asked(parts: Set<ReportPart> = this@AllTopicsTest.parts, without: Set<String> = emptySet(), format: StoryFormat = StoryFormat.LINES) = checkNotNull(StoryRequest.of(this, parts, format, without))
    private fun run(from: LocalDate, count: Int, score: (Int) -> Int) = List(count) { FakeLife.day(from.plusDays(it.toLong()), score(it)) }

    @Test
    fun `aucune annee, ou une seule - dit, et pas de stories`() {
        assertEquals(Lack.FEW_DAYS, StoryTopics.of(emptyList<YearRecap>()).lack)
        val one = StoryTopics.of(FakeLife.of(1))
        assertEquals(Lack.ONE_YEAR, one.lack)
        assertFalse(one.isEnough)
        assertEquals(emptyList<YearStory>(), one.classic().stories)
        assertEquals(emptyList<YearStory>(), one.tell("## A\nTout semble calme.\n[jours:1]").stories)
        assertNull(StoryRequest.of(one, parts, StoryFormat.JSON))
        // Quatre jours en janvier ne font pas une deuxième année.
        fun started(days: Int) = StoryTopics.of(FakeLife.recaps(run(LocalDate.of(2025, 3, 1), 200) { 50 + it % 20 } + run(LocalDate.of(2026, 1, 1), days) { 60 }, LocalDate.of(2026, 1, days)))
        assertEquals(Lack.ONE_YEAR, started(4).lack)
        assertNull(started(5).lack)
    }

    @Test
    fun `deux annees maigres ont deja quatre stories`() {
        val small = StoryTopics.of(FakeLife.recaps(run(LocalDate.of(2024, 12, 27), 10) { 50 }, LocalDate.of(2025, 1, 10)))
        val stories = small.classic().stories
        assertTrue("${stories.map { it.key }}", stories.size in StoryRules.FEWEST..StoryRules.MOST)
        assertNull("toutes égales : pas de sommet inventé", small.topic("graphique:tout:memorables"))
    }

    @Test
    fun `trois annees - tous les sujets, sans double, vingt au plus`() {
        val expected = listOf("pixels", "annees", "evolution", "categories", "tags", "tag:2", "tags-evolution", "endroits", "serie", "suivi", "memorables").map { "graphique:tout:$it" } + "photos:tout"
        val ids = three.topics.map { it.id }
        assertEquals("$ids", emptyList<String>(), expected - ids.toSet())
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(three.classic().stories.size in StoryRules.FEWEST..StoryRules.MOST)
        three.topics.forEach { assertTrue(it.id, it.dates.isNotEmpty() && it.dates == it.dates.distinct().sorted() && it.facts.size <= 4) }
        assertEquals((1..three.findings.size).toList(), three.findings.map { it.number })
        assertEquals(three.findings.size, three.findings.map { it.key }.distinct().size)
        // Aucun nom du récap d'année, sauf les textes et les citations, qui sont les mêmes partout.
        assertTrue(three.findings.all { it.key.startsWith("tout.") || it.key.startsWith("mots.") })
    }

    @Test
    fun `chaque date porte son annee`() {
        val said = three.topics.map { "${it.title} ${it.summary} ${it.note} ${it.facts} ${it.scene.takeIf { scene -> scene !is Scene.Run && scene !is Scene.Photos && scene !is Scene.Years }}" } + three.findings.map { it.text }
        val dated = Regex("""\d+(?:er)? (?:janvier|février|mars|avril|mai|juin|juillet|août|septembre|octobre|novembre|décembre)(?! \d{4})""")
        said.forEach { assertNull(it, dated.find(it)) }
    }

    @Test
    fun `une annee incomplete est dite, et ne passe jamais pour la meilleure`() {
        // 2024 et 2025 entières, 2026 commencée et bien plus haute.
        val records = run(LocalDate.of(2024, 1, 1), 731) { if (it < 366) 40 + it % 9 else 60 + it % 9 } + run(LocalDate.of(2026, 1, 1), 40) { 90 }
        val topics = StoryTopics.of(FakeLife.recaps(records, LocalDate.of(2026, 2, 9)))
        val years = checkNotNull(topics.topic("graphique:tout:annees"))
        assertEquals("Année incomplète : 2026 (40 jours notés, en cours). Elle ne se compare pas vraiment aux autres.", years.note)
        assertEquals(listOf("2024", "2025", "2026 (incomplète)"), (years.scene as Scene.Bars).rows.map { it.name })
        assertTrue(years.facts.any { it.label == "en 2025, nettement au-dessus du reste" })
        assertTrue("Année incomplète" in checkNotNull(topics.finding("tout.annee.2026")).text)
        assertFalse("nettement" in checkNotNull(topics.finding("tout.annee.2026")).text)
        assertTrue("La dernière n’est pas finie : elle est comptée jusqu’au 9 février 2026." in topics.asked())
        // Une année sans rien au milieu se voit dans les pixels, et n'a pas de moyenne.
        val gap = StoryTopics.of(FakeLife.recaps(run(LocalDate.of(2023, 1, 1), 50) { 50 } + run(LocalDate.of(2025, 1, 1), 50) { 60 }, LocalDate.of(2025, 3, 1)))
        assertEquals(listOf(50, 0, 50), (checkNotNull(gap.topic("graphique:tout:pixels")).scene as Scene.Years).rows.map { row -> row.days.count { it != null } })
        assertEquals(listOf(365, 366, 365), (checkNotNull(gap.topic("graphique:tout:pixels")).scene as Scene.Years).rows.map { it.days.size })
        assertNull(gap.finding("tout.annee.2024"))
    }

    @Test
    fun `un tag disparu et un tag nouveau`() {
        val piano = checkNotNull(three.finding("tout.tag.1.evolution"))
        assertTrue(piano.text, Regex("« Piano » : \\d+ jours en 2023, 0 jour en 2024 et 0 jour en 2025, plus rien depuis le .* 2023\\.").matches(piano.text))
        val tiles = (checkNotNull(three.topic("graphique:tout:tags-evolution")).scene as Scene.Tiles).rows
        assertTrue("$tiles", tiles.any { it.title == "« Piano »" && "plus rien depuis le" in it.detail })
        assertTrue(three.findings.any { it.key == "tout.tag.2.evolution" })
        assertEquals(ReportPart.TAGS, piano.part)
    }

    @Test
    fun `une categorie notee une seule annee n'y est pas`() {
        assertNotNull(three.finding("tout.categorie.1"))
        val mixed = StoryTopics.of(FakeLife.of(2).map { recap -> if (recap.year == 2023) recap.copy(material = recap.material.copy(categories = recap.material.categories.filterKeys { it.id == 1L })) else recap })
        assertNotNull(mixed.finding("tout.categorie.1"))
        assertNull(mixed.finding("tout.categorie.2"))
        assertNull("une seule ne fait pas une story", mixed.topic("graphique:tout:categories"))
    }

    @Test
    fun `les textes de toutes les annees, ou seulement les marquants, sans couper en silence`() {
        val writings = three.recap.writings
        assertEquals(setOf(2023, 2024, 2025), writings.map { it.from.year }.toSet())
        assertEquals(writings.size, three.findings.count { it.words != null })
        assertEquals("les deux parts font le tout", writings.map { it.id }.toSet(), three.essential + three.ordinary)
        assertTrue(three.essential.isNotEmpty() && three.ordinary.isNotEmpty())
        val (all, some) = three.asked() to three.asked(without = three.ordinary)
        fun texts(text: String) = Regex("du carnet\\. »$", RegexOption.MULTILINE).findAll(text.substringAfter("MES TEXTES")).count()
        assertEquals(writings.size, texts(all))
        assertEquals(three.essential.size, texts(some))
        // Les citations proposées viennent de plusieurs années.
        assertTrue(three.quotes.size <= 10)
    }

    @Test
    fun `une periode a cheval sur deux annees n'y est qu'une fois`() {
        val winter = PeriodRecord(PeriodEntity(4, LocalDate.of(2024, 12, 28), LocalDate.of(2025, 1, 3), 75, "La neige chez les cousins, enfin.", manuallyMemorable = true))
        val records = run(LocalDate.of(2024, 6, 1), 60) { 50 + it % 7 } + run(LocalDate.of(2025, 2, 1), 60) { 50 + it % 7 }
        val topics = StoryTopics.of(FakeLife.recaps(records, LocalDate.of(2025, 5, 1), listOf(winter)))
        assertEquals(1, topics.findings.count { it.key == "mots.periode-4" })
        assertEquals("Du 28 décembre 2024 au 3 janvier 2025, 7,5", topics.finding("mots.periode-4")?.words?.head)
        assertEquals(7, topics.finding("mots.periode-4")?.dates?.size)
        assertEquals(listOf("citation:periode-4"), topics.topics.filter { it.quote != null }.map { it.id })
    }

    @Test
    fun `la demande parle de toutes les annees, et ne dit que ce qui est coche`() {
        val text = three.asked()
        assertTrue(text, text.startsWith("Raconte mes années depuis janvier 2023 en stories, d’après mon journal."))
        assertTrue("Entre 4 et 19 stories : moins si elles ont peu à dire" in text && "ce qui ressort de toutes ces années." in text)
        assertFalse("graphique:annee" in text)
        mapOf("Piano" to ReportPart.TAGS, "Jardin" to ReportPart.TAGS, "Annecy" to ReportPart.CITIES, "Camille" to ReportPart.TEXTS).forEach { (word, part) ->
            assertFalse("$word sans ${part.name}", word in three.asked(parts - part))
            assertTrue("$word avec ${part.name}", word in three.asked(setOf(ReportPart.FIGURES, part)))
        }
    }

    @Test
    fun `une IA qui suit la demande est gardee, et ne nomme que les annees qu'elle cite`() {
        val told = three.tell(FakeStoryteller.answer(three.asked()), keys = StoryRequest.keys(three, parts))
        assertTrue(told.byAi && told.stories.size <= StoryRules.MOST)
        assertEquals(told.stories, three.tell(told.text).stories)
        fun why(text: String, key: String) = three.tell("## Un titre\n$text\n[jours:$key]").refused.singleOrNull()?.why
        assertNull(why("En 2024, tout semble calme.", "tout.annee.2024"))
        assertEquals(Refusal.WRONG_NUMBER, why("En 2025, tout semble calme.", "tout.annee.2024"))
        assertNull("sous les pixels, toutes les années se voient", three.tell("[graphique:tout:pixels]\nDepuis 2023, tout semble monter.").refused.singleOrNull())
    }

    @Test
    fun `la page de detail compte par annee, et non en melangeant les mois`() {
        val detail = three.recap.detailOf(YearStory.Classic(checkNotNull(three.topic("graphique:tout:pixels"))))
        assertEquals(mapOf(2023 to 365, 2024 to 366, 2025 to 365), detail.years.mapValues { it.value.days })
        assertTrue(detail.months.isEmpty())
    }

    @Test
    fun `dix annees bien remplies`() {
        // 3 650 jours, plus de 2 000 textes et 30 tags.
        lateinit var recaps: List<YearRecap>
        val reading = measureTimeMillis { recaps = FakeLife.of(10, texts = 200, tags = 30) }
        lateinit var ten: StoryTopics
        val counting = List(5) { measureTimeMillis { ten = StoryTopics.of(recaps) } }
        lateinit var text: String
        val asking = measureTimeMillis { text = ten.asked() }
        val telling = measureTimeMillis { ten.tell(FakeStoryteller.answer(text), keys = StoryRequest.keys(ten, parts)) }
        println("DIX ANS : ${ten.recap.days.size} jours, ${ten.recap.writings.size} textes, ${ten.recap.material.tagged.size} tags ; année par année $reading ms, tout $counting ms, demande $asking ms (${text.length} caractères), contrôle $telling ms")
        assertTrue("${ten.recap.writings.size}", ten.recap.writings.size >= 2_000)
        assertEquals(30, ten.recap.material.tagged.size)
        assertTrue(ten.classic().stories.size <= StoryRules.MOST)
        assertEquals("aucune année oubliée", 10, (checkNotNull(ten.topic("graphique:tout:annees")).scene as Scene.Bars).rows.size)
        assertTrue("$counting", counting.min() < 5_000)
    }
}
