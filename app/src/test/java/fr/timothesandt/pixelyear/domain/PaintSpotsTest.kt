package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PaintSpotsTest {
    private val zooms = (0..180).map { it / 10.0 }
    private val days = listOf(1, 2, 3, 5, 8, 20, 60, 200, 1000)
    private fun at(days: Int, memorable: Boolean, zoom: Double) = PaintSpots.radiusAt(PaintSpots.radius(days, memorable), zoom)

    @Test
    fun `lisible de tout pres comme de tres loin`() {
        zooms.forEach { assertTrue("zoom $it", at(1, false, it) >= 10.5 - 1e-9) }
        assertTrue(at(1, false, 0.0) >= 14 - 1e-9 && at(1, false, 3.3) >= 14 - 1e-9)
        assertTrue("les très grandes se tassent", at(1000, false, 0.0) < 30)
        zooms.forEach { assertTrue(at(1000, true, it) <= 56 + 1e-9) }
    }

    @Test
    fun `plus de jours ou un souvenir memorable, jamais plus petit`() {
        for (zoom in zooms) {
            days.zipWithNext().forEach { (few, more) -> assertTrue("$few et $more au zoom $zoom", at(more, false, zoom) >= at(few, false, zoom) && at(more, true, zoom) >= at(few, true, zoom) - 1e-9) }
            days.forEach { assertTrue(at(it, true, zoom) >= at(it, false, zoom)) }
        }
        assertEquals("beaucoup pour un seul jour", 1.6, PaintSpots.radius(1, true) / PaintSpots.radius(1, false), 1e-9)
        assertEquals("un peu pour un endroit déjà grand", 1.15, PaintSpots.radius(1000, true) / PaintSpots.radius(1000, false), 0.02)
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
}
