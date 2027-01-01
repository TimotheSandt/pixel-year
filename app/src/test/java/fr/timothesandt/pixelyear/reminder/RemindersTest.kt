package fr.timothesandt.pixelyear.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AppSettings
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.ui.settings.SettingsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class RemindersTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val day = LocalDate.of(2026, 9, 16)
    private val evening = Reminder(ReminderKind.EVENING, day)
    private val morning = Reminder(ReminderKind.MORNING, day)
    private val zone = TimeZone.getDefault()

    @Before
    fun evening() {
        app.now = { day.atTime(21, 31) }
    }

    @After
    fun close() {
        TimeZone.setDefault(zone)
        // Attend le travail de fond en cours avant de fermer la base.
        runBlocking { app.categoryReminders.sync(CategoryReminders.Sync.MISSING_ONLY).join() }
        app.database.close()
    }

    private fun titles() = notifications.allNotifications.map { shadowOf(it).contentTitle.toString() }

    @Test
    fun `le soir, rappelle seulement si la note globale manque`() = runTest {
        app.database.journalDao().saveMoment(MomentEntity(date = day, time = LocalTime.NOON, globalScore = 50))
        app.reminders.remind(evening)
        assertEquals(listOf("Comment était ta journée ?"), titles())

        app.reminders.dismiss(day)
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `rien si la journee est close`() = runTest {
        app.database.journalDao().saveDay(day, 74, null)
        app.reminders.remind(evening)
        app.now = { day.plusDays(1).atTime(9, 1) }
        app.reminders.remind(morning)
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `une seule relance le lendemain, a la place du rappel de la veille`() = runTest {
        app.reminders.remind(evening)
        app.now = { day.plusDays(1).atTime(9, 1) }
        app.reminders.remind(morning)
        assertEquals(listOf("Comment était ta journée d’hier ?"), titles())

        app.reminders.dismiss(day)
        app.reminders.remind(morning)
        assertTrue("pas de deuxième relance", titles().isEmpty())
    }

    @Test
    fun `notifications refusees, rien ne plante et le rappel n'est pas compte comme envoye`() = runTest {
        notifications.setNotificationsEnabled(false)
        app.reminders.remind(evening)
        assertTrue(titles().isEmpty())
        notifications.setNotificationsEnabled(true)
        app.reminders.remind(evening)
        assertEquals(1, titles().size)
    }

    @Test
    fun `redemarrage et changement de fuseau reprogramment une seule alarme inexacte`() {
        app.now = { day.atTime(8, 0) }
        val receiver = ReminderReceiver()
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(day.atTime(9, 0), nextAlarm())

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        receiver.onReceive(app, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        assertEquals(day.atTime(9, 0), nextAlarm())
        assertEquals(1, alarms.scheduledAlarms.size)
        assertTrue("jamais d'alarme exacte", alarms.scheduledAlarms.single().windowLengthMs > 0)
    }

    @Test
    fun `un changement d'heure pendant la fenetre d'envoi ne perd pas le rappel du soir`() = runTest {
        app.now = { day.atTime(12, 0) }
        app.reminders.scheduleNext()
        app.now = { day.atTime(21, 32) }
        app.reminders.ensureScheduled()
        assertEquals("ouvrir l'app ne remplace pas l'alarme", day.atTime(21, 30), nextAlarm())
        ReminderReceiver().onReceive(app, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals(day.atTime(21, 30), nextAlarm())

        app.reminders.remind(evening)
        ReminderReceiver().onReceive(app, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("déjà envoyé", day.plusDays(1).atTime(9, 0), nextAlarm())
    }

    @Test
    fun `une alarme programme la suivante`() {
        ReminderReceiver().onReceive(app, alarm(evening))
        assertEquals(day.plusDays(1).atTime(9, 0), nextAlarm())
        // Le récepteur travaille hors du test : on attend sa notification avant de fermer la base.
        val limit = System.currentTimeMillis() + 10_000
        while (titles().isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(20)
        assertEquals(listOf("Comment était ta journée ?"), titles())
    }

    @Test
    fun `une relance livree apres l'heure du soir ne fait pas sauter le rappel du soir`() {
        app.reminders.scheduleAfter(Reminder(ReminderKind.MORNING, day.minusDays(1)))
        assertEquals(day.atTime(21, 30), nextAlarm())
    }

    private fun alarm(reminder: Reminder) = Intent(Reminders.ACTION_REMIND)
        .putExtra(Reminders.EXTRA_KIND, reminder.kind.name)
        .putExtra(Reminders.EXTRA_DAY, reminder.day.toString())

    @Test
    fun `le rappel n'est propose qu'une fois`() {
        assertTrue(app.reminders.shouldOffer())
        app.reminders.markOfferAnswered()
        assertFalse(app.reminders.shouldOffer())
    }

    private fun nextAlarm(): LocalDateTime = LocalDateTime.ofInstant(
        Instant.ofEpochMilli(alarms.peekNextScheduledAlarm()!!.triggerAtMs),
        ZoneId.systemDefault(),
    )

    @Test
    fun `une periode notee repond pour la veille, pas pour le soir meme`() = runTest {
        app.database.periodDao().save(PeriodEntity(start = day.minusDays(3), end = day, score = 60))
        app.reminders.remind(evening)
        assertEquals("la note du soir reste demandée", 1, titles().size)
        app.reminders.dismiss(day)
        app.now = { day.plusDays(1).atTime(9, 1) }
        app.reminders.remind(morning)
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `une periode sans note globale ne repond pas pour la veille`() = runTest {
        val category = app.database.criterionDao().add("Voyage")
        app.database.periodDao().save(PeriodEntity(start = day.minusDays(3), end = day), mapOf(category to 60))
        app.now = { day.plusDays(1).atTime(9, 1) }
        app.reminders.remind(morning)
        assertEquals(1, titles().size)
    }

    @Suppress("DEPRECATION") // Robolectric n'offre pas d'autre accès à l'intention d'une alarme.
    @Test
    fun `changer la fin de la journee reprogramme les rappels, sans doublon`() = runTest {
        val category = app.database.criterionDao().add("Loisirs")
        app.now = { day.atTime(3, 0) }
        app.settings.save(AppSettings(ReminderSettings(evening = LocalTime.of(5, 30), followUp = false)))
        app.database.criterionDao().setReminder(category, LocalTime.of(5, 45))
        app.reminders.scheduleNext()
        app.categoryReminders.sync(CategoryReminders.Sync.NEXT).join()
        fun days() = alarms.scheduledAlarms.map { shadowOf(it.operation).savedIntent.getStringExtra(Reminders.EXTRA_DAY) }
        assertEquals(List(2) { "$day" }, days())
        SettingsViewModel(app).setDayEnd(DayEnd(6))
        app.categoryReminders.sync(CategoryReminders.Sync.NEXT).join()
        assertEquals("maintenant au sujet de la veille, à la même heure", List(2) { "${day.minusDays(1)}" }, days())
        app.widgets.refresh().join()
    }
}
