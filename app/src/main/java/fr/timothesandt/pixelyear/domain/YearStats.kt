package fr.timothesandt.pixelyear.domain

import java.time.LocalDate

/** Une journée et sa valeur. [fromPeriod] : la note est celle d'une période, pas la sienne. */
data class ScoredDay(val date: LocalDate, val score: Int, val fromPeriod: Boolean = false)

/** Une note extrême et toutes les dates où elle a été atteinte, dans l'ordre. */
data class Extreme(val score: Int, val dates: List<LocalDate>)

data class YearStats(val average: Double, val highest: Extreme, val lowest: Extreme) {
    companion object {
        /**
         * Statistiques des journées notées de [year], ou `null` s'il n'y en a aucune.
         * Chaque jour d'une période compte dans la moyenne. La plus haute et la plus basse sont cherchées parmi
         * les journées notées une par une : une période en donnerait des dizaines à la fois.
         */
        fun of(year: Int, days: List<ScoredDay>): YearStats? = of(days.filter { it.date.year == year })

        /** Les mêmes, pour un mois ou pour plusieurs années. */
        fun of(scored: List<ScoredDay>): YearStats? {
            if (scored.isEmpty()) return null
            val single = scored.filterNot { it.fromPeriod }.ifEmpty { scored }
            return YearStats(
                average = scored.map { it.score }.average(),
                highest = extreme(single, single.maxOf { it.score }),
                lowest = extreme(single, single.minOf { it.score }),
            )
        }

        private fun extreme(days: List<ScoredDay>, score: Int) =
            Extreme(score, days.filter { it.score == score }.map { it.date }.sorted())
    }
}
