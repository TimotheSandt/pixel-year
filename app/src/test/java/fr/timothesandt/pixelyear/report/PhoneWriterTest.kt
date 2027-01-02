package fr.timothesandt.pixelyear.report

import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.classic
import fr.timothesandt.pixelyear.story.tell
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowStatFs

@RunWith(AndroidJUnit4::class)
class PhoneWriterTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val phone = app.phoneWriter
    private val file = File(app.cacheDir, "bon.litertlm").apply { writeBytes(ByteArray(1_000) { 7 }) }

    @Before
    fun setUp() {
        phone.isSupported = true
        phone.model.expect(file)
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        runBlocking { phone.model.import(file.toUri()).join() }
    }

    @After
    fun tearDown() = app.database.close()

    private val beach = TagEntity(1, "Plage")
    private val foot = TagEntity(2, "Foot")
    private fun topics(vararg days: Triple<Int, Int, String?>) = StoryTopics.of(
        YearRecap.of(
            YearSource(
                2026, days.map { (day, score, text) -> DayRecord(DayEntity(LocalDate.of(2026, 1, 1).plusDays(day.toLong()), score, text), emptyList(), tags = if (score == 80) listOf(beach) else if (score == 75) listOf(foot) else emptyList()) },
                MemorableThresholds(), 2026, emptyList<CriterionEntity>(), emptyList(), LocalDate.of(2026, 12, 31),
            ),
            emptyList(),
        ),
    )
    private val year = topics(Triple(0, 95, "Mariage de Lina !"), Triple(3, 5, "Papi est mort ce matin."), Triple(40, 50, "Rien"), Triple(41, 52, null), Triple(42, 53, null))
    private val tagged = topics(*Array(40) { Triple(it * 2, if (it == 1) 97 else if (it == 3) 5 else if (it % 4 == 0) 80 else if (it % 4 == 2) 75 else 40 + it % 3, null) })

    private fun write(answer: (String) -> String, topics: StoryTopics = year): FakeWriter {
        val fake = FakeWriter(answer)
        phone.open = { fake }
        runBlocking { phone.write(topics).join() }
        assertEquals("la mémoire est toujours rendue", 1, fake.closed)
        return fake
    }

    @Test
    fun `l'IA relie les phrases, l'app les pose sur ses stories, sans jamais lui montrer un texte`() {
        val fake = write(FakeWriter.COPY)
        val answer = checkNotNull(app.reports.incoming.value["2026"])
        assertEquals("2026" to ReportAuthor.PHONE, answer.scope to answer.author)
        val told = year.tell(answer.text, trusted = true)
        assertEquals("les stories et l'ordre sont ceux de l'app", year.classic().stories.map { it.key }, told.stories.map { it.key })
        val phrase = told.phrases.getValue("graphique:annee")
        assertTrue(phrase, "5 journées sur 365" in phrase && "5,1 sur 10" in phrase)
        assertFalse("aucun crochet ne reste", '[' in phrase || ']' in phrase)
        assertTrue(fake.asked.none { "Lina" in it || "Papi" in it || "Rien" in it })
        assertFalse("un texte de la personne reste dans sa journée", "Lina" in answer.text)
    }

    @Test
    fun `un passage refuse deux fois laisse sa story sans phrase`() {
        val fake = write({ if ("« Plage »" in it) "Une année de rêve avec Lina." else it }, tagged)
        assertEquals("refusé, redemandé une fois", 2, fake.asked.count { "« Plage »" in it })
        val told = tagged.tell(checkNotNull(app.reports.incoming.value["2026"]).text, trusted = true)
        assertEquals(setOf("graphique:annee"), told.phrases.keys)
        assertFalse("rêve" in told.text.orEmpty())
    }

    @Test
    fun `rien de sur, trop peu, panne - aucun rapport, et la raison`() {
        write({ "Bravo, tu as eu 12 belles journées !" })
        assertEquals(AiState.Idle(AiFailed(AiFailure.NOTHING_SURE), "2026"), phone.state.value)
        phone.open = { error("mémoire") }
        runBlocking { phone.write(year).join() }
        assertEquals(AiState.Idle(AiFailed(AiFailure.BROKEN), "2026"), phone.state.value)
        runBlocking { phone.write(topics(Triple(0, 50, null), Triple(1, 90, null))).join() }
        assertEquals(AiState.Idle(AiFailed(AiFailure.TOO_LITTLE), "2026"), phone.state.value)
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `une phrase dont les chiffres ont change quitte sa story`() {
        write(FakeWriter.COPY, tagged)
        val text = checkNotNull(app.reports.incoming.value["2026"]).text
        assertEquals("rien n'a changé", text, tagged.withCurrentPhrases(text))
        val later = topics(*Array(41) { Triple(it * 2, if (it == 1) 97 else if (it == 3) 5 else if (it % 4 == 0) 80 else if (it % 4 == 2) 75 else 40 + it % 3, null) })
        val told = later.tell(later.withCurrentPhrases(text), trusted = true)
        assertEquals("une journée de plus change le compte, pas les tags", setOf("graphique:tag:1"), told.phrases.keys)
        assertEquals("un ancien rapport reste tel quel", "Une année.", later.withCurrentPhrases("Une année."))
    }

    @Test
    fun `annuler s'arrete apres la page en cours`() {
        val fake = FakeWriter {
            phone.cancel()
            assertTrue("cela se voit tout de suite", (phone.state.value as AiState.Writing).stopping)
            it
        }
        phone.open = { fake }
        runBlocking { phone.write(year).join() }
        assertEquals(1, fake.asked.size)
        assertEquals(1, fake.closed)
        assertEquals(AiState.Idle(), phone.state.value)
        assertEquals(emptyMap<String, Reports.Answer>(), app.reports.incoming.value)
    }

    @Test
    fun `annuler avant le depart ne laisse pas une attente sans fin`() {
        val later = StandardTestDispatcher()
        phone.scope = CoroutineScope(SupervisorJob() + later)
        phone.write(year)
        assertTrue(phone.state.value is AiState.Writing)
        phone.cancel()
        later.scheduler.advanceUntilIdle()
        assertEquals(AiState.Idle(), phone.state.value)
    }
}
