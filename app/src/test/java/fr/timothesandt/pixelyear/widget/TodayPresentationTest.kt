package fr.timothesandt.pixelyear.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayPresentationTest {
    @Test
    fun `en 2 x 2, ni categories ni commentaire, et cinq cases`() {
        for (side in listOf(110f, 146f, 180f)) {
            val shape = TodayPresentation.of(side, side, fontScale = 1f)
            assertTrue(shape.small)
            assertFalse(shape.showCategories)
            assertEquals(0, shape.reasonLines)
            assertEquals(listOf(10, 30, 50, 70, 90), shape.scores)
        }
    }

    @Test
    fun `en 2 x 2, l'etat puis la date laissent la place a la note`() {
        assertTrue(TodayPresentation.of(180f, 180f, 1f).showState)
        assertFalse(TodayPresentation.of(146f, 146f, 1f).showState)
        assertFalse(TodayPresentation.of(146f, 146f, 1f).low)
        assertTrue(TodayPresentation.of(110f, 110f, 1f).low)
        assertFalse("grande police", TodayPresentation.of(165f, 165f, 2f).showState)
    }

    @Test
    fun `en large, onze cases, et le reste selon la hauteur`() {
        val low = TodayPresentation.of(250f, 110f, 1f)
        assertEquals((0..100 step 10).toList(), low.scores)
        assertFalse(low.showCategories)
        assertEquals(0, low.reasonLines)

        val usual = TodayPresentation.of(320f, 158f, 1f)
        assertTrue(usual.showState && usual.showCategories)
        assertEquals(1, usual.reasonLines)
        assertEquals("grande police", 0, TodayPresentation.of(320f, 158f, 1.6f).reasonLines)
        assertEquals(3, TodayPresentation.of(358f, 200f, 1f).reasonLines)
    }
}
