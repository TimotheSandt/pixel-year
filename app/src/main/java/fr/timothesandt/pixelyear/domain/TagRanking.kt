package fr.timothesandt.pixelyear.domain

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Un tag et ce à quoi ressemblent, pour le modèle, un texte et une photo qui le méritent. */
class TagVector(val name: String, val text: FloatArray, val photo: FloatArray)

/**
 * Classe les tags du plus au moins probable pour des textes et des photos déjà changés en vecteurs par le modèle.
 * Un ordre, jamais une décision : sur des exemples jamais vus, le bon tag était dans les cinq premiers 43 fois sur 49
 * pour un texte et 53 fois sur 55 pour une photo, mais un tag choisi seul était faux une fois sur quatre.
 */
class TagRanking(
    private val base: List<TagVector>,
    /** Vecteurs de textes ordinaires : certains tags plaisent à tous les textes, il faut en tenir compte. */
    private val ordinary: List<FloatArray>,
) {
    private val levels = mutableMapOf<String, Level>()

    private class Level(val mean: Double, val spread: Double)

    val names: List<String> get() = base.map { it.name }

    fun vectorOf(name: String): TagVector = base.first { it.name == name }

    /** Ceux de la personne ([own]) s'ajoutent à ceux de base. */
    fun forText(text: FloatArray, own: List<TagVector> = emptyList()): List<String> = scoreText(text, own).map { it.name }

    /** Du plus au moins probable, avec leur note : l'écart à ce que donnent des textes ordinaires. */
    fun scoreText(text: FloatArray, own: List<TagVector> = emptyList()): List<TagScore> =
        (base + own).map { TagScore(it.name, standing(it, text)) }.sortedByDescending { it.score }

    fun forPhoto(photo: FloatArray, own: List<TagVector> = emptyList()): List<String> = scorePhoto(photo, own).map { it.name }

    fun scorePhoto(photo: FloatArray, own: List<TagVector> = emptyList()): List<TagScore> =
        (base.filter { it.name !in TEXT_ONLY } + own).map { TagScore(it.name, dot(it.photo, photo)) }.sortedByDescending { it.score }

    private fun standing(tag: TagVector, text: FloatArray): Double {
        val level = levels.getOrPut(tag.name) {
            val usual = ordinary.map { dot(tag.text, it) }
            val mean = usual.average()
            Level(mean, sqrt(usual.sumOf { (it - mean) * (it - mean) } / usual.size))
        }
        return (dot(tag.text, text) - level.mean) / level.spread
    }

    companion object {
        const val SHOWN = 5

        /**
         * Jamais d'après une photo : une image ne les montre pas, et le modèle en mettait un parmi ses cinq idées pour 33
         * photos ordinaires sur 67. Un texte peut toujours les proposer.
         */
        private val TEXT_ONLY = setOf("deuil", "dispute", "maladie")

        /** Mélange plusieurs classements : le premier de chacun, puis le deuxième… */
        fun merge(rankings: List<List<String>>, count: Int = SHOWN): List<String> {
            val longest = rankings.maxOfOrNull { it.size } ?: 0
            return (0 until longest).flatMap { place -> rankings.mapNotNull { it.getOrNull(place) } }.distinct().take(count)
        }

        /** De longueur un : comparer deux vecteurs n'est alors plus qu'une somme de produits. */
        fun normalize(vector: FloatArray): FloatArray {
            val length = sqrt(dot(vector, vector))
            return if (length == 0.0) vector else FloatArray(vector.size) { (vector[it] / length).toFloat() }
        }

        private fun dot(a: FloatArray, b: FloatArray): Double {
            require(a.size == b.size) { "Vecteurs de tailles différentes" }
            var sum = 0.0
            for (i in a.indices) sum += a[i].toDouble() * b[i]
            return sum
        }

        /** Trois entiers (dimension, tags, textes ordinaires), puis par tag son nom et ses deux vecteurs, puis les textes. */
        fun read(input: InputStream): TagRanking {
            val data = ByteBuffer.wrap(input.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val (dimension, tags, texts) = List(3) { data.int }
            fun vector() = FloatArray(dimension) { data.float }
            val base = List(tags) {
                val name = ByteArray(data.short.toInt()).also(data::get)
                TagVector(String(name), vector(), vector())
            }
            return TagRanking(base, List(texts) { vector() })
        }
    }
}
