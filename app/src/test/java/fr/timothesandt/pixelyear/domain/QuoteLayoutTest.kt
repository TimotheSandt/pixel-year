package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QuoteLayoutTest {
    private val screen = ScreenBox(0.0, 0.0, 400.0, 500.0)
    private fun quote(key: String, x: Double, y: Double, radius: Double = 12.0) = QuoteToPlace(key, ScreenPoint(x, y), radius, 150.0, 50.0)
    private fun place(quotes: List<QuoteToPlace>, taken: List<ScreenBox> = emptyList(), before: Map<String, ScreenOffset> = emptyMap()) =
        QuoteLayout.place(quotes, screen, taken, quotes.map { ScreenBox(it.at.x, it.at.y, it.at.x, it.at.y).grown(it.radius) }, before)

    @Test
    fun `jamais l'une sur l'autre, ni sous un bouton, ni pointe croisee ou cachee`() {
        val random = Random(5)
        val button = ScreenBox(330.0, 370.0, 400.0, 500.0)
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
                    val far = maxOf(kotlin.math.abs(one.at.x - other.at.x), kotlin.math.abs(one.at.y - other.at.y)) > 12
                    assertFalse("une pointe sur un autre endroit", far && QuoteLayout.crosses(one.from, one.at, ScreenBox(other.at.x, other.at.y, other.at.x, other.at.y).grown(5.0)))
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
        val small = ScreenBox(0.0, 0.0, 170.0, 130.0)
        val both = listOf(quote("a", 85.0, 100.0), quote("b", 90.0, 104.0))
        assertEquals(listOf("a"), QuoteLayout.place(both, small, emptyList(), emptyList()).map { it.key })
        assertEquals(emptyList<PlacedQuote>(), place(listOf(quote("a", 200.0, 501.0))))
    }

    @Test
    fun `un nom change de cote pour ne toucher ni etiquette ni pointe, ou ne s'ecrit pas`() {
        fun name(key: String, x: Double, y: Double) = NameToPlace(key, ScreenPoint(x, y), 12.0, 60.0, 16.0)
        assertEquals(Side.RIGHT, NameLayout.place(listOf(name("a", 200.0, 200.0)), Obstacles(emptyList(), emptyList())).getValue("a").first)
        val label = ScreenBox(215.0, 180.0, 380.0, 230.0)
        assertEquals(Side.LEFT, NameLayout.place(listOf(name("a", 200.0, 200.0)), Obstacles(listOf(label), emptyList())).getValue("a").first)
        val quote = place(listOf(quote("q", 260.0, 260.0))).single()
        val beside = NameLayout.place(listOf(name("a", 240.0, 250.0)), Obstacles(listOf(quote.box), listOf(quote))).getValue("a")
        assertFalse(QuoteLayout.crosses(quote.from, quote.at, beside.second))
        assertEquals("nulle part", emptyMap<String, Any>(), NameLayout.place(listOf(name("a", 200.0, 200.0)), Obstacles(listOf(screen), emptyList())))
        val two = NameLayout.place(listOf(name("a", 200.0, 200.0), name("b", 205.0, 203.0)), Obstacles(emptyList(), emptyList()))
        assertFalse(two.getValue("a").second.touches(two.getValue("b").second))
    }
}
