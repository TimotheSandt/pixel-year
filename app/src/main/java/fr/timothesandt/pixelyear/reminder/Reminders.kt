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
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PeriodValues
import fr.timothesandt.pixelyear.domain.Reminder
import fr.timothesandt.pixelyear.domain.ReminderKind
import fr.timothesandt.pixelyear.domain.ReminderRules
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** Programme et envoie le rappel du soir, sans permission d'alarme exacte. */
class Reminders(private val app: PixelYearApplication) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val preferences = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    private val settings get() = app.settings.settings.value.reminder
    private val dayEnd get() = app.settings.settings.value.dayEnd

    /** À l'ouverture de l'app : programme un rappel seulement si aucun n'est déjà en attente. */
    fun ensureScheduled() {
        val pending = PendingIntent.getBroadcast(
            app, 0, alarmIntent(), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending == null) scheduleNext()
    }

    /**
     * Après un redémarrage ou un changement d'heure : reprend aussi le rappel du jour
     * qui attendait encore d'être livré. Il sonne alors tout de suite.
     */
    fun reschedule() = schedule(
        ReminderRules.overdue(app.now(), settings, dayEnd, ::sentFor) ?: ReminderRules.next(app.now(), settings, dayEnd),
    )

    /**
     * Quand l'alarme de [handled] sonne. Livrée très en retard, l'heure du rappel suivant
     * peut être déjà passée : il est alors repris au lieu d'être sauté.
     */
    fun scheduleAfter(handled: Reminder) = schedule(
        ReminderRules.overdue(app.now(), settings, dayEnd, ::sentFor)?.takeIf { it != handled }
            ?: ReminderRules.next(app.now(), settings, dayEnd),
    )

    /** Programme le prochain rappel ; remplace celui qui était prévu. */
    fun scheduleNext() = schedule(ReminderRules.next(app.now(), settings, dayEnd))

    private fun alarmIntent() = Intent(app, ReminderReceiver::class.java).setAction(ACTION_REMIND)

    private fun schedule(reminder: Reminder) {
        val intent = alarmIntent()
            .putExtra(EXTRA_KIND, reminder.kind.name)
            .putExtra(EXTRA_DAY, reminder.day.toString())
        val pending = PendingIntent.getBroadcast(
            app, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = settings.timeOf(reminder.kind, reminder.day, dayEnd).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW.toMillis(), pending)
    }

    /** Envoie [reminder] s'il a toujours lieu d'être, et dit aussi qu'un récap est prêt. */
    suspend fun remind(reminder: Reminder) {
        remindDay(reminder)
        // Après, et à part : le rappel ne doit ni attendre ni perdre sa place.
        app.recaps.announce()
    }

    private suspend fun remindDay(reminder: Reminder) {
        val day = app.database.journalDao().observeDay(reminder.day).first()
        // Une période notée répond pour la veille, jamais pour le jour même : la note du soir reste demandée.
        val fromPeriod = app.database.periodDao().all()
            .filter { reminder.kind == ReminderKind.MORNING && reminder.day in it }
            .let { PeriodValues(it).global?.score }
        val notify = ReminderRules.shouldNotify(
            reminder = reminder,
            settings = settings,
            now = app.now(),
            globalScore = day?.globalScore ?: fromPeriod,
            firstDay = app.firstDay,
            alreadySentFor = sentFor(reminder.kind),
            end = dayEnd,
        )
        if (!notify || !notifications.areNotificationsEnabled()) return
        preferences.edit { putString(sentKey(reminder.kind), reminder.day.toString()) }
        show(reminder)
    }

    private fun sentKey(kind: ReminderKind) = "sent_${kind.name}"

    private fun sentFor(kind: ReminderKind): LocalDate? =
        preferences.getString(sentKey(kind), null)?.let(LocalDate::parse)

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
                .setContentIntent(Destination.Rate(reminder.day).pendingIntent(app))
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
        val WINDOW: Duration = Duration.ofMinutes(10)
    }
}
