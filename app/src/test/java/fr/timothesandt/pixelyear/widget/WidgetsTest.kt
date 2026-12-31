package fr.timothesandt.pixelyear.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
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

    private fun place(widget: Class<out AppWidgetProvider>, layout: Int): Int {
        val id = shadowOf(manager).createWidget(widget, layout)
        manager.updateAppWidgetOptions(
            id,
            Bundle().apply {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(358f, 158f)))
            },
        )
        return id
    }

    private fun refresh() = runBlocking { app.widgets.refresh().join() }

    private fun root(id: Int): View = shadowOf(manager).getViewFor(id).findViewById(R.id.widget_root)
    private fun description(id: Int) = root(id).contentDescription.toString()
    private fun text(id: Int, view: Int) = root(id).findViewById<TextView>(view).text.toString()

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
            journal.closeDay(LocalDate.of(2026, 7, 18), 97, null)
            journal.closeDay(LocalDate.of(2026, 3, 3), 6, null)
            journal.closeDay(LocalDate.of(2026, 3, 4), 6, null)
        }
        refresh()
        assertEquals("18 juillet", text(id, R.id.highest_date))
        assertEquals("4 mars, +1", text(id, R.id.lowest_date))
        assertEquals("3 jours mémorables", text(id, R.id.memorable_count))
        assertTrue(description(id).startsWith("Moyenne 2026 : 3,6 sur 10."))
        assertEquals(View.GONE, root(id).findViewById<View>(R.id.empty).visibility)
    }

    @Test
    fun `le dernier jour memorable suit les seuils regles`() {
        val id = place(MemorableWidget::class.java, R.layout.widget_memorable)
        refresh()
        assertEquals("Pas encore de jour mémorable", description(id))

        runBlocking { journal.closeDay(today, 82, "Belle soirée") }
        refresh()
        assertEquals("Pas encore de jour mémorable", description(id))
        app.settings.save(app.settings.settings.value.copy(thresholds = MemorableThresholds(high = 80)))
        refresh()
        assertEquals("Dernier jour mémorable, 16 septembre : 8,2. Belle soirée", description(id))
        assertEquals("Belle soirée", text(id, R.id.memorable_reason))
    }

    @Test
    fun `a minuit et au changement de fuseau, le compte change`() {
        val id = place(DaysLeftWidget::class.java, R.layout.widget_days_left)
        refresh()
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals(today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm.triggerAtMs)
        assertEquals("ne réveille pas le téléphone", AlarmManager.RTC, alarm.getType())

        app.now = { today.plusDays(1).atStartOfDay() }
        MidnightReceiver().onReceive(app, Intent())
        refresh()
        assertEquals("105 jours restants", description(id))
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
}
