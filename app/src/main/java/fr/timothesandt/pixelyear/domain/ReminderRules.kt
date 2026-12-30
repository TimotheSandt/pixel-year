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
