package fr.timothesandt.pixelyear.report

import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.TagGap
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
import java.io.File
import java.time.LocalDate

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

    private fun recap(vararg days: Triple<Int, Int, String?>) = YearRecap.of(
        YearSource(
            2026, days.map { (day, score, text) -> DayRecord(DayEntity(LocalDate.of(2026, 1, 1).plusDays(day.toLong()), score, text), emptyList()) },
            MemorableThresholds(), 2026, emptyList<CriterionEntity>(), emptyList(), LocalDate.of(2026, 12, 31),
        ),
        emptyList(),
    )
    private val year = recap(Triple(0, 95, "Mariage de Lina !"), Triple(3, 5, "Papi est mort."), Triple(40, 50, "Rien"), Triple(41, 52, null))

    private fun write(answer: (String) -> String, recap: YearRecap = year): FakeWriter {
        val fake = FakeWriter(answer)
        phone.open = { fake }
        runBlocking { phone.write(recap).join() }
        assertEquals("la mémoire est toujours rendue", 1, fake.closed)
        return fake
    }

    @Test
    fun `l'IA relie les phrases, l'app cite les textes, sans jamais les lui montrer`() {
        val fake = write(FakeWriter.COPY)
        val answer = checkNotNull(app.reports.incoming.value[2026])
        assertEquals(2026 to ReportAuthor.PHONE, answer.year to answer.author)
        assertTrue(answer.text, "4 journées sur 365" in answer.text && "5,1 sur 10" in answer.text)
        assertTrue("une page non confiée garde les phrases de l'app", "2 journées sortent du lot, dans l’ordre de l’année." in answer.text)
        assertTrue(answer.text, answer.text.endsWith("Le 1er janvier, 9,5 : « Mariage de Lina ! »\n\nLe 4 janvier, 0,5 : « Papi est mort. »"))
        assertFalse("aucun crochet ne reste", '[' in answer.text || ']' in answer.text)
        assertEquals("une fois chacun", 2, Regex("Lina|Papi").findAll(answer.text).count())
        assertTrue(fake.asked.none { "Lina" in it || "Papi" in it || "Rien" in it })
    }

    @Test
    fun `une page refusee deux fois garde les phrases de l'app`() {
        fun tag(id: Long, name: String, with: Int) = TagEntity(id, name) to TagGap(id, 9, with, 60)
        val tagged = year.copy(pages = year.pages + RecapPage.Tags(listOf(tag(1, "Plage", 80), tag(2, "Foot", 75)), emptyList()))
        val fake = write({ if ("« Plage »" in it) "Une année de rêve avec Lina." else it }, tagged)
        assertEquals("la page des tags est demandée deux fois", 2, fake.asked.count { "« Plage »" in it })
        val text = checkNotNull(app.reports.incoming.value[2026]).text
        assertFalse("rêve" in text)
        assertTrue(text, text.endsWith("Les journées avec « Plage » ont en moyenne 2,0 points de plus que les autres."))
    }

    @Test
    fun `rien de sur, panne - aucun rapport, et la raison`() {
        write({ "Bravo, tu as eu 12 belles journées !" })
        assertEquals(AiState.Idle(AiFailed(AiFailure.NOTHING_SURE), 2026), phone.state.value)
        phone.open = { error("mémoire") }
        runBlocking { phone.write(year).join() }
        assertEquals(AiState.Idle(AiFailed(AiFailure.BROKEN), 2026), phone.state.value)
        assertEquals(emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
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
        assertEquals(emptyMap<Int, Reports.Answer>(), app.reports.incoming.value)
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

    @Test
    fun `des textes demesures ne sont jamais coupes au milieu`() {
        val long = "a".repeat(9_000)
        write(FakeWriter.COPY, recap(Triple(0, 95, long + "1"), Triple(1, 96, long + "2"), Triple(2, 97, long + "3"), Triple(3, 5, "Court")))
        val text = checkNotNull(app.reports.incoming.value[2026]).text
        assertTrue(text.length <= YearReportEntity.LONGEST)
        assertEquals(listOf("1", "2"), Regex("a(\\d) »").findAll(text).map { it.groupValues[1] }.toList())
        assertTrue("« Court »" in text)
    }
}
