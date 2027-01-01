package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QuoteLayoutTest {
    private val screen = Box(0.0, 0.0, 400.0, 500.0)
    private fun quote(key: String, x: Double, y: Double, radius: Double = 12.0) = QuoteToPlace(key, ScreenPoint(x, y), radius, 150.0, 50.0)
    private fun place(quotes: List<QuoteToPlace>, taken: List<Box> = emptyList(), before: Map<String, ScreenOffset> = emptyMap()) =
        QuoteLayout.place(quotes, screen, taken, quotes.map { Box(it.at.x, it.at.y, it.at.x, it.at.y).grown(it.radius) }, before)

    @Test
    fun `jamais l'une sur l'autre, ni sous un bouton, ni pointe croisee ou cachee`() {
        val random = Random(5)
        val button = Box(330.0, 370.0, 400.0, 500.0)
        var shown = 0
        repeat(300) {
            val quotes = List(10) { quote("$it", random.nextDouble(-50.0, 450.0), random.nextDouble(-50.0, 550.0), random.nextDouble(10.0, 56.0)) }
            val placed = place(quotes, listOf(button))
            shown += placed.size
            assertTrue(placed.size <= QuoteLayout.MOST)
            placed.forEachIndexed { i, one ->
                assertTrue(one.box in screen && one.at in screen && !one.box.touches(button))
                assertEquals("la pointe part du bord", one.from, one.box.nearest(one.at))
                placed.drop(i + 1).forEach { other ->
                    assertFalse(one.box.touches(other.box))
                    assertFalse(QuoteLayout.cross(one.from, one.at, other.from, other.at))
                    assertFalse(QuoteLayout.crosses(one.from, one.at, other.box) || QuoteLayout.crosses(other.from, other.at, one.box))
                }
            }
        }
        assertTrue("$shown en 300 écrans", shown > 600)
    }

    @Test
    fun `la place la plus proche d'abord, et elle se garde`() {
        val one = place(listOf(quote("a", 200.0, 250.0))).single()
        assertEquals("juste au-dessus de sa tache", 250.0 - 12 - 10, one.box.bottom, 1e-9)
        val far = ScreenOffset(22.0, -25.0)
        assertEquals("celle d'avant convient encore", far, place(listOf(quote("a", 180.0, 250.0)), before = mapOf("a" to far)).single().offset)
        assertTrue("sortie de l'écran, elle en change", place(listOf(quote("a", 380.0, 250.0)), before = mapOf("a" to far)).single().offset != far)
    }

    @Test
    fun `les premieres passent d'abord, et un endroit hors de la zone n'a pas d'etiquette`() {
        val small = Box(0.0, 0.0, 170.0, 130.0)
        val both = listOf(quote("a", 85.0, 100.0), quote("b", 90.0, 104.0))
        assertEquals(listOf("a"), QuoteLayout.place(both, small, emptyList(), emptyList()).map { it.key })
        assertEquals(emptyList<PlacedQuote>(), place(listOf(quote("a", 200.0, 501.0))))
    }
}
