package fr.timothesandt.pixelyear.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Séparer un écart solide d'un écart dû au hasard. Avec 60 tags et 10 catégories, 660 comparaisons sont faites d'un
 * coup : à une chance sur vingt chacune, une trentaine sortiraient sans que rien n'existe.
 */
object Chance {
    /** Parmi les écarts retenus, la part qu'on accepte de devoir au hasard. */
    const val FALSE_SHARE = 0.05

    /**
     * La probabilité de voir un lien au moins aussi fort entre [x] et [y] si rien ne les liait (corrélation, test de
     * Student à deux côtés). [follows] : ce jour suit-il le précédent de la liste ? Deux jours voisins sont souvent pareils
     * (une semaine de vacances n'est pas sept preuves), donc ils comptent pour moins de jours (correction de Bartlett).
     */
    fun probability(x: DoubleArray, y: DoubleArray, follows: BooleanArray): Double {
        val count = x.size
        val (meanX, meanY) = x.average() to y.average()
        var squareX = 0.0
        var squareY = 0.0
        var product = 0.0
        var nextX = 0.0
        var nextY = 0.0
        var neighbours = 0
        for (i in 0 until count) {
            val (a, b) = x[i] - meanX to y[i] - meanY
            squareX += a * a
            squareY += b * b
            product += a * b
            if (i > 0 && follows[i]) {
                nextX += a * (x[i - 1] - meanX)
                nextY += b * (y[i - 1] - meanY)
                neighbours++
            }
        }
        if (squareX < TINY || squareY < TINY) return 1.0
        val likeness = product * product / (squareX * squareY)
        val alike = if (neighbours == 0) 0.0 else (nextX / neighbours / (squareX / count)).coerceIn(0.0, 1.0) * (nextY / neighbours / (squareY / count)).coerceIn(0.0, 1.0)
        val freedom = count * (1 - alike) / (1 + alike) - 2
        if (freedom < 1) return 1.0
        if (likeness > 1 - TINY) return 0.0
        // Student ramené à la loi normale (Wallace, 1959).
        return twoSided((8 * freedom + 1) / (8 * freedom + 3) * sqrt(-freedom * ln(1 - likeness)))
    }

    /** Lesquels garder parmi des comparaisons faites ensemble (Benjamini et Hochberg, 1995). */
    fun kept(probabilities: List<Double>): List<Boolean> {
        val limit = probabilities.sorted().withIndex().lastOrNull { (i, p) -> p <= FALSE_SHARE * (i + 1) / probabilities.size }?.value ?: -1.0
        return probabilities.map { it <= limit }
    }

    /** Hors de [-z, z] dans la loi normale, à un dix-millionième près (Abramowitz et Stegun, 7.1.26). */
    internal fun twoSided(z: Double): Double {
        val x = abs(z) / sqrt(2.0)
        val t = 1 / (1 + 0.3275911 * x)
        return t * (0.254829592 + t * (-0.284496736 + t * (1.421413741 + t * (-1.453152027 + t * 1.061405429)))) * exp(-x * x)
    }

    private const val TINY = 1e-9
}
