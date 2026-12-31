package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Rappel d'une seule catégorie, chaque jour à son heure. Une journée y est désignée par sa date. */
object CategoryReminderRules {
    /** La journée dont le rappel sonnera en premier, strictement après [now]. */
    fun next(now: LocalDateTime, time: LocalTime): LocalDate =
        generateSequence(now.toLocalDate().minusDays(1)) { it.plusDays(1) }.first { eveningOf(it, time) > now }

    /** La journée dont l'heure est passée aujourd'hui sans rappel envoyé, s'il y en a une. */
    fun overdue(now: LocalDateTime, time: LocalTime, sentFor: LocalDate?): LocalDate? =
        next(now, time).minusDays(1).takeIf { day ->
            eveningOf(day, time).toLocalDate() == now.toLocalDate() && (sentFor == null || sentFor < day)
        }

    /**
     * Faut-il vraiment notifier, au moment où l'alarme sonne ?
     * [noted] : la catégorie est déjà notée ce jour-là, pour la journée ou dans un moment.
     */
    fun shouldNotify(
        day: LocalDate,
        time: LocalTime,
        today: LocalDate,
        noted: Boolean,
        firstDay: LocalDate,
        sentFor: LocalDate?,
    ): Boolean = !noted &&
        eveningOf(day, time).toLocalDate() == today &&
        day >= firstDay &&
        (sentFor == null || sentFor < day)
}
