package fr.timothesandt.pixelyear.report

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.RecapEntity
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.online.FakeService
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.story.FakeStoryteller
import fr.timothesandt.pixelyear.story.StoryFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Les récaps qui se font seuls à la fin d'un mois ou d'une année. */
@RunWith(AndroidJUnit4::class)
class RecapsTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val recaps get() = app.recaps
    private var service: FakeService? = null

    @Before
    fun setUp() {
        at("2026-11-20T20:00")
        app.connections.vault.secret = { secret }
        // L'app était déjà là : novembre et la suite seront des nouvelles.
        runBlocking { recaps.check().join() }
        rate("2026-11-02", 6)
        rate("2026-12-01", 8)
    }

    @After
    fun tearDown() {
        service?.close()
        app.closeAfterWork()
    }

    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun at(time: String) {
        app.now = { LocalDateTime.parse(time) }
    }
    private fun rate(from: String, days: Int, text: String = "Texte") = runBlocking {
        repeat(days) { i -> LocalDate.parse(from).plusDays(i.toLong()).let { app.database.journalDao().saveDay(it, 30 + 7 * i % 60, "$text du $it.") } }
    }
    private fun check() = runBlocking { recaps.check().join() }
    private fun fresh() = recaps.fresh.value.map { it.key }
    private fun kept(key: String) = runBlocking { app.database.reportDao().observe(key).first() }
    private fun asked(i: Int) = JSONObject(checkNotNull(service).requests[i].body).getJSONArray("messages").getJSONObject(0).getString("content")

    private fun claude() {
        app.reports.setWriter(checkNotNull(app.connections.add(Provider.CLAUDE, "", "", "sk-fausse")))
        app.reports.consent()
        lateinit var fake: FakeService
        fake = FakeService(answer = {
            val asked = JSONObject(fake.requests.last().body).getJSONArray("messages").getJSONObject(0).getString("content")
            """{"content":[{"type":"text","text":${JSONObject.quote(FakeStoryteller.answer(asked))}}],"stop_reason":"end_turn","usage":{"input_tokens":3000,"output_tokens":2000}}"""
        })
        service = fake
        app.onlineWriter.gateway.open = fake::open
    }

    @Test
    fun `un mois fini est annonce une fois, et pas le passe a l'installation`() {
        assertEquals("rien du passé", emptyList<String>(), fresh())
        at("2026-12-01T09:00")
        check()
        assertEquals(listOf("2026-11"), fresh())
        recaps.dismiss()
        check()
        assertEquals("fermée, elle ne revient pas", emptyList<String>(), fresh())
    }

    @Test
    fun `plusieurs mois manques tiennent en une seule annonce, et un mois de quatre jours n'y est pas`() {
        rate("2027-01-04", 4)
        at("2027-02-03T09:00")
        check()
        assertEquals(listOf("2026-11", "2026-12", "2026"), fresh())
        assertEquals("Ton récap de 2026 est prêt", Recaps.textOf(app, recaps.fresh.value))
        assertEquals("2 récaps sont prêts", Recaps.textOf(app, recaps.fresh.value.take(2)))
        rate("2027-01-10", 1)
        check()
        assertTrue("cinq jours", "2027-01" in fresh())
    }

    @Test
    fun `une IA autorisee ecrit le dernier mois et la derniere annee, une fois, sans melanger les textes`() {
        claude()
        at("2027-01-01T09:00")
        check()
        assertEquals(2, checkNotNull(service).requests.size)
        assertEquals(listOf(null, ReportAuthor.API, ReportAuthor.API), listOf("2026-11", "2026-12", "2026").map { kept(it)?.author })
        assertTrue("« mon mois »", asked(0).startsWith("Raconte mon mois de décembre 2026"))
        assertTrue("Texte du 2026-12-03" in asked(0))
        assertFalse("rien de novembre", "Texte du 2026-11" in asked(0))
        assertTrue("l'année a tout", "Texte du 2026-11-03" in asked(1) && "Texte du 2026-12-03" in asked(1))
        check()
        assertEquals("pas deux fois", 2, checkNotNull(service).requests.size)
    }

    @Test
    fun `ce qui etait fini avant l'accord, ou corrige, ne se refait pas seul`() {
        at("2026-12-05T09:00")
        claude()
        check()
        assertEquals("novembre était fini", 0, checkNotNull(service).requests.size)
        runBlocking { app.database.reportDao().put(RecapEntity("2026-12", "Mes mots.", ReportAuthor.API, app.today(), edited = true)) }
        at("2027-01-01T09:00")
        check()
        assertEquals("seulement l'année", 1, checkNotNull(service).requests.size)
        assertEquals("Mes mots.", kept("2026-12")?.text)
    }

    @Test
    fun `un recap fait en cours d'annee se refait une fois finie`() {
        claude()
        at("2026-12-10T20:00")
        val during = runBlocking { checkNotNull(recaps.topics(RecapScope.Year(2026))) }
        assertEquals(Reports.Asked.STARTED, app.reports.ask(during, alone = true))
        runBlocking { app.onlineWriter.state.first { it is AiState.Idle } }
        runBlocking { assertEquals(Reports.Settled.KEPT, app.reports.settle(checkNotNull(app.reports.incoming.value["2026"]), during)) }
        at("2027-01-01T09:00")
        check()
        assertEquals("en cours, décembre, puis l'année finie", 3, checkNotNull(service).requests.size)
        assertEquals(LocalDate.of(2027, 1, 1), kept("2026")?.writtenOn)
    }

    @Test
    fun `IA coupee ou de l'app - rien ne part, les recaps sont quand meme prets`() {
        at("2027-01-01T09:00")
        app.onlineWriter.gateway.open = { error("connexion non prévue") }
        check()
        assertEquals(3, fresh().size)
        app.reports.setWriter(ReportWriter.APP)
        check()
        assertEquals(null, kept("2026"))
    }

    @Test
    fun `l'IA du telephone n'ecrit pas un mois`() {
        listOf(RecapScope.Month(YearMonth.of(2026, 12)) to false, RecapScope.Year(2026) to true, RecapScope.All to false).forEach { (about, can) -> assertEquals(about.key, can, app.reports.canWrite(about, ReportWriter.PHONE)) }
        assertTrue(app.reports.canWrite(RecapScope.All, ReportWriter.ONLINE))
        assertFalse(app.reports.canWrite(RecapScope.Year(2026), ReportWriter.NOBODY))
    }

    @Test
    fun `une periode a cheval est dans les deux mois, les mois et les annees prets sont listes`() {
        runBlocking { app.database.periodDao().save(PeriodEntity(0, LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 2), 70, "Chez les cousins."), emptyMap()) }
        at("2027-01-03T09:00")
        runBlocking {
            listOf(11, 12).forEach { month -> assertTrue("$month", checkNotNull(recaps.topics(RecapScope.Month(YearMonth.of(2026, month)))).recap.writings.any { it.text == "Chez les cousins." }) }
            assertEquals(listOf("2026", "2026-11", "2026-12"), recaps.ready().map { it.key })
        }
    }

    @Test
    fun `notification - une seule, et pas si elle est coupee`() {
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        at("2027-01-01T09:00")
        recaps.setNotice(false)
        runBlocking { recaps.announce() }
        assertEquals(0, shown.size())
        recaps.setNotice(true)
        runBlocking { recaps.announce() }
        assertEquals("Ton récap de 2026 est prêt", shown.allNotifications.single().extras.getString("android.title"))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { recaps.announce() }
        assertEquals("pas deux fois", 0, shown.size())
    }

    @Test
    fun `lu depuis la liste, un recap n'est plus annonce, ni ici ni par une notification`() {
        at("2027-01-01T09:00")
        check()
        recaps.open(RecapScope.Year(2026))
        recaps.open(RecapScope.Month(YearMonth.of(2026, 12)))
        assertEquals(listOf("2026-11"), fresh())
        check()
        assertEquals("après un nouveau calcul non plus", listOf("2026-11"), fresh())
        runBlocking { recaps.announce() }
        assertEquals("Ton récap de novembre 2026 est prêt", shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single().extras.getString("android.title"))
        recaps.open(RecapScope.Year(2027))
        assertEquals("une année en cours n'est pas lue une fois pour toutes", listOf("2026-11"), fresh())
    }

    @Test
    fun `une horloge trop avancee puis remise a l'heure ne fait pas taire l'app`() {
        at("2030-05-10T09:00")
        check()
        recaps.dismiss()
        at("2026-12-20T09:00")
        check()
        at("2027-01-01T09:00")
        check()
        assertEquals(listOf("2026-12", "2026"), fresh())
    }

    @Test
    fun `annonce fermee pendant que l'IA ecrit - elle finit quand meme les deux`() {
        claude()
        at("2027-01-01T09:00")
        val work = recaps.check()
        recaps.dismiss()
        runBlocking { work.join() }
        assertEquals(2, checkNotNull(service).requests.size)
        assertEquals(emptyList<String>(), fresh())
    }

    @Test
    fun `tues au milieu, le second recap se fait a l'ouverture suivante, et le premier pas deux fois`() {
        claude()
        at("2027-01-01T09:00")
        val december = runBlocking { checkNotNull(recaps.topics(RecapScope.Month(YearMonth.of(2026, 12)))) }
        app.reports.ask(december, alone = true)
        runBlocking { app.onlineWriter.state.first { it is AiState.Idle } }
        check()
        assertEquals("décembre, puis l'année", 2, checkNotNull(service).requests.size)
        assertEquals(ReportAuthor.API, kept("2026")?.author)
    }

    @Test
    fun `depuis le debut - le choix des textes vaut aussi pour la fois suivante`() {
        rate("2025-03-01", 10, "Vieux texte")
        val all = runBlocking { checkNotNull(recaps.topics(RecapScope.All)) }
        fun sent() = checkNotNull(app.reports.orderOf(all, StoryFormat.JSON)).text.orEmpty()
        assertTrue("Vieux texte" in sent() && "Texte du 2026" in sent())
        app.reports.allTexts = Reports.AllTexts.NONE
        assertFalse("Texte du" in sent() || "Vieux texte" in sent())
        assertEquals("même après une fermeture", Reports.AllTexts.NONE, Reports(app).allTexts)
        val year = runBlocking { checkNotNull(recaps.topics(RecapScope.Year(2026))) }
        assertTrue("une année garde les siens", "Texte du 2026" in checkNotNull(app.reports.orderOf(year, StoryFormat.JSON)).text.orEmpty())
    }

    @Test
    fun `une demande d'avant les mois garde son annee`() {
        app.getSharedPreferences("reports", Context.MODE_PRIVATE).edit().putInt("asked", 2025).commit()
        app.reports.setWriter(ReportWriter.APP)
        assertEquals("2025", app.reports.receive("Une réponse"))
    }
}
