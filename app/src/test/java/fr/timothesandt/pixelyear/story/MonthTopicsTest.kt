package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.StoryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class MonthTopicsTest {
    private val march = YearMonth.of(2026, 3)
    private val all = ReportPart.entries.toSet()
    private fun on(month: Int, day: Int) = LocalDate.of(2026, month, day)
    private fun month(records: List<DayRecord>, month: YearMonth = march, today: LocalDate = LocalDate.of(month.year + 1, 1, 1), periods: List<PeriodRecord> = emptyList(), before: List<ScoredDay> = emptyList()) =
        StoryTopics.of(month, FakeLife.recaps(records, today, periods).first { it.year == month.year }, before)
    private fun days(month: Int, scores: List<Int>) = scores.mapIndexed { i, score -> FakeLife.day(on(month, i + 1), score) }
    private fun StoryTopics.ids() = topics.map { it.id }
    private fun StoryTopics.asked(parts: Set<ReportPart> = all, format: StoryFormat = StoryFormat.LINES) = checkNotNull(StoryRequest.of(this, parts, format))

    /** Mars plein : un tag qui va avec de bonnes journées, des textes, des photos, deux villes, et février plus bas. */
    private val full: StoryTopics = run {
        val february = List(28) { FakeLife.day(on(2, it + 1), 30 + it % 9, if (it == 5) "Un texte de février, avec Basile." else null, FakeLife.piano) }
        val own = List(31) { i ->
            val good = i % 3 == 0
            FakeLife.day(on(3, i + 1), if (i == 9) 95 else if (i == 20) 12 else if (good) 75 + i % 5 else 50 + i % 7, when (i) {
                9 -> "Le lac enfin, avec Camille."
                20 -> "Rien ne va, la pluie toute la journée."
                14 -> "Semis de tomates au jardin."
                else -> null
            }, *if (good) arrayOf(FakeLife.garden) else emptyArray(), starred = i == 14)
        }
        val april = List(30) { FakeLife.day(on(4, it + 1), 60, if (it == 0) "Un poisson d’avril de Gaspard." else null, FakeLife.piano) }
        val photos = List(6) { PhotoEntity(it + 1L, on(3, 5 + it), "00000000-0000-0000-0000-%012d.jpg".format(it + 1)) } + PhotoEntity(9, on(4, 2), "00000000-0000-0000-0000-000000000009.jpg")
        val cities = mapOf("Lyon" to (1..20).map { on(3, it) }.toSet(), "Annecy" to (21..31).map { on(3, it) }.toSet(), "Nantes" to (1..30).map { on(4, it) }.toSet())
        StoryTopics.of(march, FakeLife.recaps(february + own + april, on(6, 1), photos = photos, cities = cities).single())
    }

    @Test
    fun `quatre jours notes - rien, cinq - trois stories au moins`() {
        val few = month(days(3, listOf(50, 60, 70, 80)))
        assertFalse(few.isEnough)
        assertEquals(Lack.FEW_DAYS, few.lack)
        assertEquals(emptyList<YearStory>(), few.classic().stories)
        assertNull(StoryRequest.of(few, all, StoryFormat.JSON))
        val five = month(days(3, listOf(50, 60, 70, 80, 90)))
        assertNull(five.lack)
        assertEquals(listOf("graphique:mensuel:pixels", "graphique:mensuel:extremes", "fin"), five.classic().stories.map { it.key })
    }

    @Test
    fun `mois vide, ou a venir`() {
        listOf(month(days(5, List(20) { 50 })), month(days(3, List(20) { 50 }), YearMonth.of(2026, 9), today = on(4, 1))).forEach {
            assertFalse(it.isEnough)
            assertEquals(Lack.FEW_DAYS, it.lack)
            assertTrue(it.recap.days.isEmpty())
        }
    }

    @Test
    fun `toutes notes egales - aucune meilleure, et trois stories quand meme`() {
        val flat = month(days(3, List(12) { 60 }))
        assertEquals(listOf("graphique:mensuel:pixels", "graphique:mensuel:suivi"), flat.ids())
        assertEquals(StoryRules.MONTH_FEWEST, flat.classic().stories.size)
        assertFalse(Regex("meilleur|plus (?:haut|bas|dur)").containsMatchIn(flat.asked().substringAfter("STORIES DE L’APP")))
        assertEquals("rien d'extrême", emptySet<String>(), month(List(12) { FakeLife.day(on(3, it + 1), 60, "Une journée comme hier.") }).essential)
    }

    @Test
    fun `egalites nommees, et jamais une meilleure journee quand elles sont plusieurs`() {
        val tied = month(days(3, listOf(80, 50, 80, 50, 80, 20, 60)))
        val rows = (checkNotNull(tied.topic("graphique:mensuel:extremes")).scene as Scene.Tiles).rows
        assertEquals("Les 1er, 3 et 5 mars", rows.first().title)
        assertEquals("Vendredi 6 mars", rows.last().title)
        assertEquals("Note maximale, 8,0, à égalité : les 1er, 3 et 5 mars.", tied.finding("mensuel.haut")?.text)
        fun why(text: String, key: String) = tied.tell("## Un titre\n$text\n[jours:$key]").refused.singleOrNull()?.why
        assertEquals(Refusal.WRONG_RANK, why("Ta meilleure journée semble douce.", "mensuel.haut"))
        assertNull(why("Ta journée la plus basse semble loin.", "mensuel.bas"))
    }

    @Test
    fun `fevrier bissextile - vingt-neuf jours, et le 1er mars n'y est pas`() {
        val leap = YearMonth.of(2028, 2)
        val records = List(40) { FakeLife.day(LocalDate.of(2028, 2, 1).plusDays(it.toLong()), 50 + it % 5) }
        val topics = month(records, leap)
        assertEquals(29, topics.recap.days.size)
        assertEquals(LocalDate.of(2028, 2, 29), topics.recap.lastDay)
        assertEquals("29 jours, un par un", topics.topic("graphique:mensuel:pixels")?.title)
        assertEquals(Scene.Pixels(52, leap), topics.topic("graphique:mensuel:pixels")?.scene)
    }

    @Test
    fun `le mois d'avant - seulement s'il a assez de jours, et un ecart seulement s'il tient`() {
        fun compared(february: List<Int>, march: List<Int>) = month(days(2, february) + days(3, march))
        assertNull("mois d'avant absent", month(days(3, List(20) { 50 + it })).topic("graphique:mensuel:moyenne"))
        assertNull("quatre jours en février", compared(List(4) { 20 }, List(20) { 70 + it % 3 }).topic("graphique:mensuel:moyenne"))
        val net = compared(List(28) { 30 + it % 9 }, List(31) { 70 + it % 9 })
        assertTrue(checkNotNull(net.topic("graphique:mensuel:moyenne")).facts.any { it.label == "d’un mois à l’autre" })
        assertTrue("L’écart est net." in checkNotNull(net.finding("mensuel.avant")).text)
        val unsure = checkNotNull(compared(List(28) { if (it % 2 == 0) 20 else 80 }, List(31) { if (it % 2 == 0) 27 else 88 }).topic("graphique:mensuel:moyenne"))
        assertNotNull(unsure.note)
        assertFalse(unsure.facts.any { it.label == "d’un mois à l’autre" })
        // Janvier se compare à décembre, qui est dans l'autre année.
        val december = List(31) { ScoredDay(LocalDate.of(2025, 12, 1).plusDays(it.toLong()), 30 + it % 9) }
        val january = month(days(1, List(31) { 70 + it % 9 }), YearMonth.of(2026, 1), before = december)
        assertEquals("Décembre, puis janvier", january.topic("graphique:mensuel:moyenne")?.title)
    }

    @Test
    fun `une periode a cheval est dans les deux mois, avec tout son texte`() {
        val trip = PeriodRecord(PeriodEntity(7, on(3, 28), on(4, 3), 80, "Une semaine en bateau, du port au large.", manuallyMemorable = true))
        val records = days(3, List(20) { 50 + it }) + days(4, emptyList()) + List(20) { FakeLife.day(on(4, 5 + it), 50 + it) }
        listOf(march to (28..31).map { on(3, it) }, YearMonth.of(2026, 4) to (1..3).map { on(4, it) }).forEach { (month, inside) ->
            val topics = month(records, month, periods = listOf(trip))
            val finding = checkNotNull(topics.finding("mots.periode-7"))
            assertEquals("Une semaine en bateau, du port au large.", finding.words?.text)
            assertEquals("Du 28 mars au 3 avril, 8,0", finding.words?.head)
            assertEquals("seulement ses jours de ce mois", inside, finding.dates)
            assertEquals(setOf("periode-7"), topics.recap.writings.map { it.id }.toSet())
            assertTrue("periode-7" in topics.essential)
        }
        assertTrue(month(records + days(6, List(9) { 50 }), YearMonth.of(2026, 6), periods = listOf(trip)).recap.writings.isEmpty())
    }

    @Test
    fun `un mois plein - ses sujets, six stories au plus, et rien que trente jours ne permettent`() {
        assertEquals(
            listOf("pixels", "extremes", "moyenne", "tag:2", "endroits").map { "graphique:mensuel:$it" } + listOf("photos:mensuel", "graphique:mensuel:memorables", "citation:jour-2026-03-10", "citation:jour-2026-03-21", "citation:jour-2026-03-15"),
            full.ids(),
        )
        val stories = full.classic().stories
        assertEquals(StoryRules.MONTH_MOST, stories.size)
        assertEquals(listOf("graphique:mensuel:pixels", "graphique:mensuel:extremes", "graphique:mensuel:moyenne", "graphique:mensuel:tag:2", "citation:jour-2026-03-10", "fin"), stories.map { it.key })
        val told = (full.topics.map { "${it.title} ${it.summary} ${it.note} ${it.facts}" } + full.findings.map { it.text }).joinToString("\n").lowercase()
        listOf("meilleur mois", "saison", "printemps", "semaine type", "de l’année", "dans l’année").forEach { assertFalse(it, it in told) }
        full.topics.forEach { topic ->
            assertTrue(topic.id, topic.dates.isNotEmpty() && topic.dates.all { YearMonth.from(it) == march } && topic.dates == topic.dates.distinct().sorted())
            assertTrue(topic.id, topic.facts.size <= 4)
        }
        assertEquals((1..full.findings.size).toList(), full.findings.map { it.number })
        assertEquals(full.findings.size, full.findings.map { it.key }.distinct().size)
    }

    @Test
    fun `rien d'avril ni de fevrier n'est dans mars`() {
        val text = full.asked()
        listOf("Gaspard", "poisson", "Basile", "Nantes", "Piano", "avril").forEach { assertFalse(it, it in text) }
        listOf("Camille", "tomates", "Jardin", "Annecy").forEach { assertTrue(it, it in text) }
        assertTrue(full.recap.days.keys.all { YearMonth.from(it) == march })
        assertTrue(checkNotNull(full.recap.data).days.keys.all { YearMonth.from(it) == march })
        assertEquals(6, full.recap.photos.values.sumOf { it.size })
        assertNull("retrouvée par son nom non plus", full.topic("citation:jour-2026-04-01"))
        val april = StoryTopics.of(YearMonth.of(2026, 4), FakeLife.recaps(List(30) { FakeLife.day(on(4, it + 1), 60, if (it == 0) "Un poisson d’avril de Gaspard." else null) }, on(6, 1)).single())
        assertEquals("un récap de mars relu en avril n'y trouve aucun appui", Refusal.NO_SUPPORT, april.tell("## A\nTout semble doux.\n[jours:mots.jour-2026-03-10]").refused.single().why)
    }

    @Test
    fun `ce qui n'est pas coche ne part pas`() {
        mapOf("Jardin" to ReportPart.TAGS, "Annecy" to ReportPart.CITIES, "Lyon" to ReportPart.CITIES, "Camille" to ReportPart.TEXTS, "la pluie" to ReportPart.TEXTS).forEach { (word, part) ->
            StoryFormat.entries.forEach { assertFalse("$word sans ${part.name}", word in full.asked(all - part, it)) }
            assertTrue("$word avec ${part.name}", word in full.asked(setOf(ReportPart.FIGURES, part)))
        }
    }

    @Test
    fun `la demande parle du mois, et donne un exemple qui est dans sa liste`() {
        StoryFormat.entries.forEach { format ->
            val text = full.asked(format = format)
            assertTrue(text, text.startsWith("Raconte mon mois de mars 2026 en stories, d’après mon journal."))
            assertTrue("Entre 3 et 5 stories : moins si le mois a peu à dire" in text && "ce qui ressort du mois." in text)
            assertFalse("graphique:annee" in text || "année" in text)
            assertTrue("graphique:mensuel:pixels" in text)
        }
        val august = month(days(8, List(10) { 50 + it }), YearMonth.of(2026, 8), today = on(8, 12)).asked()
        assertTrue(august, august.startsWith("Raconte mon mois d’août 2026") && "Le mois n’est pas fini : il est compté jusqu’au 12 août." in august)
    }

    @Test
    fun `une IA qui suit la demande est gardee, peut nommer le mois, et se relit`() {
        val told = full.tell(FakeStoryteller.answer(full.asked()), keys = StoryRequest.keys(full, all))
        assertEquals(StoryRules.MONTH_MOST, told.stories.size)
        assertEquals(told.stories, full.tell(told.text).stories)
        fun why(text: String) = full.tell("## Un titre\n$text\n[jours:mensuel.tag.2]").refused.singleOrNull()?.why
        assertNull("le mois dont on parle", why("Ton mois de mars 2026 semble doux."))
        assertEquals("pas un autre", Refusal.WRONG_NUMBER, why("Avril semble doux."))
        assertEquals(Refusal.WRONG_WAY, full.tell("[graphique:mensuel:tag:2]\nCes journées semblent plus lourdes.").refused.single().why)
        assertEquals(Refusal.WRONG_WAY, why("Ces journées semblent plus lourdes."))
    }

    @Test
    fun `la page de detail marche sur un mois`() {
        val detail = full.recap.detailOf(YearStory.Classic(checkNotNull(full.topic("graphique:mensuel:pixels"))))
        assertEquals(31, detail.dates.size)
        assertEquals(31, detail.months[2].days)
        assertEquals(1, detail.months.count { it.days > 0 })
        assertTrue(detail.years.isEmpty())
        assertEquals(listOf("Jardin"), detail.tags.map { it.tag.name })
    }
}
