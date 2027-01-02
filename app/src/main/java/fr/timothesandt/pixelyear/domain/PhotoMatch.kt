package fr.timothesandt.pixelyear.domain

import kotlin.math.abs

/**
 * Reconnaître l'original d'une copie réduite. On refait la réduction de chaque candidat et on la compare à la copie :
 * une seule erreur attribuerait à une photo la date et le lieu d'une autre, donc le moindre doute va à la personne.
 */
object PhotoMatch {
    enum class Verdict {
        /** C'est lui, sans aucun doute. */
        SAME,

        /** Ressemblant : rafale, retouche, photo renvoyée par messagerie. À la personne de dire. */
        CLOSE,
        OTHER,
    }

    /** Écarts entre deux images de mêmes dimensions, par couleur, de 0 à 255. */
    data class Difference(val mean: Double, val worst: Int)

    /** Côté des images réduites qui servent à écarter vite les candidats sans rapport. */
    const val PRINT = 16
    private const val PRINT_LIMIT = 14.0

    /** Une autre version d'Android peut compresser un rien autrement. Une rafale, elle, diffère bien plus. */
    private const val SAME_MEAN = 0.5
    private const val SAME_WORST = 8
    private const val CLOSE_MEAN = 14.0

    /** [print] : pixels d'une image réduite à [PRINT] × [PRINT]. Écart moyen, ou nul si rien ne se ressemble. */
    fun resemblance(copy: IntArray, candidate: IntArray): Double? = difference(copy, candidate)?.mean?.takeIf { it <= PRINT_LIMIT }

    /** Nul si les dimensions diffèrent. */
    fun difference(a: IntArray, b: IntArray): Difference? {
        if (a.size != b.size || a.isEmpty()) return null
        var total = 0L
        var worst = 0
        for (i in a.indices) {
            for (shift in intArrayOf(0, 8, 16)) {
                val gap = abs((a[i] shr shift and 0xFF) - (b[i] shr shift and 0xFF))
                total += gap
                if (gap > worst) worst = gap
            }
        }
        return Difference(total / (3.0 * a.size), worst)
    }

    fun verdict(difference: Difference?): Verdict = when {
        difference == null -> Verdict.OTHER
        difference.mean <= SAME_MEAN && difference.worst <= SAME_WORST -> Verdict.SAME
        difference.mean <= CLOSE_MEAN -> Verdict.CLOSE
        else -> Verdict.OTHER
    }

    /** Un original de ces dimensions, tourné ou non, donnerait-il une copie de [copy] ? */
    fun fits(width: Int, height: Int, copy: Pair<Int, Int>, longest: Int): Boolean {
        fun near(size: Pair<Int, Int>) = abs(size.first - copy.first) <= 1 && abs(size.second - copy.second) <= 1
        return near(PhotoRules.fit(width, height, longest)) || near(PhotoRules.fit(height, width, longest))
    }

    /**
     * Un JPEG sans ses en-têtes d'information : l'image elle-même. Deux fois la même réduction, sur le même
     * téléphone, donnent les mêmes octets ici, même si la date ou le lieu ont été ajoutés ensuite.
     * Nul si ce n'est pas un JPEG.
     */
    fun imageBytes(jpeg: ByteArray): ByteArray? {
        fun at(i: Int) = jpeg.getOrElse(i) { 0 }.toInt() and 0xFF
        if (at(0) != 0xFF || at(1) != 0xD8) return null
        val kept = mutableListOf<IntRange>()
        var i = 2
        while (i + 4 <= jpeg.size && at(i) == 0xFF) {
            val marker = at(i + 1)
            // L'image commence : tout le reste compte.
            if (marker == 0xDA) return kept.fold(ByteArray(0)) { all, range -> all + jpeg.copyOfRange(range.first, range.last + 1) } + jpeg.copyOfRange(i, jpeg.size)
            val end = i + 2 + (at(i + 2) shl 8) + at(i + 3)
            if (end <= i + 2 || end > jpeg.size) return null
            val isInformation = marker in 0xE0..0xEF || marker == 0xFE
            if (!isInformation) kept += i until end
            i = end
        }
        return null
    }
}
