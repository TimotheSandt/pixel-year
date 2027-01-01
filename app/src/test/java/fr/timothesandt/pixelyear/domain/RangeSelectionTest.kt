package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RangeSelectionTest {
    private val order = listOf("a", "b", "c", "d", "e", "f")
    private fun start(key: String, vararg chosen: String) = RangeSelection.start(chosen.toList(), order, key)!!

    @Test
    fun `prend tout entre le depart et le doigt, dans les deux sens`() {
        val drag = start("c")
        assertEquals(listOf("c"), drag.to("c"))
        assertEquals(listOf("c", "d", "e"), drag.to("e"))
        assertEquals("revenu puis passé de l'autre côté", listOf("a", "b", "c"), drag.to("a"))
    }

    @Test
    fun `revenir en arriere rend ce que le geste avait pris, jamais ce qui etait deja choisi`() {
        val drag = start("b", "d", "f")
        assertEquals(listOf("d", "f", "b", "c", "e"), drag.to("e"))
        assertEquals(listOf("d", "f", "b"), drag.to("b"))
    }

    @Test
    fun `parti d'un element choisi, le geste retire`() {
        val drag = start("b", "a", "b", "c", "e")
        assertEquals(listOf("a", "e"), drag.to("d"))
        assertEquals("revenu : c est de nouveau choisi", listOf("a", "c", "e"), drag.to("b"))
    }

    @Test
    fun `un element inconnu ne change rien`() {
        assertNull(RangeSelection.start(emptyList(), order, "z"))
        assertNull(start("a").to("z"))
    }
}
