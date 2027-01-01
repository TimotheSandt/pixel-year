package fr.timothesandt.pixelyear.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.reminder.CategoryReminders.Sync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class CategoryRemindersTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val criteria get() = app.database.criterionDao()
    private val day = LocalDate.of(2026, 9, 16)
    private var sleep = 0L
    private var work = 0L

    @Before
    fun setUp() = runBlocking {
        app.now = { day.atTime(8, 0) }
        val all = criteria.observeActive().first()
        work = all.first().id
        sleep = all.last().id
        criteria.setReminder(sleep, LocalTime.of(9, 0))
        criteria.setReminder(work, LocalTime.of(18, 0))
    }

    @After
    fun close() = app.database.close()

    private fun sync(mode: Sync) = runBlocking { app.categoryReminders.sync(mode).join() }
    private fun ring(category: Long, date: LocalDate = day) =
        runBlocking { app.categoryReminders.handle(category, date).join() }

    /** Heure prévue de chaque alarme, par adresse ; `null` pour le rappel général. */
    @Suppress("DEPRECATION") // Robolectric n'offre pas d'autre accès à l'intention d'une alarme.
    private fun scheduled(): Map<String?, LocalDateTime> = alarms.scheduledAlarms.associate {
        val intent = shadowOf(it.operation).savedIntent
        intent.dataString to LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerAtMs), ZoneId.systemDefault())
    }

    private fun key(category: Long) = "pixelyear:category/$category"
    private fun titles() = notifications.allNotifications.map { shadowOf(it).contentTitle.toString() }

    @Test
    fun `chaque categorie a son alarme, a cote du rappel general, sans s'ecraser`() {
        app.reminders.scheduleNext()
        sync(Sync.NEXT)
        assertEquals(
            mapOf(null to day.atTime(9, 0), key(sleep) to day.atTime(9, 0), key(work) to day.atTime(18, 0)),
            scheduled(),
        )
        assertTrue("jamais d'alarme exacte", alarms.scheduledAlarms.all { it.windowLengthMs > 0 })
    }

    @Test
    fun `changer l'heure deplace une seule alarme, desactiver ou archiver la retire`() {
        sync(Sync.NEXT)
        runBlocking { criteria.setReminder(sleep, LocalTime.of(10, 15)) }
        sync(Sync.NEXT)
        assertEquals(mapOf(key(sleep) to day.atTime(10, 15), key(work) to day.atTime(18, 0)), scheduled())
        runBlocking {
            criteria.setReminder(sleep, null)
            criteria.archive(work)
        }
        sync(Sync.NEXT)
        assertTrue(scheduled().isEmpty())
    }

    @Test
    fun `supprimer une categorie retire son alarme et son rappel affiche, pas ceux des autres`() {
        app.now = { day.atTime(9, 3) }
        ring(sleep)
        sync(Sync.NEXT)
        assertEquals(1, titles().size)
        runBlocking {
            criteria.deleteForever(sleep)
            app.categoryReminders.forget(sleep).join()
        }
        assertTrue(titles().isEmpty())
        assertEquals(setOf(key(work)), scheduled().keys)
        // Une alarme déjà partie pour elle ne fait plus rien.
        ring(sleep)
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `le rappel nomme la categorie et programme le lendemain`() {
        app.now = { day.atTime(9, 3) }
        ring(sleep)
        assertEquals(listOf("Sommeil : quelle note ?"), titles())
        assertEquals(day.plusDays(1).atTime(9, 0), scheduled()[key(sleep)])

        app.categoryReminders.dismiss(day, listOf(sleep))
        ring(sleep)
        assertTrue("une seule fois par jour", titles().isEmpty())
    }

    @Test
    fun `rien si la categorie est deja notee, meme dans un moment`() = runBlocking {
        app.now = { day.atTime(18, 1) }
        app.database.journalDao().saveDay(day, 80, null, mapOf(sleep to 40))
        app.database.journalDao().saveMoment(MomentEntity(date = day, time = LocalTime.NOON), mapOf(work to 50))
        app.categoryReminders.handle(work, day).join()
        assertTrue(titles().isEmpty())
    }

    @Test
    fun `la note globale seule n'empeche pas le rappel d'une categorie`() {
        app.now = { day.atTime(9, 3) }
        runBlocking { app.database.journalDao().saveDay(day, 80, null) }
        ring(sleep)
        assertEquals(1, titles().size)
    }

    @Test
    fun `apres un redemarrage, un rappel du jour pas livre est repris`() {
        app.now = { day.atTime(11, 0) }
        sync(Sync.CATCH_UP)
        assertEquals("en retard : sonne tout de suite", day.atTime(9, 0), scheduled()[key(sleep)])
        ring(sleep)
        sync(Sync.CATCH_UP)
        assertEquals(day.plusDays(1).atTime(9, 0), scheduled()[key(sleep)])
    }

    @Test
    fun `ouvrir l'app ne deplace pas une alarme en attente`() {
        sync(Sync.NEXT)
        app.now = { day.atTime(9, 4) }
        sync(Sync.MISSING_ONLY)
        assertEquals(day.atTime(9, 0), scheduled()[key(sleep)])
    }

    @Test
    fun `le recepteur transmet l'alarme a la bonne categorie`() {
        app.now = { day.atTime(9, 3) }
        ReminderReceiver().onReceive(
            app,
            Intent(CategoryReminders.ACTION_REMIND_CATEGORY)
                .putExtra(CategoryReminders.EXTRA_CATEGORY, sleep)
                .putExtra(Reminders.EXTRA_DAY, day.toString()),
        )
        val limit = System.currentTimeMillis() + 10_000
        while (titles().isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(20)
        assertEquals(listOf("Sommeil : quelle note ?"), titles())
        // Attend la fin du récepteur avant de fermer la base.
        sync(Sync.MISSING_ONLY)
    }
}
