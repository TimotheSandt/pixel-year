package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PixelGlueTest {
    private fun date(text: String) = LocalDate.parse("2026-$text")

    @Test
    fun `voisins par semaines - lundi en haut, coupe a la fin de la semaine, du bloc et de l'annee`() {
        val grid = PixelGrid.WEEK_BLOCKS
        assertEquals(date("03-04"), grid.below(date("03-03")))
        assertNull("dimanche, dernière ligne", grid.below(date("03-08")))
        assertEquals(date("03-10"), grid.right(date("03-03")))
        assertEquals("d'un mois à l'autre, même bloc", date("04-01"), grid.below(date("03-31")))
        assertNull("30 avril et 1er mai sont dans deux blocs", grid.below(date("04-30")))
        assertNull(grid.right(date("04-28")))
        assertEquals("d'un seul tenant, ils se touchent", date("05-01"), PixelGrid.WEEKS.below(date("04-30")))
        assertNull("autre année", PixelGrid.WEEKS.below(date("12-31")))
        assertNull(PixelGrid.WEEKS.right(date("12-30")))
    }

    @Test
    fun `voisins par mois - une colonne par mois`() {
        val grid = PixelGrid.MONTHS
        assertNull("la colonne s'arrête avec le mois", grid.below(date("04-30")))
        assertEquals(date("04-15"), grid.right(date("03-15")))
        assertNull("pas de 31 avril", grid.right(date("03-31")))
        assertNull(grid.right(date("12-15")))
    }

    /** Pixels de 10, espacés de 2, une colonne par semaine à partir du lundi 2 mars. */
    private fun box(day: LocalDate): PixelBox {
        val index = day.dayOfYear - date("03-02").dayOfYear
        return PixelBox((index / 7) * 12f, (index % 7) * 12f, 10f, 10f)
    }

    private fun joints(periodOf: (LocalDate) -> Long?) =
        glue((0L..20).map { date("03-02").plusDays(it) }, PixelGrid.WEEK_BLOCKS, periodOf, ::box)

    @Test
    fun `deux jours de suite sont colles sur toute leur largeur`() {
        val joints = joints { day -> 1L.takeIf { day in date("03-03")..date("03-04") } }
        assertEquals(listOf(date("03-03") to PixelBox(0f, 17f, 10f, 12f)), joints)
    }

    @Test
    fun `d'une colonne a l'autre, seulement les pixels qui se touchent`() {
        // Samedi 7 à mardi 10 : deux morceaux qui ne se touchent pas.
        val apart = joints { day -> 1L.takeIf { day in date("03-07")..date("03-10") } }
        assertEquals(listOf(date("03-07"), date("03-09")), apart.map { it.first })
        // Deux semaines entières : 12 raccords verticaux, 7 horizontaux, 6 coins.
        val block = joints { day -> 1L.takeIf { day in date("03-02")..date("03-15") } }
        assertEquals(25, block.size)
        assertTrue("le trou entre quatre pixels est bouché", block.any { (_, joint) -> joint == PixelBox(5f, 5f, 12f, 12f) })
    }

    @Test
    fun `un jour note a part se detache, et deux periodes ne se collent pas`() {
        val days = date("03-02")..date("03-06")
        val single = joints { day -> 1L.takeIf { day in days && day != date("03-04") } }
        assertEquals(listOf(date("03-02"), date("03-05")), single.map { it.first })
        val two = joints { day -> if (day !in days) null else if (day < date("03-04")) 1L else 2L }
        assertEquals(listOf(date("03-02"), date("03-04"), date("03-05")), two.map { it.first })
    }
}
