package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * L'heure où une journée finit : ce qui est vécu avant elle compte pour la veille. Minuit par défaut.
 * Seule règle qui dit quel jour on est ; l'app la lit par `PixelYearApplication.today()`.
 *
 * Des heures entières seulement : au passage à l'heure d'hiver, 3 h redevient 2 h, et 2 h 30 ferait revenir la veille.
 */
data class DayEnd(val hour: Int = 0) {
    init {
        require(hour in 0..LATEST) { "Fin de journée hors limites : $hour" }
    }

    val time: LocalTime get() = LocalTime.of(hour, 0)

    /** La journée qu'on vit à [now]. */
    fun dayOf(now: LocalDateTime): LocalDate = if (now.hour < hour) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** L'instant où commence la journée [day]. */
    fun startOf(day: LocalDate, zone: ZoneId): ZonedDateTime = day.atTime(time).atZone(zone)

    /**
     * Un moment noté à [clock] est-il dans la nuit qui termine sa journée, donc après tous ceux du soir ?
     * [before] : l'heure qu'il avait et ce qu'on en savait. Corriger une heure de la nuit ne le fait pas changer
     * de bout de journée, même si la fin de journée a été réglée autrement depuis.
     */
    fun isAfterMidnight(clock: LocalTime, before: Pair<LocalTime, Boolean>? = null): Boolean =
        if (before != null && before.first.hour < LATEST && clock.hour < LATEST) before.second else clock.hour < hour

    companion object {
        const val LATEST = 6
    }
}
