package fr.timothesandt.pixelyear.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import java.time.LocalDate

/** Un widget posé, redimensionné ou relancé par Android : tous sont redessinés. */
sealed class PixelYearWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refreshWidgets(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refreshWidgets(context)
}

class YearWidget : PixelYearWidget()

class SummaryWidget : PixelYearWidget()

/** Le même, à poser directement en 2 × 2. La mise en page ne dépend que de la taille. */
class SummarySmallWidget : PixelYearWidget()

class DaysLeftWidget : PixelYearWidget()

class MemorableWidget : PixelYearWidget()

/** Se note en touchant : la barre et l'étoile agissent sur place, le reste ouvre la petite fenêtre. */
class TodayWidget : PixelYearWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        val widgets = (context.applicationContext as PixelYearApplication).widgets
        // Le jour et la note viennent de l'adresse : c'est toujours le jour affiché qui est modifié.
        val parts = intent.data?.pathSegments.orEmpty()
        val job = when (intent.action) {
            ACTION_TOGGLE_MEMORABLE -> widgets.toggleMemorable(LocalDate.parse(parts[1]))
            ACTION_RATE -> widgets.quickRate(LocalDate.parse(parts[1]), parts[2].toInt())
            ACTION_UNDO -> widgets.undoQuickRate(
                // Un widget posé par une version précédente peut envoyer l'ancienne adresse, sans date.
                parts.getOrNull(1)?.let(LocalDate::parse) ?: return,
            )
            else -> return super.onReceive(context, intent)
        }
        val pending = goAsync()
        job.invokeOnCompletion { pending?.finish() }
    }

    companion object {
        private const val ACTION_TOGGLE_MEMORABLE = "fr.timothesandt.pixelyear.TOGGLE_MEMORABLE"
        private const val ACTION_RATE = "fr.timothesandt.pixelyear.RATE"
        private const val ACTION_UNDO = "fr.timothesandt.pixelyear.UNDO"

        fun toggleIntent(context: Context, date: LocalDate) = pending(context, ACTION_TOGGLE_MEMORABLE, "star/$date")

        fun rateIntent(context: Context, date: LocalDate, score: Int) = pending(context, ACTION_RATE, "rate/$date/$score")

        fun undoIntent(context: Context, date: LocalDate) = pending(context, ACTION_UNDO, "undo/$date")

        /** Android ne compare pas les extras : l'adresse distingue chaque case et chaque jour. */
        private fun pending(context: Context, action: String, path: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TodayWidget::class.java).setAction(action).setData("pixelyear:/$path".toUri()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Le même, à poser directement en 2 × 2. */
class TodaySmallWidget : PixelYearWidget()

/** Le jour a changé. */
class MidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = refreshWidgets(context)
}

private fun BroadcastReceiver.refreshWidgets(context: Context) {
    val pending = goAsync()
    (context.applicationContext as PixelYearApplication).widgets.refresh().invokeOnCompletion { pending?.finish() }
}
