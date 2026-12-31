package fr.timothesandt.pixelyear.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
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

class DaysLeftWidget : PixelYearWidget()

class MemorableWidget : PixelYearWidget()

/** Se note en touchant : l'étoile bascule sur place, le reste ouvre la petite fenêtre de saisie. */
class TodayWidget : PixelYearWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE_MEMORABLE) return super.onReceive(context, intent)
        val date = LocalDate.parse(intent.getStringExtra(EXTRA_DATE) ?: return)
        val pending = goAsync()
        (context.applicationContext as PixelYearApplication).widgets.toggleMemorable(date)
            .invokeOnCompletion { pending?.finish() }
    }

    companion object {
        const val ACTION_TOGGLE_MEMORABLE = "fr.timothesandt.pixelyear.TOGGLE_MEMORABLE"
        const val EXTRA_DATE = "date"

        /** Marque le jour affiché, même si minuit passe avant que le widget ne soit redessiné. */
        fun toggleIntent(context: Context, date: LocalDate): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TodayWidget::class.java)
                .setAction(ACTION_TOGGLE_MEMORABLE)
                .putExtra(EXTRA_DATE, date.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Le jour a changé. */
class MidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = refreshWidgets(context)
}

private fun BroadcastReceiver.refreshWidgets(context: Context) {
    val pending = goAsync()
    (context.applicationContext as PixelYearApplication).widgets.refresh().invokeOnCompletion { pending?.finish() }
}
