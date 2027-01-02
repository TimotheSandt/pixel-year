package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.YearMonth

/** Le dernier jour d'un mois ou d'une année. Nul pour « depuis le début », qui ne finit pas. */
val RecapScope.lastDay: LocalDate?
    get() = when (this) {
        is RecapScope.Month -> month.atEndOfMonth()
        is RecapScope.Year -> LocalDate.of(year, 12, 31)
        RecapScope.All -> null
    }

/** « de mars 2026 », « de 2026 », « depuis le début » : après « ton récap ». */
val RecapScope.inText: String
    get() = when (this) {
        is RecapScope.Month -> French.of(French.monthOf(month))
        is RecapScope.Year -> "de $year"
        RecapScope.All -> "depuis le début"
    }

/** « Récap de mars 2026 », « Récap 2026 ». */
val RecapScope.inTitle: String get() = if (this is RecapScope.Year) title else inText

/** Quand un récap se fait tout seul : à la fin de son mois ou de son année, l'heure de fin de journée comprise. */
object RecapCalendar {
    /**
     * Les mois et les années finis avant [today] (`app.today()`) et après [seen], dernier jour déjà annoncé. Du plus ancien au plus
     * récent, une année après son mois de décembre.
     */
    fun finished(seen: LocalDate, today: LocalDate): List<RecapScope> =
        generateSequence(YearMonth.from(seen)) { it.plusMonths(1) }.takeWhile { it < YearMonth.from(today) }
            .filter { it.atEndOfMonth() > seen }
            .flatMap { month -> listOfNotNull(RecapScope.Month(month), RecapScope.Year(month.year).takeIf { month.monthValue == 12 }) }.toList()

    /** Ceux que l'IA fait seule : le dernier mois et la dernière année, jamais tout le retard. */
    fun toWrite(finished: List<RecapScope>): List<RecapScope> = listOfNotNull(finished.lastOrNull { it is RecapScope.Month }, finished.lastOrNull { it is RecapScope.Year })
}
