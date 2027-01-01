package fr.timothesandt.pixelyear.domain

import fr.timothesandt.pixelyear.domain.MemorableReason.MANUAL
import fr.timothesandt.pixelyear.domain.MemorableReason.VERY_HIGH
import fr.timothesandt.pixelyear.domain.MemorableReason.VERY_LOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MemorableTest {
    @Test
    fun `les seuils par defaut sont inclus`() {
        assertEquals(setOf(VERY_HIGH), memorableReasons(90, false))
        assertEquals(emptySet<MemorableReason>(), memorableReasons(89, false))
        assertEquals(emptySet<MemorableReason>(), memorableReasons(11, false))
        assertEquals(setOf(VERY_LOW), memorableReasons(10, false))
    }

    @Test
    fun `une journee marquee a la main est memorable, close ou non`() {
        assertEquals(setOf(MANUAL), memorableReasons(50, true))
        assertEquals(setOf(MANUAL), memorableReasons(null, true))
        assertEquals(setOf(MANUAL, VERY_HIGH), memorableReasons(95, true))
    }

    @Test
    fun `les seuils sont reglables mais restent coherents`() {
        assertEquals(setOf(VERY_HIGH), memorableReasons(80, false, MemorableThresholds(high = 80, low = 20)))
        assertThrows(IllegalArgumentException::class.java) { MemorableThresholds(high = 20, low = 20) }
        assertThrows(IllegalArgumentException::class.java) { MemorableThresholds(high = 101) }
    }
}
