package fr.timothesandt.pixelyear.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
import fr.timothesandt.pixelyear.sleep.SleepWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Reçoit l'alarme, et reprogramme le rappel après un redémarrage ou un changement d'heure. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PixelYearApplication
        val reminders = app.reminders
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                reminders.reschedule()
                app.widgets.refresh()
                app.sleep.sync()
                val pending: PendingResult? = goAsync()
                app.categoryReminders.sync(CategoryReminders.Sync.CATCH_UP).invokeOnCompletion { pending?.finish() }
            }

            SleepWatch.ACTION_CHECK -> {
                val pending: PendingResult? = goAsync()
                app.sleep.check(SleepWatch.Reading.BACKGROUND).invokeOnCompletion { pending?.finish() }
            }

            SleepWatch.ACTION_ACCEPT -> {
                val (_, day, category) = intent.data?.pathSegments?.takeIf { it.size == 3 } ?: return
                val pending: PendingResult? = goAsync()
                app.sleep.accept(LocalDate.parse(day), category.toLong()).invokeOnCompletion { pending?.finish() }
            }

            CategoryReminders.ACTION_REMIND_CATEGORY -> {
                val category = intent.getLongExtra(CategoryReminders.EXTRA_CATEGORY, 0)
                val day = LocalDate.parse(intent.getStringExtra(Reminders.EXTRA_DAY) ?: return)
                val pending: PendingResult? = goAsync()
                app.categoryReminders.handle(category, day).invokeOnCompletion { pending?.finish() }
            }

            Reminders.ACTION_REMIND -> {
                val kind = ReminderKind.valueOf(intent.getStringExtra(Reminders.EXTRA_KIND) ?: return)
                val day = LocalDate.parse(intent.getStringExtra(Reminders.EXTRA_DAY) ?: return)
                val reminder = Reminder(kind, day)
                // Programmé d'abord : un échec plus bas ne doit pas arrêter les rappels suivants.
                reminders.scheduleAfter(reminder)
                val pending: PendingResult? = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        reminders.remind(reminder)
                    } finally {
                        pending?.finish()
                    }
                }
            }
        }
    }
}
