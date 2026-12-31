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

    /** L'année en trois blocs : janvier à avril, mai à août, septembre à décembre. */
    fun weekBlocks(year: Int): List<WeekBlock> = daysOf(year)
        .groupBy { (it.monthValue - 1) / 4 }
        .values.map(::WeekBlock)

    /** L'année en un seul bloc. */
    fun wholeYear(year: Int): WeekBlock = WeekBlock(daysOf(year))

    private fun daysOf(year: Int) = (1..Year.of(year).length()).map { LocalDate.ofYearDay(year, it) }
}

/** Des jours d'affilée d'une même année, découpés en semaines du lundi au dimanche. */
class WeekBlock internal constructor(val days: List<LocalDate>) {
    private val offset = days.first().dayOfWeek.value - 1

    /** Numéro de la semaine de [day] dans le bloc, à partir de 0. */
    fun weekOf(day: LocalDate): Int = (day.dayOfYear - days.first().dayOfYear + offset) / 7

    val weeks: Int get() = weekOf(days.last()) + 1
}
