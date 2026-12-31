package fr.timothesandt.pixelyear.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import fr.timothesandt.pixelyear.PixelYearApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** Met à jour les widgets posés sur l'écran d'accueil. */
class Widgets(private val app: PixelYearApplication) {
    private val manager = AppWidgetManager.getInstance(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()

    private val views = mapOf(
        YearWidget::class.java to YearView,
        SummaryWidget::class.java to SummaryView,
        DaysLeftWidget::class.java to DaysLeftView,
        MemorableWidget::class.java to MemorableView,
        TodayWidget::class.java to TodayView,
    )

    /**
     * À appeler après tout changement de journée, de catégorie ou de réglage.
     * Ne fait rien si aucun widget n'est posé.
     */
    fun refresh(): Job = scope.launch {
        // Un à la fois : une mise à jour ancienne ne doit pas arriver après une récente.
        turn.withLock {
            val placed = views.keys.associateWith { manager.getAppWidgetIds(ComponentName(app, it)) }
                .filterValues { it.isNotEmpty() }
            if (placed.isEmpty()) return@withLock
            scheduleMidnight()
            val data = WidgetData.of(
                today = app.now().toLocalDate(),
                records = app.database.journalDao().observeAllRecords().first(),
                thresholds = app.settings.settings.value.thresholds,
                categories = app.database.criterionDao().observeAll().first(),
            )
            placed.forEach { (widget, ids) ->
                ids.forEach { manager.updateAppWidget(it, build(views.getValue(widget), data, manager.getAppWidgetOptions(it))) }
            }
        }
    }

    /** L'étoile du widget : inverse le marquage de [date], puis redessine. */
    fun toggleMemorable(date: LocalDate): Job = scope.launch {
        turn.withLock {
            val journal = app.database.journalDao()
            val marked = journal.observeDay(date).first()?.manuallyMemorable == true
            journal.setManuallyMemorable(date, !marked)
        }
        refresh().join()
    }

    private fun build(view: WidgetView, data: WidgetData, options: Bundle): RemoteViews {
        val sizes = sizesOf(options)
        val screen = app.resources.displayMetrics.run { widthPixels * heightPixels }
        // Android accepte 1,5 écran d'images par widget. Deux couches par taille, et de la marge pour les nombres.
        val images = WidgetImages(app, maxPixels = screen / (2 * sizes.size))
        fun build(size: SizeF) = view.build(app, data, size, images)
        return when {
            sizes.size == 1 -> build(sizes[0])
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> RemoteViews(sizes.associateWith(::build))
            else -> RemoteViews(build(sizes[1]), build(sizes[0]))
        }
    }

    /** Tailles possibles du widget, en dp. Avant Android 12 : portrait puis paysage. */
    private fun sizesOf(options: Bundle): List<SizeF> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            if (!sizes.isNullOrEmpty()) return sizes.distinct().take(MAX_SIZES)
        }
        fun option(key: String) = options.getInt(key).toFloat()
        val portrait = SizeF(
            option(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), option(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
        )
        val landscape = SizeF(
            option(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), option(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
        )
        // Certains écrans d'accueil ne donnent aucune taille.
        return listOf(portrait, landscape).filter { it.width > 0 && it.height > 0 }.distinct()
            .ifEmpty { listOf(DEFAULT_SIZE) }
    }

    /** Réveille les widgets au changement de jour, sans allumer le téléphone pour cela. */
    private fun scheduleMidnight() {
        val pending = PendingIntent.getBroadcast(
            app, 0, Intent(app, MidnightReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val midnight = app.now().toLocalDate().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        app.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, midnight, pending)
    }

    private companion object {
        const val MAX_SIZES = 4
        val DEFAULT_SIZE = SizeF(300f, 150f)
    }
}
