package fr.timothesandt.pixelyear.widget

import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.TextView
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.QuickNote
import fr.timothesandt.pixelyear.data.QuickNoteStore
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.quick.QuickEntryActivity
import fr.timothesandt.pixelyear.ui.rangeLabel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class WidgetsTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val manager = AppWidgetManager.getInstance(app)
    private val journal get() = app.database.journalDao()
    private val today = LocalDate.of(2026, 9, 16)

    @Before
    fun setUp() {
        app.now = { today.atTime(21, 0) }
    }

    @After
    fun close() = app.database.close()

    private fun place(
        widget: Class<out AppWidgetProvider>,
        layout: Int,
        size: SizeF = SizeF(358f, 158f),
    ): Int {
        val id = shadowOf(manager).createWidget(widget, layout)
        manager.updateAppWidgetOptions(
            id,
            Bundle().apply {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(size))
            },
        )
        return id
    }

    private fun refresh() = runBlocking { app.widgets.refresh().join() }

    private fun root(id: Int): View = shadowOf(manager).getViewFor(id).findViewById(R.id.widget_root)
    private fun description(id: Int) = root(id).contentDescription.toString()
    private fun text(id: Int, view: Int) = root(id).findViewById<TextView>(view).text.toString()

    private fun shown(id: Int, view: Int) = root(id).findViewById<View>(view).visibility == View.VISIBLE
    private fun day() = runBlocking { journal.observeDay(today).first() }

    /** Touche une vue du widget comme le ferait le doigt, puis attend la mise à jour. */
    private fun tap(id: Int, view: Int) {
        root(id).findViewById<View>(view).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        refresh()
    }

    @Test
    fun `l'annee et les jours restants, meme sans aucune note`() {
        val year = place(YearWidget::class.java, R.layout.widget_year)
        val left = place(DaysLeftWidget::class.java, R.layout.widget_days_left)
        refresh()
        assertEquals("Année 2026 en pixels. 106 jours restants. 0 jours notés.", description(year))
        assertEquals("106 jours restants", description(left))
        assertEquals("jours restants", text(left, R.id.days_label))
    }

    @Test
    fun `le bilan dit qu'il est vide, puis donne moyenne et extremes`() {
        val id = place(SummaryWidget::class.java, R.layout.widget_summary)
        refresh()
        assertEquals("Aucune journée notée en 2026. Touche pour commencer.", description(id))
        assertEquals(View.GONE, root(id).findViewById<View>(R.id.details).visibility)

        runBlocking {
            journal.saveDay(LocalDate.of(2026, 7, 18), 97, null)
            journal.saveDay(LocalDate.of(2026, 3, 3), 6, null)
            journal.saveDay(LocalDate.of(2026, 3, 4), 6, null)
        }
        refresh()
        assertEquals("18 juillet", text(id, R.id.highest_date))
        assertEquals("4 mars, +1", text(id, R.id.lowest_date))
        assertEquals("3 mémorables", text(id, R.id.memorable_count))
        assertTrue(description(id).startsWith("Moyenne 2026 : 3,6 sur 10."))
        assertEquals(View.GONE, root(id).findViewById<View>(R.id.empty).visibility)
    }

    @Test
    fun `le dernier jour memorable suit les seuils regles`() {
        val id = place(MemorableWidget::class.java, R.layout.widget_memorable)
        refresh()
        assertEquals("Pas encore de jour mémorable", description(id))

        runBlocking { journal.saveDay(today, 82, "Belle soirée") }
        refresh()
        assertEquals("Pas encore de jour mémorable", description(id))
        app.settings.save(app.settings.settings.value.copy(thresholds = MemorableThresholds(high = 80)))
        refresh()
        assertEquals("Dernier jour mémorable, 16 septembre : 8,2. Belle soirée", description(id))
        assertEquals("Belle soirée", text(id, R.id.memorable_reason))
    }

    @Test
    fun `aujourd'hui - a noter, puis estimee, puis notee`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        assertEquals("À noter", text(id, R.id.today_state))
        assertEquals("16 septembre", text(id, R.id.today_date))
        assertFalse(shown(id, R.id.today_categories))

        val (work, health) = runBlocking { app.database.criterionDao().observeActive().first() }.map { it.id }
        runBlocking {
            journal.saveDay(today, null, null, mapOf(work to 88))
            journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON), mapOf(health to 20))
        }
        refresh()
        assertEquals("Estimée : bonne journée", text(id, R.id.today_state))
        assertEquals("Travail", text(id, R.id.category_1_name))
        assertEquals("Santé", text(id, R.id.category_2_name))
        assertFalse(shown(id, R.id.category_more))

        runBlocking { journal.saveDay(today, 92, "Fête") }
        refresh()
        assertEquals("Exceptionnelle", text(id, R.id.today_state))
        assertEquals("Fête", text(id, R.id.today_reason))
        assertTrue(description(id).startsWith("Mercredi 16 septembre : 9,2, Exceptionnelle. Travail\u00A08,8"))
    }

    @Test
    fun `aujourd'hui - l'etoile bascule sur place, le reste ouvre la petite fenetre`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        fun star() = root(id).findViewById<View>(R.id.today_star)
        assertEquals("Marquer la journée comme mémorable", star().contentDescription)
        fun tapStar() {
            val intent = shadowOf(TodayWidget.toggleIntent(app, today)).savedIntent
            TodayWidget().onReceive(app, intent)
            // Le verrou des widgets fait passer cette mise à jour après le marquage.
            refresh()
        }
        tapStar()
        assertEquals("Ne plus marquer la journée comme mémorable", star().contentDescription)
        assertEquals(DayEntity(today, manuallyMemorable = true), runBlocking { journal.observeDay(today).first() })
        tapStar()
        assertEquals("Marquer la journée comme mémorable", star().contentDescription)

        root(id).performClick()
        assertEquals(QuickEntryActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test
    fun `aujourd'hui - change de jour a minuit`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        runBlocking { journal.saveDay(today, 92, "Fête") }
        refresh()
        app.now = { today.plusDays(1).atStartOfDay() }
        NextDayReceiver().onReceive(app, Intent())
        refresh()
        assertEquals("17 septembre", text(id, R.id.today_date))
        assertEquals("À noter", text(id, R.id.today_state))
    }

    @Test
    fun `a minuit et au changement de fuseau, le compte change`() {
        val id = place(DaysLeftWidget::class.java, R.layout.widget_days_left)
        refresh()
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals(today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm.triggerAtMs)
        assertEquals("ne réveille pas le téléphone", AlarmManager.RTC, alarm.getType())

        app.now = { today.plusDays(1).atStartOfDay() }
        NextDayReceiver().onReceive(app, Intent())
        refresh()
        assertEquals("105 jours restants", description(id))
    }

    @Test
    fun `journee qui finit a 4 h - les widgets changent de jour a 4 h`() {
        app.settings.save(app.settings.settings.value.copy(dayEnd = DayEnd(4)))
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        app.now = { today.plusDays(1).atTime(3, 59) }
        refresh()
        assertEquals("16 septembre", text(id, R.id.today_date))
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals(today.plusDays(1).atTime(4, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm.triggerAtMs)
        app.now = { today.plusDays(1).atTime(4, 0) }
        refresh()
        assertEquals("17 septembre", text(id, R.id.today_date))
    }

    @Test
    fun `sans widget pose, rien n'est programme`() {
        refresh()
        assertNull(shadowOf(app.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm())
    }

    @Test
    fun `les images restent sous la limite d'Android, a toutes les tailles`() {
        val data = WidgetData.of(today, emptyList(), MemorableThresholds())
        val screen = app.resources.displayMetrics.run { widthPixels * heightPixels }
        val images = WidgetImages(app, maxPixels = screen / 4)
        for (width in listOf(40f, 220f, 400f, 900f)) for (height in listOf(20f, 60f, 300f, 900f)) {
            val year = images.year(data, width, height)
            assertTrue(year.colors.width * year.colors.height <= screen / 4)
            assertTrue(year.mask.width > 0 && year.mask.height > 0)
        }
    }

    @Test
    fun `aujourd'hui - au-dela de deux categories, le compte du reste`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        val all = runBlocking { app.database.criterionDao().observeActive().first() }.map { it.id }
        runBlocking { journal.saveDay(today, null, null, all.associateWith { 50 }) }
        refresh()
        assertTrue(shown(id, R.id.category_2_name))
        assertEquals("+3", text(id, R.id.category_more))
        assertTrue("toutes sont dites", description(id).contains("Sommeil"))
    }

    @Test
    fun `aujourd'hui - une case note tout de suite, et annuler remet comme avant`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        assertEquals("Noter 7 sur 10", root(id).findViewById<View>(R.id.rate_7).contentDescription)
        assertFalse(shown(id, R.id.today_undo))

        tap(id, R.id.rate_7)
        assertEquals(DayEntity(today, 70), day())
        assertEquals("Bonne journée", text(id, R.id.today_state))
        assertTrue(shown(id, R.id.today_undo))
        assertNull("l'app ne s'ouvre pas", shadowOf(app).nextStartedActivity)

        tap(id, R.id.today_undo)
        assertNull(day())
        assertEquals("À noter", text(id, R.id.today_state))
        assertFalse(shown(id, R.id.today_undo))
    }

    @Test
    fun `aujourd'hui - deux cases de suite, annuler rend la note precise d'avant`() {
        runBlocking { journal.saveDay(today, 62, "Écrit avant") }
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        // Les deux touchers partent avant que le premier soit enregistré.
        root(id).findViewById<View>(R.id.rate_7).performClick()
        root(id).findViewById<View>(R.id.rate_8).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        refresh()
        assertEquals(80, day()!!.globalScore)
        tap(id, R.id.today_undo)
        assertEquals(DayEntity(today, 62, "Écrit avant"), day())
    }

    @Test
    fun `aujourd'hui - annuler reste apres l'etoile et le reste, ne touche que la note, et tient au redemarrage`() {
        runBlocking { journal.saveDay(today, 62, "Écrit avant") }
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        tap(id, R.id.rate_7)
        tap(id, R.id.today_star)
        val work = runBlocking { app.database.criterionDao().observeActive().first() }.first().id
        runBlocking { journal.saveDay(today, null, "Écrit après", mapOf(work to 30)) }
        refresh()
        assertTrue(shown(id, R.id.today_undo))
        assertEquals("relu depuis le téléphone", app.quickNotes.notes.value, QuickNoteStore(app).notes.value)
        assertEquals(QuickNote(today, 70, 62, existed = true), QuickNoteStore(app).of(today, 70))

        tap(id, R.id.today_undo)
        assertEquals(DayEntity(today, 62, "Écrit après", manuallyMemorable = true), day())
        assertFalse(shown(id, R.id.today_undo))
    }

    @Test
    fun `aujourd'hui - le lendemain, le widget n'annule plus la veille mais l'app le peut encore`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        tap(id, R.id.rate_7)
        app.now = { today.plusDays(1).atStartOfDay() }
        refresh()
        assertFalse(shown(id, R.id.today_undo))
        tap(id, R.id.rate_8)
        assertEquals(setOf(today, today.plusDays(1)), app.quickNotes.notes.value.keys)
        runBlocking { app.widgets.undoQuickRate(today).join() }
        assertNull(day())
        assertEquals(80, runBlocking { journal.observeDay(today.plusDays(1)).first() }!!.globalScore)
    }

    @Test
    fun `aujourd'hui - la case note le jour affiche, meme juste apres minuit`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        app.now = { today.plusDays(1).atTime(0, 0, 5) }
        tap(id, R.id.rate_7)
        assertEquals(70, day()!!.globalScore)
        assertNull(runBlocking { journal.observeDay(today.plusDays(1)).first() })
        assertEquals("17 septembre", text(id, R.id.today_date))
        assertFalse(shown(id, R.id.today_undo))
    }

    @Test
    fun `aujourd'hui en 2 x 2 - cinq cases, et tout le reste dans la description`() {
        val id = place(TodaySmallWidget::class.java, R.layout.widget_today_small, SizeF(160f, 170f))
        val work = runBlocking { app.database.criterionDao().observeActive().first() }.first().id
        runBlocking { journal.saveDay(today, 62, "Écrit avant", mapOf(work to 88)) }
        refresh()
        assertEquals("16 sept.", text(id, R.id.today_date))
        assertTrue(description(id).contains("Travail\u00A08,8") && description(id).contains("Écrit avant"))
        assertEquals("Noter 9 sur 10", root(id).findViewById<View>(R.id.rate_4).contentDescription)
        assertFalse(shown(id, R.id.rate_5))
        tap(id, R.id.rate_4)
        assertEquals(DayEntity(today, 90, "Écrit avant"), day())
        root(id).performClick()
        assertEquals(QuickEntryActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test
    fun `le bilan en 2 x 2 garde moyenne et extremes, avec une date courte`() {
        val id = place(SummarySmallWidget::class.java, R.layout.widget_summary_small, SizeF(180f, 180f))
        runBlocking {
            journal.saveDay(LocalDate.of(2026, 7, 18), 97, null)
            journal.saveDay(LocalDate.of(2026, 3, 3), 6, null)
        }
        refresh()
        assertEquals("18 juil.", text(id, R.id.highest_date))
        assertEquals("3 mars", text(id, R.id.lowest_date))
        assertTrue(description(id).startsWith("Moyenne 2026"))
    }

    @Test
    fun `annuler laisse le rappel du soir revenir`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        refresh()
        tap(id, R.id.rate_7)
        tap(id, R.id.today_undo)
        app.now = { today.atTime(21, 31) }
        runBlocking { app.reminders.remind(Reminder(ReminderKind.EVENING, today)) }
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
    }

    @Test
    fun `un lien annuler d'une version precedente ne fait rien`() {
        runBlocking { app.widgets.quickRate(today, 70).join() }
        val old = Intent(TodayWidget.undoIntent(app, today).let { shadowOf(it).savedIntent }).setData("pixelyear:/undo".toUri())
        TodayWidget().onReceive(app, old)
        refresh()
        assertEquals(70, day()!!.globalScore)
    }

    @Test
    fun `aujourd'hui dans une periode - sa note et son texte, sans clore la journee`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        runBlocking { app.database.periodDao().save(PeriodEntity(start = today.minusDays(3), end = today, score = 70, text = "Vacances")) }
        refresh()
        assertEquals("Période : bonne journée", text(id, R.id.today_state))
        assertEquals("Vacances", text(id, R.id.today_reason))
        assertNull(day())
        tap(id, R.id.rate_9)
        assertEquals("Exceptionnelle", text(id, R.id.today_state))
        tap(id, R.id.today_undo)
        assertEquals("Période : bonne journée", text(id, R.id.today_state))
    }

    @Test
    fun `aujourd'hui dans deux periodes - leur moyenne`() {
        val id = place(TodayWidget::class.java, R.layout.widget_today)
        runBlocking {
            app.database.periodDao().save(PeriodEntity(start = today.minusDays(3), end = today, score = 100))
            app.database.periodDao().save(PeriodEntity(start = today.minusDays(1), end = today, score = 0))
        }
        refresh()
        assertEquals("Période : correcte", text(id, R.id.today_state))
    }

    @Test
    fun `la derniere periode memorable s'affiche avec ses dates et ouvre l'annee`() {
        val id = place(MemorableWidget::class.java, R.layout.widget_memorable)
        val period = PeriodEntity(1, today.minusDays(3), today, 70, "Vacances", manuallyMemorable = true)
        runBlocking { app.database.periodDao().save(period.copy(id = 0)) }
        refresh()
        assertEquals("Vacances", text(id, R.id.memorable_reason))
        assertTrue(description(id).startsWith("Dernière période mémorable, ${rangeLabel(period.start, period.end, today.year)}"))
        assertEquals(Destination.Period(1), Destination.of(Destination.Period(1).intent(app)))
    }

    @Test
    fun `l'annee compte les jours d'une periode`() {
        val id = place(YearWidget::class.java, R.layout.widget_year)
        runBlocking { app.database.periodDao().save(PeriodEntity(start = today.minusDays(3), end = today, score = 70)) }
        refresh()
        assertTrue(description(id).contains("4 jours notés"))
    }
}
