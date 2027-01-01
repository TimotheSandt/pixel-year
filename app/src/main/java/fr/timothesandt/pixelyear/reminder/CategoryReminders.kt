package fr.timothesandt.pixelyear.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.domain.CategoryReminderRules
import fr.timothesandt.pixelyear.domain.eveningOf
import fr.timothesandt.pixelyear.sleep.SleepWatch
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Une alarme par catégorie qui a sa propre heure, indépendante du rappel du soir et des autres. */
class CategoryReminders(private val app: PixelYearApplication) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val preferences = app.getSharedPreferences("category_reminders", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()
    private val dayEnd get() = app.settings.settings.value.dayEnd

    enum class Sync {
        /** À l'ouverture de l'app : ne touche pas à une alarme déjà en attente. */
        MISSING_ONLY,

        /** Après un réglage : la prochaine fois que l'heure vient. */
        NEXT,

        /** Après un redémarrage ou un changement d'heure : reprend aussi un rappel du jour pas encore livré. */
        CATCH_UP,
    }

    /** Aligne les alarmes sur les catégories de la base : programme, corrige ou retire. */
    fun sync(mode: Sync): Job = scope.launch {
        turn.withLock {
            val wanted = app.database.criterionDao().observeAll().first()
                .filter { !it.archived && it.reminderTime != null }
            val known = preferences.getStringSet(SCHEDULED, null).orEmpty().map(String::toLong)
            (known - wanted.map { it.id }.toSet()).forEach(::cancel)
            wanted.forEach { category ->
                val time = category.reminderTime ?: return@forEach
                if (mode == Sync.MISSING_ONLY && pending(category.id, PendingIntent.FLAG_NO_CREATE) != null) return@forEach
                val overdue = if (mode == Sync.CATCH_UP) {
                    CategoryReminderRules.overdue(app.now(), time, sentFor(category.id), dayEnd)
                } else {
                    null
                }
                schedule(category.id, overdue ?: CategoryReminderRules.next(app.now(), time, dayEnd), time)
            }
            preferences.edit { putStringSet(SCHEDULED, wanted.map { "${it.id}" }.toSet()) }
        }
    }

    /** L'alarme de [categoryId] a sonné pour [day] : programme la suivante, puis notifie s'il y a lieu. */
    fun handle(categoryId: Long, day: LocalDate): Job = scope.launch {
        turn.withLock {
            val category = app.database.criterionDao().observeAll().first().find { it.id == categoryId }
            val time = category?.reminderTime
            if (category == null || time == null || category.archived) return@withLock
            // Programmé d'abord : un échec plus bas ne doit pas arrêter les rappels suivants.
            schedule(categoryId, CategoryReminderRules.next(app.now(), time, dayEnd), time)
            // La nuit a la priorité : une dernière lecture, et ce rappel seulement si elle manque.
            if (app.sleep.concerns(categoryId)) app.sleep.check(SleepWatch.Reading.BACKGROUND).join()
            val answered = app.sleep.concerns(categoryId) && app.sleep.hasAsked(day)
            val notify = CategoryReminderRules.shouldNotify(
                day = day,
                time = time,
                now = app.now(),
                noted = answered || app.database.journalDao().observeRecord(day).first()?.categoryValue(categoryId) != null,
                firstDay = app.firstDay,
                sentFor = sentFor(categoryId),
                end = dayEnd,
            )
            if (!notify || !notifications.areNotificationsEnabled()) return@withLock
            preferences.edit { putString(sentKey(categoryId), day.toString()) }
            show(category, day)
        }
    }

    /** Retire les rappels affichés des catégories qui viennent d'être notées pour [day]. */
    fun dismiss(day: LocalDate, categoryIds: Collection<Long>) =
        categoryIds.forEach { notifications.cancel(tag(it, day), NOTIFICATION_ID) }

    /** Une catégorie supprimée pour de bon : plus d'alarme, de rappel affiché ni de trace d'envoi. */
    fun forget(categoryId: Long): Job {
        notifications.activeNotifications
            .filter { it.id == NOTIFICATION_ID && it.tag.orEmpty().startsWith(tagPrefix(categoryId)) }
            .forEach { notifications.cancel(it.tag, it.id) }
        preferences.edit { remove(sentKey(categoryId)) }
        return sync(Sync.MISSING_ONLY)
    }

    /** Après un import, un même numéro peut désigner une autre catégorie. */
    fun forgetSent() = preferences.edit {
        preferences.all.keys.filter { it.startsWith(SENT) }.forEach(::remove)
    }

    private fun intent(categoryId: Long) = Intent(app, ReminderReceiver::class.java)
        .setAction(ACTION_REMIND_CATEGORY)
        // Android ne compare pas les extras : l'adresse distingue les alarmes entre elles.
        .setData("pixelyear:category/$categoryId".toUri())

    private fun pending(categoryId: Long, flag: Int, day: LocalDate? = null): PendingIntent? =
        PendingIntent.getBroadcast(
            app,
            0,
            intent(categoryId).putExtra(EXTRA_CATEGORY, categoryId).putExtra(Reminders.EXTRA_DAY, day?.toString()),
            flag or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun schedule(categoryId: Long, day: LocalDate, time: LocalTime) {
        val pending = checkNotNull(pending(categoryId, PendingIntent.FLAG_UPDATE_CURRENT, day))
        val at = eveningOf(day, time, dayEnd).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, Reminders.WINDOW.toMillis(), pending)
    }

    private fun cancel(categoryId: Long) {
        pending(categoryId, PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
    }

    private fun show(category: CriterionEntity, day: LocalDate) {
        notifications.createNotificationChannel(
            NotificationChannel(
                CHANNEL, app.getString(R.string.category_reminder_channel), NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val text = if (day == app.today()) {
            R.string.category_reminder_today
        } else {
            R.string.category_reminder_yesterday
        }
        notifications.notify(
            tag(category.id, day),
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_year)
                .setContentTitle(app.getString(R.string.category_reminder_title, category.name))
                .setContentText(app.getString(text))
                .setContentIntent(Destination.RateCategory(day, category.id).pendingIntent(app))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun tagPrefix(categoryId: Long) = "category-$categoryId-"

    private fun tag(categoryId: Long, day: LocalDate) = "${tagPrefix(categoryId)}$day"

    private fun sentKey(categoryId: Long) = "$SENT$categoryId"

    /** Le rappel de [day] est-il déjà parti ? */
    fun hasSent(categoryId: Long, day: LocalDate): Boolean = sentFor(categoryId) == day

    private fun sentFor(categoryId: Long): LocalDate? =
        preferences.getString(sentKey(categoryId), null)?.let(LocalDate::parse)

    companion object {
        const val ACTION_REMIND_CATEGORY = "fr.timothesandt.pixelyear.REMIND_CATEGORY"
        const val EXTRA_CATEGORY = "category"
        private const val CHANNEL = "categories"
        private const val NOTIFICATION_ID = 2
        private const val SCHEDULED = "scheduled"
        private const val SENT = "sent_"
    }
}
