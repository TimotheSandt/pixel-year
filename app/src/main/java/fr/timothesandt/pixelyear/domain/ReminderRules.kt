package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class ReminderKind(val time: LocalTime) {
    /** Le soir même. */
    EVENING(LocalTime.of(21, 30)),

    /** L'unique relance, le lendemain matin. */
    MORNING(LocalTime.of(9, 0)),
}

/** Un rappel prévu à [at], au sujet de la journée [day]. */
data class Reminder(val kind: ReminderKind, val day: LocalDate) {
    val at: LocalDateTime
        get() = when (kind) {
            ReminderKind.EVENING -> day.atTime(kind.time)
            ReminderKind.MORNING -> day.plusDays(1).atTime(kind.time)
        }
}

object ReminderRules {
    /** Le premier rappel strictement après [now]. */
    fun next(now: LocalDateTime): Reminder {
        val today = now.toLocalDate()
        return listOf(
            Reminder(ReminderKind.MORNING, today.minusDays(1)),
            Reminder(ReminderKind.EVENING, today),
            Reminder(ReminderKind.MORNING, today),
        ).first { it.at > now }
    }

    /**
     * Le rappel d'aujourd'hui dont l'heure est passée sans qu'il ait été envoyé, s'il y en a un.
     * Android peut le livrer en retard : le reprogrammer ne doit pas le perdre.
     */
    fun overdue(now: LocalDateTime, sentFor: (ReminderKind) -> LocalDate?): Reminder? {
        val today = now.toLocalDate()
        return listOf(Reminder(ReminderKind.EVENING, today), Reminder(ReminderKind.MORNING, today.minusDays(1)))
            .filter { it.at <= now }
            // Le soir venu, la relance du matin n'a plus lieu d'être.
            .maxByOrNull { it.at }
            ?.takeIf { reminder -> sentFor(reminder.kind).let { it == null || it < reminder.day } }
    }

    /**
     * Faut-il vraiment notifier, au moment où l'alarme sonne ?
     * Non si la journée est close, si ce rappel a déjà été envoyé, si l'alarme arrive
     * un autre jour que prévu, ou si la journée précède l'installation ([firstDay]).
     */
    fun shouldNotify(
        reminder: Reminder,
        today: LocalDate,
        globalScore: Int?,
        firstDay: LocalDate,
        alreadySentFor: LocalDate?,
    ): Boolean = !DayRules.isClosed(globalScore) &&
        reminder.at.toLocalDate() == today &&
        reminder.day >= firstDay &&
        (alreadySentFor == null || reminder.day > alreadySentFor)
}
