package fr.timothesandt.pixelyear.sleep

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
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.SleepCheckRules
import fr.timothesandt.pixelyear.domain.SleepRules
import fr.timothesandt.pixelyear.domain.SleepScore
import fr.timothesandt.pixelyear.domain.SleepSession
import fr.timothesandt.pixelyear.reminder.ReminderReceiver
import fr.timothesandt.pixelyear.reminder.Reminders
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.label
import kotlinx.coroutines.CancellationException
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

/**
 * Cherche la nuit le matin, propose une note et demande « Comment as-tu dormi ? ».
 * Une alarme inexacte qui ne réveille pas le téléphone : elle sonne quand il sert de nouveau.
 */
class SleepWatch(private val app: PixelYearApplication) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val preferences = app.getSharedPreferences("sleep_watch", Context.MODE_PRIVATE)
    // Un seul fil : les demandes s'exécutent dans l'ordre où elles arrivent.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val turn = Mutex()

    private val settings get() = app.settings.sleep.value

    /** Qui lit : l'app est-elle sous les yeux de la personne ? */
    enum class Reading {
        /** L'app est ouverte : la note se voit, la notification serait de trop. */
        APP_OPEN,

        /** L'app est fermée : il faut l'accord de lecture en arrière-plan. */
        BACKGROUND,
    }

    /** Programme ou retire le prochain passage, selon les réglages et l'accord. */
    fun sync(): Job = scope.launch { turn.withLock { schedule(if (settings.enabled) access() else null) } }

    /** Lit la nuit et propose sa note, s'il y a lieu. */
    fun check(reading: Reading): Job = scope.launch {
        turn.withLock {
            if (!settings.enabled) {
                schedule(null)
                return@withLock
            }
            val access = access()
            // Programmé d'abord : un échec plus bas ne doit pas arrêter les passages suivants.
            schedule(access)
            if (access != SleepAccess.FULL && !(reading == Reading.APP_OPEN && access?.canRead == true)) return@withLock
            if (propose(reading)) schedule(access)
        }
    }

    /** Renvoie vrai si la nuit d'aujourd'hui a été trouvée. */
    private suspend fun propose(reading: Reading): Boolean {
        val category = category() ?: return false
        val now = app.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val instant = now.atZone(zone).toInstant()
        val sessions = attempt { app.sleepSource.sessions(today.minusDays(1).atStartOfDay(zone).toInstant(), instant) }
        val night = SleepRules.mainNight(sessions.orEmpty(), today, zone)?.takeIf { SleepRules.isSettled(it, instant) }
            ?: return false
        preferences.edit { putString(FOUND, today.toString()) }

        val score = SleepScore.of(night)
        if (!app.database.journalDao().applyAutomatic(today, category.id, score)) return true
        app.widgets.refresh()
        val displayed = notifications.activeNotifications.any { it.id == NOTIFICATION_ID && it.tag == "$today" }
        when {
            // La montre a corrigé la nuit : la notification encore affichée suit.
            displayed -> show(category, today, night, score)
            hasAsked(today) -> Unit
            // Vue dans l'app : ne pas la redemander ensuite.
            reading == Reading.APP_OPEN -> markAsked(today)
            app.categoryReminders.hasSent(category.id, today) || !notifications.areNotificationsEnabled() -> Unit
            else -> {
                markAsked(today)
                show(category, today, night, score)
            }
        }
        return true
    }

    /** La catégorie que la nuit note ; nulle si elle a été supprimée ou archivée. */
    suspend fun category(): CriterionEntity? =
        app.database.criterionDao().observeActive().first().find { it.id == settings.categoryId }

    /** La nuit note-t-elle [categoryId] ? Son rappel à heure fixe n'est alors qu'un secours. */
    fun concerns(categoryId: Long): Boolean = settings.enabled && settings.categoryId == categoryId

    /** A-t-on déjà demandé comment [day] a commencé ? */
    fun hasAsked(day: LocalDate): Boolean = preferences.getString(ASKED, null) == "$day"

    private fun markAsked(day: LocalDate) = preferences.edit { putString(ASKED, "$day") }

    /** « Garder » : la note proposée devient celle de la personne. */
    fun accept(day: LocalDate, categoryId: Long): Job = scope.launch {
        turn.withLock {
            app.database.journalDao().confirmAutomatic(day, categoryId)
            notifications.cancel("$day", NOTIFICATION_ID)
        }
    }

    /** La personne vient de noter ces catégories pour [day]. */
    fun dismiss(day: LocalDate, categoryIds: Collection<Long>) {
        if (settings.categoryId in categoryIds) notifications.cancel("$day", NOTIFICATION_ID)
    }

    /** Arrête tout : plus de passage, de question ni d'accord. Les notes déjà posées restent. */
    fun stop(): Job = scope.launch {
        turn.withLock {
            app.settings.saveSleep(settings.copy(enabled = false))
            schedule(null)
            cancelQuestions { true }
            attempt { app.sleepSource.revoke() }
        }
    }

    private suspend fun access(): SleepAccess? = attempt { app.sleepSource.access() }

    /** Santé Connect est une autre app : elle peut manquer, être en mise à jour ou retirer l'accord en cours de route. */
    private suspend fun <T> attempt(action: suspend () -> T): T? = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** [access] nul : pas de réponse cette fois-ci, on réessaiera. */
    private fun schedule(access: SleepAccess?) {
        val wanted = settings.enabled && (access == null || access == SleepAccess.FULL)
        if (!wanted) {
            pending(PendingIntent.FLAG_NO_CREATE)?.let {
                alarms.cancel(it)
                it.cancel()
            }
            return
        }
        val found = preferences.getString(FOUND, null)?.let(LocalDate::parse)
        val next = SleepCheckRules.next(app.now(), settings.from, settings.to, found)
        alarms.setWindow(
            AlarmManager.RTC,
            next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            Reminders.WINDOW.toMillis(),
            checkNotNull(pending(PendingIntent.FLAG_UPDATE_CURRENT)),
        )
    }

    private fun pending(flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        app,
        0,
        Intent(app, ReminderReceiver::class.java).setAction(ACTION_CHECK),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun cancelQuestions(which: (tag: String) -> Boolean) = notifications.activeNotifications
        .filter { it.id == NOTIFICATION_ID && which(it.tag) }
        .forEach { notifications.cancel(it.tag, it.id) }

    private fun show(category: CriterionEntity, day: LocalDate, night: SleepSession, score: Int) {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.sleep_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        // La question d'un autre matin n'a plus lieu d'être.
        cancelQuestions { it != "$day" }
        val keep = PendingIntent.getBroadcast(
            app,
            0,
            // Android ne compare pas les extras : l'adresse porte le jour et la catégorie.
            Intent(app, ReminderReceiver::class.java)
                .setAction(ACTION_ACCEPT)
                .setData("pixelyear:/sleep/$day/${category.id}".toUri()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notifications.notify(
            "$day",
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_year)
                .setContentTitle(app.getString(R.string.sleep_question))
                .setContentText(app.getString(R.string.sleep_question_detail, night.duration.label(), Score.format(score)))
                .setContentIntent(Destination.RateCategory(day, category.id).pendingIntent(app))
                .addAction(0, app.getString(R.string.sleep_keep, Score.format(score)), keep)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        const val ACTION_CHECK = "fr.timothesandt.pixelyear.CHECK_SLEEP"
        const val ACTION_ACCEPT = "fr.timothesandt.pixelyear.ACCEPT_SLEEP"
        private const val CHANNEL = "sleep"
        private const val NOTIFICATION_ID = 3
        private const val FOUND = "found_for"
        private const val ASKED = "asked_for"
    }
}
