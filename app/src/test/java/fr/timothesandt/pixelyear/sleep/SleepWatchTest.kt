package fr.timothesandt.pixelyear.sleep

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CriterionScoreEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.reminder.ReminderReceiver
import fr.timothesandt.pixelyear.sleep.SleepWatch.Reading
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class SleepWatchTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val journal get() = app.database.journalDao()
    private val source = FakeSleepSource()
    private val day = LocalDate.now().plusDays(1)
    private var sleep = 0L

    @Before
    fun setUp() = runBlocking {
        app.now = { day.atTime(7, 30) }
        app.sleepSource = source
        sleep = app.database.criterionDao().observeActive().first().single { it.name == "Sommeil" }.id
        app.settings.saveSleep(SleepSettings(enabled = true, categoryId = sleep))
        // 8 h : note proposée 9,0.
        source.nights = listOf(night(day.minusDays(1).atTime(23, 0), day.atTime(7, 0)))
    }

    @After
    fun close() = app.database.close()

    private fun check(reading: Reading = Reading.BACKGROUND) = runBlocking { app.sleep.check(reading).join() }
    private fun score(): CriterionScoreEntity? = runBlocking { journal.observeRecord(day).first() }?.scores?.singleOrNull()
    private fun shown(): List<Notification> = notifications.allNotifications
    private fun texts() = shown().map { shadowOf(it).contentText.toString() }

    @Suppress("DEPRECATION") // Robolectric n'offre pas d'autre accès à l'intention d'une alarme.
    private fun nextCheck(): LocalDateTime? = alarms.scheduledAlarms
        .find { shadowOf(it.operation).savedIntent.action == SleepWatch.ACTION_CHECK }
        ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerAtMs), ZoneId.systemDefault()) }

    @Test
    fun `la nuit arrivee pose une note et demande une seule fois`() {
        check()
        assertEquals(CriterionScoreEntity(day, sleep, 90, automatic = true), score())
        assertEquals(listOf("8 h 00 de sommeil. Note proposée d’après ta nuit : 9,0."), texts())
        assertEquals("Comment as-tu dormi ?", shadowOf(shown().single()).contentTitle.toString())
        assertNull("la note globale ne bouge pas", runBlocking { journal.observeDay(day).first() }!!.globalScore)
        assertEquals("elle compte dans l'estimation", 90, runBlocking { journal.observeRecord(day).first() }!!.estimate)

        app.getSystemService(NotificationManager::class.java).cancelAll()
        check()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `reveil avant la fin de la journee - la nuit reste sur le jour du reveil`() {
        app.settings.save(app.settings.settings.value.copy(dayEnd = DayEnd(6)))
        source.nights = listOf(night(day.atTime(0, 30), day.atTime(5, 10)))
        app.now = { day.atTime(5, 30) }
        assertEquals("pour tout le reste, c'est encore la veille", day.minusDays(1), app.today())
        check()
        assertEquals(day, score()!!.date)
        assertEquals(1, shown().size)
    }

    @Test
    fun `tant que la nuit manque, on repasse, puis une derniere fois en fin de plage`() {
        val late = source.nights
        source.nights = emptyList()
        check()
        assertNull(score())
        assertEquals(day.atTime(7, 45), nextCheck())
        val alarm = alarms.scheduledAlarms.single()
        assertEquals("ne réveille pas le téléphone", AlarmManager.RTC, alarm.getType())
        assertTrue("jamais exacte", alarm.windowLengthMs > 0)

        app.now = { day.atTime(9, 10) }
        source.nights = late
        check()
        assertEquals(90, score()!!.score)
        assertEquals(1, shown().size)
        assertEquals(day.atTime(12, 0), nextCheck())
    }

    @Test
    fun `une nuit corrigee par la montre corrige la note et la notification, sans redemander`() {
        source.nights = listOf(night(day.minusDays(1).atTime(23, 0), day.atTime(4, 0)))
        check()
        assertEquals(35, score()!!.score)
        source.nights = listOf(night(day.minusDays(1).atTime(23, 0), day.atTime(7, 0)))
        check()
        assertEquals(90, score()!!.score)
        assertEquals(listOf("8 h 00 de sommeil. Note proposée d’après ta nuit : 9,0."), texts())
    }

    @Test
    fun `une nuit pas encore finie attend`() {
        app.now = { day.atTime(7, 5) }
        check()
        assertNull(score())
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `ce que la personne a choisi ne change plus`() {
        runBlocking { journal.saveDay(day, null, null, mapOf(sleep to 30)) }
        check()
        assertEquals(CriterionScoreEntity(day, sleep, 30), score())
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `une note effacee ne revient pas`() {
        check()
        runBlocking { journal.saveDay(day, null, null, mapOf(sleep to null)) }
        check()
        assertNull(score())
    }

    @Test
    fun `une note donnee dans un moment suffit`() {
        runBlocking { journal.saveMoment(MomentEntity(date = day, time = LocalTime.of(7, 10)), mapOf(sleep to 20)) }
        check()
        assertNull(score())
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `garder la note en fait celle de la personne`() {
        check()
        val action = shown().single().actions.single()
        assertEquals("Garder 9,0", action.title)
        ReminderReceiver().onReceive(app, shadowOf(action.actionIntent).savedIntent)
        val limit = System.currentTimeMillis() + 10_000
        while (shown().isNotEmpty() && System.currentTimeMillis() < limit) Thread.sleep(20)
        assertEquals(CriterionScoreEntity(day, sleep, 90), score())
        source.nights = listOf(night(day.minusDays(1).atTime(23, 0), day.atTime(4, 0)))
        check()
        assertEquals(90, score()!!.score)
    }

    @Test
    fun `app ouverte, la note se voit sans notification`() {
        check(Reading.APP_OPEN)
        assertEquals(90, score()!!.score)
        check()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `sans accord en arriere-plan, lecture a l'ouverture seulement et aucune alarme`() {
        source.access = SleepAccess.BACKGROUND_REFUSED
        check()
        assertNull(score())
        assertNull(nextCheck())
        check(Reading.APP_OPEN)
        assertEquals(90, score()!!.score)
    }

    @Test
    fun `accord retire, plus rien ne se passe`() {
        source.nights = emptyList()
        check()
        assertEquals(day.atTime(7, 45), nextCheck())
        source.access = SleepAccess.NOT_GRANTED
        check()
        check(Reading.APP_OPEN)
        assertNull(nextCheck())
        assertNull(score())
    }

    @Test
    fun `sante connect en panne - on reessaie plus tard`() {
        source.broken = true
        check()
        assertNull(score())
        assertEquals(day.atTime(7, 45), nextCheck())
    }

    @Test
    fun `desactive, sante connect n'est meme pas appele`() {
        app.settings.saveSleep(SleepSettings())
        check(Reading.APP_OPEN)
        runBlocking { app.sleep.sync().join() }
        assertEquals(0, source.calls)
        assertNull(nextCheck())
    }

    @Test
    fun `tout arreter retire l'alarme, la question et l'accord, mais garde la note`() {
        check()
        runBlocking { app.sleep.stop().join() }
        assertNull(nextCheck())
        assertTrue(shown().isEmpty())
        assertEquals(SleepAccess.NOT_GRANTED, source.access)
        assertEquals(90, score()!!.score)
    }

    @Test
    fun `categorie supprimee - rien n'est note`() {
        runBlocking { app.database.criterionDao().deleteForever(sleep) }
        check()
        assertNull(score())
        assertTrue(shown().isEmpty())
    }

    private fun fixedReminder() = runBlocking {
        app.database.criterionDao().setReminder(sleep, LocalTime.of(9, 0))
        app.now = { day.atTime(9, 2) }
        app.categoryReminders.handle(sleep, day).join()
    }

    private fun titles() = shown().map { shadowOf(it).contentTitle.toString() }

    @Test
    fun `l'heure fixe reste le secours si la nuit manque, sans doublon ensuite`() {
        val late = source.nights
        source.nights = emptyList()
        fixedReminder()
        assertEquals(listOf("Sommeil : quelle note ?"), titles())
        source.nights = late
        check()
        assertEquals("la note se pose sans redemander", 90, score()!!.score)
        assertEquals(1, titles().size)
    }

    @Test
    fun `a l'heure fixe, la nuit presente l'emporte`() {
        fixedReminder()
        assertEquals(listOf("Comment as-tu dormi ?"), titles())
    }

    @Test
    fun `note effacee apres la question - l'heure fixe ne redemande pas`() {
        check()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { journal.saveDay(day, null, null, mapOf(sleep to null)) }
        fixedReminder()
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `la question du matin remplace celle de la veille`() {
        check()
        val next = day.plusDays(1)
        app.now = { next.atTime(7, 30) }
        source.nights = listOf(night(day.atTime(23, 0), next.atTime(6, 0)))
        check()
        assertEquals(listOf("7 h 00 de sommeil. Note proposée d’après ta nuit : 8,0."), texts())
    }
}
