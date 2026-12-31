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

    private fun joints(periodsOf: (LocalDate) -> Set<Long>) =
        glue((0L..20).map { date("03-02").plusDays(it) }, PixelGrid.WEEK_BLOCKS, periodsOf, ::box)

    /** Les jours de [range] appartiennent à [period]. */
    private fun during(range: ClosedRange<LocalDate>, period: Long = 1): (LocalDate) -> Set<Long> =
        { day -> if (day in range) setOf(period) else emptySet() }

    @Test
    fun `deux jours de suite sont colles, chacun avec sa couleur jusqu'au milieu`() {
        assertEquals(
            listOf(date("03-03") to PixelBox(0f, 17f, 10f, 7f), date("03-04") to PixelBox(0f, 23f, 10f, 6f)),
            joints(during(date("03-03")..date("03-04"))),
        )
    }

    @Test
    fun `d'une colonne a l'autre, seulement les pixels qui se touchent`() {
        // Samedi 7 à mardi 10 : deux morceaux qui ne se touchent pas.
        val apart = joints(during(date("03-07")..date("03-10")))
        assertEquals(listOf("03-07", "03-08", "03-09", "03-10").map(::date), apart.map { it.first })
        // Deux semaines entières : 12 raccords verticaux, 7 horizontaux, en deux moitiés, et 6 coins en quatre quarts.
        val block = joints(during(date("03-02")..date("03-15")))
        assertEquals(12 * 2 + 7 * 2 + 6 * 4, block.size)
        val corner = block.filter { (_, joint) -> joint.width < 10f && joint.height < 10f }
        assertEquals("le trou entre quatre pixels est bouché par quatre jours", 24, corner.size)
        assertTrue(corner.map { it.second }.containsAll(listOf(PixelBox(5f, 5f, 7f, 7f), PixelBox(11f, 11f, 6f, 6f))))
    }

    @Test
    fun `un jour note a part se detache, et deux periodes bout a bout ne se collent pas`() {
        val days = date("03-02")..date("03-06")
        val single = joints { day -> if (day in days && day != date("03-04")) setOf(1L) else emptySet() }
        assertEquals(listOf("03-02", "03-03", "03-05", "03-06").map(::date), single.map { it.first })
        val two = joints { day -> if (day !in days) emptySet() else setOf(if (day < date("03-04")) 1L else 2L) }
        assertEquals("rien entre le 3 et le 4", listOf(2, 3, 4, 5, 5, 6), two.map { it.first.dayOfMonth })
    }

    @Test
    fun `le jour commun a deux periodes est colle des deux cotes`() {
        val first = during(date("03-02")..date("03-04"), 1)
        val second = during(date("03-04")..date("03-06"), 2)
        val joints = joints { first(it) + second(it) }
        assertEquals(listOf(2, 3, 3, 4, 4, 5, 5, 6), joints.map { it.first.dayOfMonth })
    }
}
