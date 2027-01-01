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
import fr.timothesandt.pixelyear.data.MomentEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** Met à jour les widgets posés sur l'écran d'accueil. */
class Widgets(private val app: PixelYearApplication) {
    private val manager = AppWidgetManager.getInstance(app)
    // Un seul fil : deux touchers rapprochés s'exécutent dans l'ordre où ils ont eu lieu.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val turn = Mutex()

    private val views = mapOf(
        YearWidget::class.java to YearView,
        SummaryWidget::class.java to SummaryView,
        SummarySmallWidget::class.java to SummaryView,
        DaysLeftWidget::class.java to DaysLeftView,
        MemorableWidget::class.java to MemorableView,
        TodayWidget::class.java to TodayView,
        TodaySmallWidget::class.java to TodayView,
    )

    /**
     * À appeler après tout changement de journée, de catégorie ou de réglage.
     * Ne fait rien si aucun widget n'est posé.
     */
    fun refresh(): Job = scope.launch {
        // Un à la fois : une mise à jour ancienne ne doit pas arriver après une récente.
        turn.withLock { redraw() }
    }

    private suspend fun redraw() {
        val placed = views.keys.associateWith { manager.getAppWidgetIds(ComponentName(app, it)) }
            .filterValues { it.isNotEmpty() }
        if (placed.isEmpty()) return
        scheduleNextDay()
        val today = app.today()
        val records = app.database.journalDao().observeAllRecords().first()
        val global = records.find { it.day.date == today }?.day?.globalScore
        val data = WidgetData.of(
            today = today,
            records = records,
            thresholds = app.settings.settings.value.thresholds,
            categories = app.database.criterionDao().observeAll().first(),
            canUndo = app.quickNotes.of(today, global) != null,
            periods = app.database.periodDao().all(),
        )
        placed.forEach { (widget, ids) ->
            ids.forEach { manager.updateAppWidget(it, build(views.getValue(widget), data, manager.getAppWidgetOptions(it))) }
        }
    }

    /** Une case de la barre : enregistre tout de suite [score] pour [date], et retient la note d'avant. */
    fun quickRate(date: LocalDate, score: Int): Job = scope.launch {
        turn.withLock {
            val note = app.database.journalDao().quickRate(date, score)
            app.quickNotes.record(note)
            app.quickNotes.countGesture(date)
            app.reminders.dismiss(date)
            redraw()
        }
    }

    /** Remet la dernière note entrée normalement pour [date], ou aucune. Le reste de la journée ne change pas. */
    fun undoQuickRate(date: LocalDate): Job = scope.launch {
        turn.withLock {
            val undone = app.quickNotes.notes.value[date]?.let { app.database.journalDao().undo(it) } == true
            app.quickNotes.validate(date)
            // Un « Annuler » resté affiché trop longtemps n'annule rien : il n'efface pas non plus une note en cours.
            if (undone) app.quickNotes.countGesture(date)
            redraw()
        }
    }

    /**
     * La note du widget convient telle quelle : elle devient normale. C'est ici qu'on prend son lieu : Android ne donne
     * pas la position à une app fermée, ce qui est le cas quand une case est touchée (essayé sur Android 15).
     */
    fun validateQuickRate(date: LocalDate): Job = scope.launch {
        turn.withLock {
            app.quickNotes.validate(date)
            app.places.onNoted(date)
            redraw()
        }
    }

    /**
     * Enregistre [moment]. Une note des cases pas encore validée était pour lui : la journée retrouve celle d'avant.
     * Le travail est à l'app : fermer la fenêtre ne l'arrête pas.
     */
    suspend fun saveQuickMoment(moment: MomentEntity, scores: Map<Long, Int>) = scope.async {
        turn.withLock {
            val journal = app.database.journalDao()
            val note = app.quickNotes.of(moment.date, journal.findDay(moment.date)?.globalScore)
            val id = if (note == null) {
                journal.saveMoment(moment, scores)
            } else {
                journal.saveMomentInsteadOf(note, moment, scores).also {
                    app.quickNotes.validate(moment.date)
                    app.quickNotes.countGesture(moment.date)
                }
            }
            app.places.onNoted(moment.date, id)
            redraw()
            id
        }
    }.await()

    /** L'étoile du widget : inverse le marquage de [date], puis redessine. */
    fun toggleMemorable(date: LocalDate): Job = scope.launch {
        turn.withLock {
            val journal = app.database.journalDao()
            val marked = journal.observeDay(date).first()?.manuallyMemorable == true
            journal.setManuallyMemorable(date, !marked)
            redraw()
        }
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
    private fun scheduleNextDay() {
        val pending = PendingIntent.getBroadcast(
            app, 0, Intent(app, NextDayReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val end = app.settings.settings.value.dayEnd.startOf(app.today().plusDays(1), ZoneId.systemDefault()).toInstant().toEpochMilli()
        app.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, end, pending)
    }

    private companion object {
        const val MAX_SIZES = 4
        val DEFAULT_SIZE = SizeF(300f, 150f)
    }
}
