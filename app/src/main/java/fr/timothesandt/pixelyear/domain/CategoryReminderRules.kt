package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Rappel d'une seule catégorie, chaque jour à son heure. Une journée y est désignée par sa date. */
object CategoryReminderRules {
    /** La journée dont le rappel sonnera en premier, strictement après [now]. */
    fun next(now: LocalDateTime, time: LocalTime, end: DayEnd = DayEnd()): LocalDate =
        generateSequence(now.toLocalDate().minusDays(1)) { it.plusDays(1) }.first { eveningOf(it, time, end) > now }

    /** La journée dont l'heure est passée aujourd'hui sans rappel envoyé, s'il y en a une. */
    fun overdue(now: LocalDateTime, time: LocalTime, sentFor: LocalDate?, end: DayEnd = DayEnd()): LocalDate? =
        next(now, time, end).minusDays(1).takeIf { day ->
            eveningOf(day, time, end).isDue(now, end) && (sentFor == null || sentFor < day)
        }

    /**
     * Faut-il vraiment notifier, au moment où l'alarme sonne ?
     * [noted] : la catégorie est déjà notée ce jour-là, pour la journée ou dans un moment.
     */
    fun shouldNotify(
        day: LocalDate,
        time: LocalTime,
        now: LocalDateTime,
        noted: Boolean,
        firstDay: LocalDate,
        sentFor: LocalDate?,
        end: DayEnd = DayEnd(),
    ): Boolean = !noted &&
        eveningOf(day, time, end).isDue(now, end) &&
        day >= firstDay &&
        (sentFor == null || sentFor < day)
}
