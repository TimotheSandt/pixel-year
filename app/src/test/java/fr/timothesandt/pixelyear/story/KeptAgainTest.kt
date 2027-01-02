package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.ScoredDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

/** Un récap accepté, gardé puis relu, et les phrases que le contrôle ou les calculs rendaient fausses. */
class KeptAgainTest {
    private val year = FakeYear.full()
    private val first = FakeYear.first
    private fun day(number: Int) = first.plusDays(number.toLong())
    private fun recap(records: List<DayRecord>, periods: List<PeriodRecord> = emptyList(), today: LocalDate = LocalDate.of(2026, 12, 31), cities: Map<String, Set<LocalDate>> = emptyMap()) =
        YearRecap.of(FakeYear.source(records, today, periods), emptyList(), cities)
    private fun record(number: Int, score: Int?, text: String? = null, vararg tags: TagEntity, starred: Boolean = false) =
        DayRecord(DayEntity(day(number), score, text, starred), emptyList(), tags = tags.toList())
    private fun json(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    private fun again(told: Telling, of: StoryTopics = year, trusted: Boolean = false) = of.tell(told.text, trusted)

    @Test
    fun `dix constats aux longues cles restent des appuis une fois gardes`() {
        val numbers = year.findings.sortedByDescending { it.key.length }.take(10).map { it.number }
        val told = year.tell("## Un titre\nTout semble lié.\n[jours:${numbers.joinToString()}]")
        assertEquals(10, told.stories.filterIsInstance<YearStory.Written>().single().support.size)
        assertEquals(told.stories, again(told).stories)
    }

    @Test
    fun `une story sans titre n'est pas avalee par celle de l'app qui la precede`() {
        val long = "Un titre bien trop long pour tenir en haut d’une story, et qui continue encore"
        val told = year.tell("[graphique:mois]\n\n## $long\nTout semble lié.\n[jours:annee]\n\n[graphique:semaine]\nUne semaine ordinaire, peut-être.")
        assertEquals(listOf("graphique:mois", "texte:annee", "graphique:semaine", "fin"), told.stories.map { it.key })
        assertEquals(told.stories, again(told).stories)
        // Un récap gardé avant que le début d'une story soit marqué.
        val old = year.tell("[graphique:mois]\n\nTout semble lié.\n[jours:annee]\n\n[graphique:semaine]\nUne semaine ordinaire, peut-être.")
        assertEquals(told.stories, old.stories)
        assertEquals("collée au repère, c'est sa phrase", "Tout semble lié.", year.tell("[graphique:mois]\nTout semble lié.\n[jours:annee]").phrases["graphique:mois"])
    }

    @Test
    fun `tout recap accepte se relit a l'identique`() = relit(year, 3_000)

    @Test
    fun `de meme pour un mois et depuis le debut`() {
        relit(StoryTopics.of(YearMonth.of(2026, 5), year.recap), 1_500)
        relit(StoryTopics.of(FakeLife.of(3)), 500)
    }

    private fun relit(year: StoryTopics, times: Int) {
        val random = Random(12)
        val starts = listOf("", "", "", "# ", "#1 ", "- ", "* ", "> ", "**Là** ", "--- ", "``` ", "[bidon] ", "<b>", "Question ")
        val words = "calme doux vif lent clair pâle bref vaste nu rond plein creux léger tiède souple franc discret ample".split(' ')
        fun phrase(most: Int) = starts.random(random) + List(2 + random.nextInt(most)) { words.random(random) }.joinToString(" ") + listOf(".", " ?", " :", " **", " __x__", "", " ## fin", " [", ".\n\nPuis.").random(random)
        var kept = 0
        repeat(times) {
            val stories = List(1 + random.nextInt(14)) {
                if (random.nextBoolean()) {
                    """{"id":"${year.topics.random(random).id}","phrase":${if (random.nextInt(3) == 0) "null" else json(phrase(5))}}"""
                } else {
                    val title = listOf(null, "Question", "question :", phrase(3), phrase(3), phrase(30)).random(random)
                    val support = List(1 + random.nextInt(10)) { year.findings.random(random).number }
                    """{"titre":${title?.let(::json)},"texte":${json(phrase(12))},"constats":$support,"chiffre":${year.findings.random(random).number.takeIf { random.nextBoolean() }}}"""
                }
            }
            val answer = """{"stories":[${stories.joinToString(",")}],"question":${if (random.nextBoolean()) "null" else json(phrase(4) + " ?")}}"""
            listOf(false, true).forEach { trusted ->
                val told = year.tell(answer, trusted)
                if (told.text == null) return@forEach
                kept++
                assertEquals(answer + "\n\n" + told.text, told.stories, again(told, year, trusted).stories)
                assertEquals("corrigé sans rien changer", told.stories, year.tell(KeptText.write(checkNotNull(KeptText.read(told.text))), trusted).stories)
            }
        }
        assertTrue("$kept", kept > times)
    }

    @Test
    fun `une citation gardee reste celle de sa journee, de son moment ou de sa periode`() {
        val before = StoryTopics.of(recap(List(8) { record(it, 50 + it, if (it == 7) "Le lac était gelé, enfin." else null) }))
        val keys = StoryRequest.keys(before, ReportPart.entries.toSet())
        val told = before.tell("[citation:1]\nUn souvenir de glace, peut-être.", keys = keys)
        fun Telling.shown() = stories.filterIsInstance<YearStory.Classic>().first().let { (it.topic.scene as Scene.Words).text to it.phrase }
        assertEquals("Le lac était gelé, enfin." to "Un souvenir de glace, peut-être.", told.shown())
        // Une meilleure journée, avec son texte, prend le premier rang.
        val after = StoryTopics.of(recap(List(8) { record(it, 50 + it, if (it == 7) "Le lac était gelé, enfin." else null) } + record(9, 95, "Une fête jusqu’au matin.")))
        assertEquals(told.shown(), after.tell(told.text).shown())
        assertEquals("l'ordre de la demande, pas celui d'aujourd'hui", told.shown(), after.tell("[citation:1]\nUn souvenir de glace, peut-être.", keys = keys).shown())
        assertEquals("un texte non coché n'a pas été envoyé", Refusal.UNKNOWN_STORY, before.tell("[citation:1]\n\n[graphique:annee]\nCalme.", keys = StoryRequest.keys(before, setOf(ReportPart.FIGURES))).refused.single().why)
        assertTrue("le rang reste ce que l'IA lit", "- citation:1 : " in checkNotNull(StoryRequest.of(before, ReportPart.entries.toSet(), StoryFormat.LINES)))
    }

    @Test
    fun `l'annee et le bareme ne sont pas des chiffres inventes`() {
        fun why(text: String) = year.tell("## Un titre\n$text\n[jours:annee]").refused.singleOrNull()?.why
        val average = checkNotNull(year.finding("annee")?.fact).value
        assertNull(why("Ton année 2026 semble calme."))
        assertNull(why("Une moyenne de $average sur 10, sans doute ordinaire."))
        assertEquals("une autre année", Refusal.WRONG_NUMBER, why("Ton année 2024 semble calme."))
        assertEquals("dix jours ne sont pas le barème", Refusal.WRONG_NUMBER, why("Sur 10 jours, tout semble calme."))
        assertEquals(Refusal.WRONG_NUMBER, why("Peut-être $average jours sur 10 jours."))
    }

    @Test
    fun `sans un tag, ou avec une negation, le sens ne se juge pas`() {
        fun why(text: String) = year.tell("[graphique:tag:1]\n$text").refused.singleOrNull()?.why
        assertNull(why("Sans « Randonnée », tes journées semblent plus lourdes."))
        assertNull(why("Ces journées ne semblent pas plus lourdes."))
        assertNull(why("Avec moins de sorties, tout semble plus lourd."))
        assertEquals(Refusal.WRONG_WAY, why("Ces journées semblent plus lourdes."))
    }

    @Test
    fun `une phrase peut reprendre ce que dit la citation affichee`() {
        val topics = StoryTopics.of(recap(List(8) { record(it, 50 + it, if (it == 7) "Camille a couru 42 kilomètres en mars." else null) }))
        val id = topics.topics.first { it.quote != null }.id
        assertEquals("Camille et ses 42 kilomètres, en mars.", topics.tell("[$id]\nCamille et ses 42 kilomètres, en mars.").phrases[id])
        assertEquals(Refusal.UNKNOWN_NAME, topics.tell("[$id]\nCe jour-là, Paul semble loin.").refused.single().why)
    }

    @Test
    fun `deux annees se comparent sur leurs dates communes`() {
        val now = List(200) { record(it, 60) }
        // L'an dernier, le journal a commencé le 1er mai : la moyenne de mai à juillet.
        val before = List(150) { ScoredDay(LocalDate.of(2025, 5, 1).plusDays(it.toLong()), 50) }
        val topics = StoryTopics.of(recap(now.mapIndexed { i, it -> if (i < 120) it.copy(day = it.day.copy(globalScore = 20)) else it }, today = day(199)), before = before)
        val topic = checkNotNull(topics.topic("graphique:annee-avant"))
        assertEquals("seulement depuis le 1er mai", Scene.Versus(Scene.Side(50, "2025"), Scene.Side(60, "2026")), topic.scene)
        assertEquals("Les deux années sont comparées du 1er mai au 19 juillet.", topic.note)
    }

    @Test
    fun `loin de chez soi ne compte pas les jours passes aussi chez soi`() {
        val home = (0L..29L).map(first::plusDays).toSet()
        val away = (25L..36L).map(first::plusDays).toSet()
        val topics = StoryTopics.of(recap(List(37) { record(it, if (it >= 30) 80 else 50) }, cities = mapOf("Lyon" to home, "Annecy" to away)))
        val fact = checkNotNull(topics.topic("graphique:endroits")).facts.single { it.label.startsWith("loin") }
        assertEquals(Fact("8,0", "loin de Lyon, sur 7 jours", ReportPart.CITIES), fact)
    }

    @Test
    fun `une periode citee a sa veille, son lendemain et tous ses jours`() {
        val stage = PeriodRecord(PeriodEntity(3, day(10), day(13), 62, "Quatre jours au bord de la mer.", manuallyMemorable = true))
        val topics = StoryTopics.of(recap(List(10) { record(it, 40 + it) } + record(14, 77), listOf(stage)))
        val topic = checkNotNull(topics.topic("citation:periode-3"))
        assertEquals(listOf(Fact("4,9", "la veille"), Fact("7,7", "le lendemain")), topic.facts)
        assertEquals((10..13).map(::day), topic.dates)
    }

    @Test
    fun `le seul mois sans un tag l'est pour tous les mois`() {
        val tag = TagEntity(1, "Piano")
        // Janvier sans, février, mars et avril avec. Mai n'a que deux jours, sans non plus.
        fun topics(days: Int) = StoryTopics.of(recap(List(days) { record(it, if (it < 31) 80 else 50, null, *if (it in 31..119 && it % 4 == 0) arrayOf(tag) else emptyArray()) }, today = day(days - 1)))
        assertNotNull(topics(120).finding("mois.1.sans.1"))
        assertNull(topics(122).finding("mois.1.sans.1"))
    }

    @Test
    fun `deux tags ensemble - une moyenne sur les seuls jours notes, et cinq au moins`() {
        val (a, b) = TagEntity(1, "Amis") to TagEntity(2, "Musique")
        fun topics(rated: Int) = StoryTopics.of(recap(List(60) { if (it < 8) record(it, if (it < rated) 80 else null, null, a, b) else record(it, 50) }))
        assertNull(topics(4).finding("ensemble.1-2"))
        assertNull(topics(4).topics.find { it.id.startsWith("graphique:ensemble") })
        assertTrue(checkNotNull(topics(6).finding("ensemble.1-2")).text, "6 jours notés" in checkNotNull(topics(6).finding("ensemble.1-2")).text)
    }

    @Test
    fun `ce qui n'a pas ete choisi ne se dit pas voulu`() {
        fun title(starred: Boolean) = StoryTopics.of(recap(List(10) { record(it, if (it < 2) 95 else 50, null, starred = starred && it < 2) })).topic("graphique:memorables")?.title
        assertEquals("Ce qui sort du lot", title(starred = false))
        assertEquals("Ce que tu as voulu garder", title(starred = true))
    }

    @Test
    fun `les accords avec zero, un, un et demi et deux`() {
        // Basse, puis revenue en [gaps] jours.
        fun back(vararg gaps: Int): StoryTopics {
            val scores = gaps.flatMap { gap -> listOf(10) + List(gap - 1) { 45 } + listOf(90, 90, 90) }
            return FakeYear.simple(scores)
        }
        fun label(topics: StoryTopics) = checkNotNull(topics.topic("graphique:remontee")).let { it.facts.first() to it.summary }
        assertEquals("jour en moyenne", label(back(1, 1, 1)).first.label.take(15))
        assertTrue(label(back(1, 2, 1, 2)).let { (fact, summary) -> fact.value == "1,5" && fact.label.startsWith("jour en") && "1,5 jour en" in summary })
        assertEquals("jours en moyenne", label(back(2, 2, 2)).first.label.take(16))
        assertFalse("le cœur de la nuit" in YEAR_WITH_NIGHTS.findings.joinToString { it.text } + YEAR_WITH_NIGHTS.topics.flatMap { it.facts }.joinToString { it.label })
        assertTrue(YEAR_WITH_NIGHTS.findings.any { "Moments notés au cœur de la nuit" in it.text })
        val all = listOf(year, YEAR_WITH_NIGHTS, back(1, 1, 1), back(1, 2, 1, 2), FakeYear.simple(listOf(75, 50, 50, 50, 20)), FakeYear.simple(List(70) { if (it % 2 == 0) 75 else 20 }))
        all.flatMap { topics -> topics.topics.flatMap { it.facts } }.forEach { fact ->
            val value = fact.value.replace(',', '.').toDoubleOrNull() ?: return@forEach
            if (value < 2) assertFalse("${fact.value} ${fact.label}", Regex("^(?:jours|journées|nuits|photos|tags|périodes|souvenirs|séries|mois mieux notés|d’entre eux notés)(?! à| entre| sous 3,5$)").containsMatchIn(fact.label))
        }
        all.flatMap { it.findings }.forEach { assertFalse(it.text, Regex("""(?<![\d,])[01](?:,\d)? (?:jours|journées|moments|périodes)(?!,)""").containsMatchIn(it.text)) }
    }

    private companion object {
        /** Des moments à toute heure. */
        val YEAR_WITH_NIGHTS: StoryTopics = FakeYear.withMoments()
    }
}
