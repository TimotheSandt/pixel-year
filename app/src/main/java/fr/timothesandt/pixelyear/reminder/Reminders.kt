package fr.timothesandt.pixelyear.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
import fr.timothesandt.pixelyear.domain.ReminderRules
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** Programme et envoie le rappel du soir, sans permission d'alarme exacte. */
class Reminders(private val app: PixelYearApplication) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val preferences = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    /** Programme le prochain rappel ; remplace celui qui était prévu. */
    fun scheduleNext() {
        val settings = app.settings.settings.value.reminder
        val reminder = ReminderRules.next(app.now(), settings)
        val intent = Intent(app, ReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            .putExtra(EXTRA_KIND, reminder.kind.name)
            .putExtra(EXTRA_DAY, reminder.day.toString())
        val pending = PendingIntent.getBroadcast(
            app, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = settings.timeOf(reminder.kind, reminder.day).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW.toMillis(), pending)
    }

    /** Envoie [reminder] s'il a toujours lieu d'être. */
    suspend fun remind(reminder: Reminder) {
        val key = "sent_${reminder.kind.name}"
        val day = app.database.journalDao().observeDay(reminder.day).first()
        val notify = ReminderRules.shouldNotify(
            reminder = reminder,
            settings = app.settings.settings.value.reminder,
            today = app.now().toLocalDate(),
            globalScore = day?.globalScore,
            firstDay = app.firstDay,
            alreadySentFor = preferences.getString(key, null)?.let(LocalDate::parse),
        )
        if (!notify || !notifications.areNotificationsEnabled()) return
        preferences.edit { putString(key, reminder.day.toString()) }
        show(reminder)
    }

    /** Retire le rappel affiché pour [day], une fois la journée close. */
    fun dismiss(day: LocalDate) = notifications.cancel(day.toString(), NOTIFICATION_ID)

    /** Faut-il proposer le rappel ? Une seule fois, et seulement si Android demande un accord. */
    fun shouldOffer(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
        !preferences.getBoolean(KEY_OFFER_ANSWERED, false)

    fun areAllowed(): Boolean = notifications.areNotificationsEnabled()

    fun markOfferAnswered() = preferences.edit { putBoolean(KEY_OFFER_ANSWERED, true) }

    private fun show(reminder: Reminder) {
        val evening = reminder.kind == ReminderKind.EVENING
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            app,
            0,
            Intent(app, MainActivity::class.java)
                .putExtra(EXTRA_DAY, reminder.day.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (evening) R.string.reminder_evening_title else R.string.reminder_morning_title
        val text = if (evening) R.string.reminder_evening_text else R.string.reminder_morning_text
        // La relance remplace le rappel de la veille au lieu de s'y ajouter : même étiquette.
        notifications.notify(
            reminder.day.toString(),
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_year)
                .setContentTitle(app.getString(title))
                .setContentText(app.getString(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        const val ACTION_REMIND = "fr.timothesandt.pixelyear.REMIND"
        const val EXTRA_KIND = "kind"
        const val EXTRA_DAY = "day"
        private const val CHANNEL = "evening"
        private const val NOTIFICATION_ID = 1
        private const val KEY_OFFER_ANSWERED = "offer_answered"

        /** Marge laissée à Android : 10 minutes, le minimum sans alarme exacte. */
        private val WINDOW = Duration.ofMinutes(10)
    }
}
