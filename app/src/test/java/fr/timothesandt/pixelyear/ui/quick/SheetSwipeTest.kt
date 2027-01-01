package fr.timothesandt.pixelyear.ui.quick

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetSwipeTest {
    @Test
    fun `assez loin, le geste ouvre l'app ou ferme`() {
        assertEquals(SwipeEnd.OPEN_APP, swipeEnd(offset = -96f, velocity = 0f))
        assertEquals(SwipeEnd.CLOSE, swipeEnd(offset = 96f, velocity = 0f))
        assertEquals(SwipeEnd.BACK_IN_PLACE, swipeEnd(offset = -95f, velocity = 0f))
        assertEquals(SwipeEnd.BACK_IN_PLACE, swipeEnd(offset = 95f, velocity = 0f))
    }

    @Test
    fun `un geste rapide peut etre plus court`() {
        assertEquals(SwipeEnd.OPEN_APP, swipeEnd(offset = -30f, velocity = -1200f))
        assertEquals(SwipeEnd.CLOSE, swipeEnd(offset = 30f, velocity = 1200f))
        assertEquals("un effleurement", SwipeEnd.BACK_IN_PLACE, swipeEnd(offset = -10f, velocity = -3000f))
    }

    @Test
    fun `repartir dans l'autre sens annule`() {
        assertEquals(SwipeEnd.BACK_IN_PLACE, swipeEnd(offset = -200f, velocity = 1200f))
        assertEquals(SwipeEnd.BACK_IN_PLACE, swipeEnd(offset = 200f, velocity = -1200f))
    }
}
