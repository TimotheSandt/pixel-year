package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class ReminderKind {
    /** Le soir même. */
    EVENING,

    /** L'unique relance, le lendemain matin. */
    MORNING,
}

private val END_OF_NIGHT = LocalTime.of(5, 0)

/**
 * Quand sonne un rappel réglé à [time] au sujet de la journée [day].
 * Réglé sur 0 h 30, il parle de la journée qui vient de finir.
 */
fun eveningOf(day: LocalDate, time: LocalTime): LocalDateTime =
    if (time < END_OF_NIGHT) day.plusDays(1).atTime(time) else day.atTime(time)

/**
 * L'heure est-elle passée, le même jour ? Un saut d'horloge peut livrer une alarme avant l'heure :
 * elle reste alors programmée, et sonnera au bon moment.
 */
internal fun LocalDateTime.isDue(now: LocalDateTime): Boolean = this <= now && toLocalDate() == now.toLocalDate()

data class ReminderSettings(val evening: LocalTime = LocalTime.of(21, 30), val followUp: Boolean = true) {
    /** Quand sonne le rappel [kind] de la journée [day]. */
    fun timeOf(kind: ReminderKind, day: LocalDate): LocalDateTime = when {
        kind == ReminderKind.MORNING -> day.plusDays(1).atTime(MORNING)
        else -> eveningOf(day, evening)
    }

    companion object {
        val MORNING: LocalTime = LocalTime.of(9, 0)
    }
}

/** Un rappel au sujet de la journée [day]. */
data class Reminder(val kind: ReminderKind, val day: LocalDate)

object ReminderRules {
    /** Le premier rappel strictement après [now]. */
    fun next(now: LocalDateTime, settings: ReminderSettings): Reminder =
        around(now.toLocalDate(), settings)
            .filter { settings.timeOf(it.kind, it.day) > now }
            .minBy { settings.timeOf(it.kind, it.day) }

    /**
     * Le rappel d'aujourd'hui dont l'heure est passée sans qu'il ait été envoyé, s'il y en a un.
     * Android peut le livrer en retard : le reprogrammer ne doit pas le perdre.
     */
    fun overdue(now: LocalDateTime, settings: ReminderSettings, sentFor: (ReminderKind) -> LocalDate?): Reminder? {
        val today = now.toLocalDate()
        return around(today, settings)
            .filter { settings.timeOf(it.kind, it.day).let { at -> at <= now && at.toLocalDate() == today } }
            // Le soir venu, la relance du matin n'a plus lieu d'être.
            .maxByOrNull { settings.timeOf(it.kind, it.day) }
            ?.takeIf { reminder -> sentFor(reminder.kind).let { it == null || it < reminder.day } }
    }

    private fun around(today: LocalDate, settings: ReminderSettings): List<Reminder> =
        listOf(today.minusDays(1), today, today.plusDays(1))
            .flatMap { day -> ReminderKind.entries.map { Reminder(it, day) } }
            .filter { it.kind == ReminderKind.EVENING || settings.followUp }

    /**
     * Faut-il vraiment notifier, au moment où l'alarme sonne ?
     * Non si la journée est close, si ce rappel a déjà été envoyé, si l'alarme arrive
     * avant l'heure ou un autre jour que prévu, ou si la journée précède l'installation ([firstDay]).
     */
    fun shouldNotify(
        reminder: Reminder,
        settings: ReminderSettings,
        now: LocalDateTime,
        globalScore: Int?,
        firstDay: LocalDate,
        alreadySentFor: LocalDate?,
    ): Boolean = !DayRules.isClosed(globalScore) &&
        (reminder.kind == ReminderKind.EVENING || settings.followUp) &&
        settings.timeOf(reminder.kind, reminder.day).isDue(now) &&
        reminder.day >= firstDay &&
        (alreadySentFor == null || reminder.day > alreadySentFor)
}
