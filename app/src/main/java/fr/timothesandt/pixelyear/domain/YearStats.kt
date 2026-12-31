package fr.timothesandt.pixelyear.domain

import java.time.LocalDate

/** Une journée et sa valeur : note globale ou estimation. */
data class ScoredDay(val date: LocalDate, val score: Int)

/** Une note extrême et toutes les dates où elle a été atteinte, dans l'ordre. */
data class Extreme(val score: Int, val dates: List<LocalDate>)

data class YearStats(val average: Double, val highest: Extreme, val lowest: Extreme) {
    companion object {
        /** Statistiques des journées notées de [year], ou `null` s'il n'y en a aucune. */
        fun of(year: Int, days: List<ScoredDay>): YearStats? {
            val inYear = days.filter { it.date.year == year }
            if (inYear.isEmpty()) return null
            return YearStats(
                average = inYear.map { it.score }.average(),
                highest = extreme(inYear, inYear.maxOf { it.score }),
                lowest = extreme(inYear, inYear.minOf { it.score }),
            )
        }

        private fun extreme(days: List<ScoredDay>, score: Int) =
            Extreme(score, days.filter { it.score == score }.map { it.date }.sorted())
    }
}
