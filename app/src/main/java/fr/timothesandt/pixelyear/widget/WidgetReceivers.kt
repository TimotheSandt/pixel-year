package fr.timothesandt.pixelyear.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import fr.timothesandt.pixelyear.PixelYearApplication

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

/** Le jour a changé. */
class MidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = refreshWidgets(context)
}

private fun BroadcastReceiver.refreshWidgets(context: Context) {
    val pending = goAsync()
    (context.applicationContext as PixelYearApplication).widgets.refresh().invokeOnCompletion { pending?.finish() }
}
