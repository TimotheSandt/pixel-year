package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChanceTest {
    private fun apart(count: Int) = BooleanArray(count)

    @Test
    fun `loi normale - valeurs connues`() {
        assertEquals(1.0, Chance.twoSided(0.0), 1e-6)
        assertEquals(0.05, Chance.twoSided(1.959964), 1e-6)
        assertEquals(0.0026998, Chance.twoSided(3.0), 1e-6)
    }

    @Test
    fun `meme probabilite que le test de Student`() {
        // r = 0,632 pour 10 jours : 5 % dans les tables. r = 0,361 pour 30 jours aussi.
        fun of(r: Double, count: Int): Double {
            val x = DoubleArray(count) { if (it < count / 2) -1.0 else 1.0 }
            // De moyenne nulle dans chaque moitié : seul [r] lie les deux.
            val noise = DoubleArray(count) { if (it % (count / 2) % 2 == 0) 1.0 else -1.0 }.let { all ->
                val half = all.take(count / 2).average()
                DoubleArray(count) { all[it] - half }
            }
            val size = kotlin.math.sqrt(noise.sumOf { it * it } / count)
            return Chance.probability(x, DoubleArray(count) { r * x[it] + kotlin.math.sqrt(1 - r * r) * noise[it] / size }, apart(count))
        }
        assertEquals(0.05, of(0.632, 10), 0.002)
        assertEquals(0.05, of(0.361, 30), 0.002)
    }

    @Test
    fun `des jours voisins pareils comptent pour moins de jours`() {
        val x = DoubleArray(40) { if (it in 10 until 20) 1.0 else 0.0 }
        val y = DoubleArray(40) { if (it in 12 until 24) 70.0 else 50.0 }
        val following = BooleanArray(40) { it > 0 }
        assertTrue(Chance.probability(x, y, following) > 20 * Chance.probability(x, y, apart(40)))
    }

    @Test
    fun `rien a comparer - aucune certitude`() {
        assertEquals(1.0, Chance.probability(DoubleArray(10) { 1.0 }, DoubleArray(10) { it.toDouble() }, apart(10)), 0.0)
        assertEquals(emptyList<Boolean>(), Chance.kept(emptyList()))
    }

    @Test
    fun `plusieurs comparaisons - le seuil se resserre`() {
        assertEquals(listOf(true), Chance.kept(listOf(0.04)))
        assertEquals("seul parmi cent, il peut être un hasard", 0, Chance.kept(listOf(0.04) + List(99) { 0.5 }).count { it })
        assertEquals(listOf(true, true, false), Chance.kept(listOf(0.001, 0.03, 0.2)))
    }

    @Test
    fun `des notes au hasard ne donnent presque jamais d'ecart`() {
        val random = Random(5)
        // 200 années sans aucun lien, avec des jours voisins qui se suivent, et 40 tags chacune.
        val wrong = (1..200).count {
            var level = 0.0
            val scores = DoubleArray(300) { level = 0.5 * level + random.nextDouble(-20.0, 20.0); 50 + level }
            val following = BooleanArray(300) { it > 0 }
            val found = List(40) { tag ->
                // Une moitié des tags est posée par semaines entières.
                val has = if (tag % 2 == 0) DoubleArray(300) { if (random.nextInt(10) == 0) 1.0 else 0.0 } else BooleanArray(43) { random.nextInt(6) == 0 }.let { weeks -> DoubleArray(300) { if (weeks[it / 7]) 1.0 else 0.0 } }
                Chance.probability(has, scores, following)
            }
            Chance.kept(found).any { it }
        }
        assertTrue("$wrong années sur 200 avec un écart inventé", wrong <= 20)
    }

    @Test
    fun `entre deux mois - un vrai changement se voit, et le hasard passe rarement`() {
        val all = BooleanArray(30) { it > 0 }
        fun series(random: java.util.Random, level: Double) = DoubleArray(30).also { days ->
            // Chaque jour ressemble un peu à celui d'avant.
            var last = random.nextGaussian() * 10
            days.indices.forEach { i -> last = 0.4 * last + random.nextGaussian() * 10; days[i] = level + last }
        }
        fun share(gap: Double) = java.util.Random(7).let { random -> (1..2_000).count { Chance.between(series(random, 50.0), all, series(random, 50.0 + gap), all) <= Chance.FALSE_SHARE } / 2_000.0 }
        assertTrue("sans changement : ${share(0.0)}", share(0.0) < 0.1)
        assertTrue("deux points de plus : ${share(20.0)}", share(20.0) > 0.95)
    }
}
