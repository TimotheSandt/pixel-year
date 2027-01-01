package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class PaintSpotsTest {
    private val zooms = (0..180).map { it / 10.0 }
    private val days = listOf(1, 2, 3, 5, 8, 20, 60, 200, 1000)
    private fun at(days: Int, memorable: Boolean, zoom: Double) = PaintSpots.radiusAt(PaintSpots.radius(days, memorable), zoom)

    @Test
    fun `lisible de tout pres comme de tres loin`() {
        zooms.forEach { assertTrue("zoom $it", at(1, false, it) >= 10 - 1e-9) }
        assertEquals(10.0, at(1, false, 0.0), 1e-9)
        assertEquals("les très grandes se tassent", 18.4, at(1000, false, 0.0), 0.1)
        zooms.forEach { assertTrue(at(1000, true, it) <= 56 + 1e-9) }
    }

    @Test
    fun `plus de jours ou un souvenir memorable, jamais plus petit`() {
        for (zoom in zooms) {
            days.zipWithNext().forEach { (few, more) -> assertTrue("$few et $more au zoom $zoom", at(more, false, zoom) >= at(few, false, zoom) && at(more, true, zoom) >= at(few, true, zoom) - 1e-9) }
            days.forEach { assertTrue(at(it, true, zoom) >= at(it, false, zoom)) }
        }
        assertEquals("beaucoup pour un seul jour", 1.6, PaintSpots.radius(1, true) / PaintSpots.radius(1, false), 1e-9)
        assertEquals("un peu pour un endroit déjà grand", 1.15, PaintSpots.radius(1000, true) / PaintSpots.radius(1000, false), 0.04)
    }

    @Test
    fun `aucun saut pendant un zoom, et la carte redit la meme courbe`() {
        val fine = (0..18_000).map { it / 1000.0 }
        days.forEach { count -> fine.zipWithNext().forEach { (a, b) -> assertTrue("$count jours au zoom $a", abs(at(count, false, a) - at(count, false, b)) < 0.05) } }
        val usual = PaintSpots.radius(3, false)
        PaintSpots.zoomSteps.zipWithNext().forEach { (from, to) ->
            val middle = (PaintSpots.radiusAt(usual, from) + PaintSpots.radiusAt(usual, to)) / 2
            assertEquals(middle, PaintSpots.radiusAt(usual, (from + to) / 2), 0.5)
        }
    }

    private fun spot(x: Double, score: Int?, seed: Int = 5, radius: Double = 20.0) = PaintSpot(x, 50.0, radius, radius, score, seed)
    private fun IntArray.at(x: Int) = this[50 * 200 + x]
    private fun hue(color: Int) = Triple(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF)

    @Test
    fun `deux taches voisines se melangent par leur note, et se separent de loin`() {
        val (red, green) = spot(80.0, 10) to spot(112.0, 75)
        val image = PaintSpots.paint(listOf(red, green), 200, 100, 1.0)
        assertTrue("de la peinture entre les deux", image.at(96) ushr 24 > 200)
        val (r, g, b) = hue(image.at(96))
        assertTrue("du jaune ou de l'orange, pas du marron : $r $g $b", r > 200 && g > 110 && b < 130)
        val apart = PaintSpots.paint(listOf(spot(40.0, 10), spot(160.0, 75)), 200, 100, 1.0)
        assertEquals(0, apart.at(100) ushr 24)
    }

    @Test
    fun `la meme forme a chaque fois, une autre pour un autre endroit, neutre sans note`() {
        fun image(seed: Int, score: Int?) = PaintSpots.paint(listOf(spot(100.0, score, seed)), 200, 100, 1.0)
        assertArrayEquals(image(5, 50), image(5, 50))
        assertTrue(!image(5, 50).contentEquals(image(6, 50)))
        val (r, g, b) = hue(image(5, null).at(100))
        assertTrue("$r $g $b", abs(r - g) < 25 && abs(g - b) < 30)
        assertArrayEquals("rien à peindre", IntArray(200 * 100), PaintSpots.paint(emptyList(), 200, 100, 1.0))
    }

    @Test
    fun `une petite tache se touche comme un bouton, une grande partout`() {
        val spots = listOf(PaintSpot(50.0, 50.0, 10.5, 10.5, 50, 1), PaintSpot(150.0, 50.0, 44.0, 44.0, 50, 2))
        assertEquals(0, PaintSpots.touched(spots, 50.0, 73.0))
        assertNull(PaintSpots.touched(spots, 50.0, 75.0))
        assertEquals(1, PaintSpots.touched(spots, 150.0, 92.0))
    }

    /** Des lieux alignés, en kilomètres vers l'est, à l'équateur. */
    private fun line(vararg kilometres: Double) = kilometres.map { Place(0.0, it / 111.32) to 3 }

    @Test
    fun `seuls les endroits vraiment proches se melangent, sans chaine`() {
        fun same(kilometres: Double, zoom: Double) = PaintSpots.groups(line(0.0, kilometres), zoom).toSet().size == 1
        assertTrue(same(5.0, 9.0) && same(27.0, 9.0))
        assertTrue(!same(29.0, 9.0) && !same(50.0, 6.0))
        assertTrue("trop loin pour les distinguer", same(100.0, 2.0))
        val chain = PaintSpots.groups(line(0.0, 20.0, 40.0, 60.0), 9.0)
        assertTrue("$chain", chain[0] != chain[2] && chain[1] != chain[3] && chain[0] != chain[3])
    }

    @Test
    fun `le meme partage et la meme image dans un autre ordre`() {
        val random = Random(4)
        val places = List(200) { Place(random.nextDouble(44.0, 46.0), random.nextDouble(4.0, 7.0)) to random.nextInt(1, 40) }
        fun parts(all: List<Pair<Place, Int>>) = PaintSpots.groups(all, 7.0).withIndex().groupBy({ it.value }, { all[it.index].first }).values.map { it.toSet() }.toSet()
        assertEquals(parts(places), parts(places.shuffled(random)))
        parts(places).forEach { group -> group.forEach { a -> group.forEach { b -> assertTrue(PlaceRules.distance(a, b) <= 28_000) } } }
        val spots = List(30) { PaintSpot(random.nextDouble(200.0), random.nextDouble(100.0), 15.0, 15.0, it * 3, it + 1, 1.0 + it, it % 6) }
        val (one, other) = PaintSpots.paint(spots, 200, 100, 1.0) to PaintSpots.paint(spots.shuffled(random), 200, 100, 1.0)
        assertTrue("à un arrondi près", one.indices.all { i -> listOf(24, 16, 8, 0).all { abs((one[i] ushr it and 0xFF) - (other[i] ushr it and 0xFF)) <= 1 } })
    }

    @Test
    fun `deux taches de groupes differents qui se touchent laissent voir la carte`() {
        fun pair(group: Int) = PaintSpots.paint(listOf(spot(80.0, 10), PaintSpot(112.0, 50.0, 20.0, 20.0, 75, 9, group = group)), 200, 100, 1.0)
        assertTrue("à 5 km, mélangées", pair(0).at(96) ushr 24 > 200)
        val apart = pair(1)
        assertTrue("à 50 km, un trou", (86..106).count { apart.at(it) ushr 24 < 90 } >= 5)
        assertTrue("et deux vraies taches", apart.at(80) ushr 24 > 200 && apart.at(112) ushr 24 > 200)
        val (r, g, b) = hue(apart.at(88))
        assertTrue("chacune sa couleur : $r $g $b", r > 180 && g < 110)
        val close = PaintSpots.paint(listOf(PaintSpot(95.0, 50.0, 10.5, 10.0, 10, 3), PaintSpot(105.0, 50.0, 10.5, 10.0, 75, 4, group = 1)), 200, 100, 1.0, gap = 3.0)
        assertTrue("même très serrées, aucune ne disparaît", close.at(89) ushr 24 > 200 && close.at(111) ushr 24 > 200 && close.at(100) ushr 24 < 60)
    }

    @Test
    fun `un jour isole ne change pas la couleur d'une ville`() {
        fun image(other: Int) = PaintSpots.paint(listOf(spot(90.0, 80, radius = 30.0), PaintSpot(100.0, 50.0, 30.0, 30.0, 10, 9, PaintSpots.weight(other) / PaintSpots.weight(200))), 200, 100, 1.0)
        val (r, _, _) = hue(image(1).at(92))
        val (mixed, _, _) = hue(image(200).at(92))
        assertTrue("$r puis $mixed", r < 110 && mixed > 200)
    }

    @Test
    fun `trois cents endroits, sans faire attendre`() {
        val random = Random(8)
        val places = List(300) { Place(random.nextDouble(44.0, 46.0), random.nextDouble(4.0, 7.0)) to random.nextInt(1, 40) }
        val start = System.nanoTime()
        repeat(5) {
            val groups = PaintSpots.groups(places, 7.0)
            PaintSpots.paint(places.indices.map { PaintSpot(random.nextDouble(600.0), random.nextDouble(1100.0), 15.0, 20.0, 50, it + 1, 1.0, groups[it]) }, 450, 825, 0.75)
        }
        val spent = (System.nanoTime() - start) / 5_000_000
        println("taches : 300 endroits en $spent ms")
        assertTrue("$spent ms", spent < 1_500)
    }
}
