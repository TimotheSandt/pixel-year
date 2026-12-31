package fr.timothesandt.pixelyear.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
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
