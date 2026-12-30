package fr.timothesandt.pixelyear.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.temporal.TemporalAdjusters

object YearCalendar {
    /** Jours restants après [today] jusqu'au 31 décembre inclus : 0 le 31 décembre. */
    fun daysRemaining(today: LocalDate): Int = today.lengthOfYear() - today.dayOfYear

    /**
     * Semaines de [year], du lundi au dimanche. Chaque semaine a 7 cases ;
     * celles qui tombent hors de l'année valent `null`.
     */
    fun weeks(year: Int): List<List<LocalDate?>> {
        val lastDay = Year.of(year).atDay(Year.of(year).length())
        val firstMonday = LocalDate.of(year, 1, 1)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return generateSequence(firstMonday) { it.plusWeeks(1) }
            .takeWhile { it <= lastDay }
            .map { monday -> List(7) { monday.plusDays(it.toLong()).takeIf { day -> day.year == year } } }
            .toList()
    }
}
