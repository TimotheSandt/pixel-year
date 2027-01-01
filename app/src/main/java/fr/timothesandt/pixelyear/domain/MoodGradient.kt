package fr.timothesandt.pixelyear.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Couleurs des notes, en ARGB opaque : utilisables par Compose comme par les widgets. */
object MoodGradient {
    const val DARK_INK = 0xFF0C0A12.toInt()
    const val WHITE_INK = 0xFFFFFFFF.toInt()

    /** Une couleur par point, de 0 à 10. */
    val stops: List<Int> = listOf(
        0xFFC8324F, 0xFFDD5247, 0xFFEE7540, 0xFFF59547, 0xFFF8B554, 0xFFF9D25C,
        0xFFB9C968, 0xFF6FBE75, 0xFF45B97F, 0xFF42ADA0, 0xFF4A90FF,
    ).map { it.toInt() }

    /** Couleur d'une note, interpolée canal par canal entre les deux points voisins. */
    fun colorOf(score: Int): Int {
        Score.requireValid(score)
        val index = score / 10
        val from = stops[index]
        val to = stops[min(index + 1, stops.lastIndex)]
        val fraction = score % 10 / 10.0
        fun channel(shift: Int): Int {
            val a = from shr shift and 0xFF
            val b = to shr shift and 0xFF
            return (a + (b - a) * fraction).roundToInt() shl shift
        }
        return 0xFF000000.toInt() or channel(16) or channel(8) or channel(0)
    }

    /** Couleur du texte posé sur [background] : la plus contrastée des deux encres. */
    fun inkOn(background: Int): Int =
        if (contrast(DARK_INK, background) >= contrast(WHITE_INK, background)) DARK_INK else WHITE_INK

    /** Rapport de contraste WCAG, de 1 à 21. */
    fun contrast(first: Int, second: Int): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val value = (color shr shift and 0xFF) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }
}
