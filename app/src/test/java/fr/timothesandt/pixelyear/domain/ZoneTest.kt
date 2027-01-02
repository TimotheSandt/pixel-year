package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ZoneTest {
    private val first = LocalDate.of(2026, 5, 1)
    private val oslo = Place(59.91, 10.75)
    private val suva = Place(-18.14, 178.44)
    private val apia = Place(-13.83, -171.77)
    private fun entry(kind: ZoneKind, id: String, day: Long?, vararg places: Place, time: Int = 0) =
        ZoneEntry(kind, id, day?.let(first::plusDays), places.toList(), 2026..2026, time)

    private val all = ZoneRules.sorted(
        listOf(
            entry(ZoneKind.DAY, "a", 0, oslo), entry(ZoneKind.DAY, "b", 1, suva), entry(ZoneKind.MOMENT, "1", 1, suva, time = 600), entry(ZoneKind.MOMENT, "2", 1, apia, time = 900),
            entry(ZoneKind.PERIOD, "7", 1, oslo, apia), entry(ZoneKind.MEDIA, "x.jpg", null, suva),
        ),
    )

    @Test
    fun `le plus recent d'abord, la periode puis la journee puis ses moments`() {
        assertEquals(listOf("7", "b", "2", "1", "a", "x.jpg"), all.map { it.id })
    }

    @Test
    fun `une periode est la des qu'un de ses lieux l'est, et la zone passe le changement de date`() {
        val north = ZoneRules.inside(all, MapBounds(50.0, 0.0, 70.0, 20.0))
        assertEquals(listOf("7", "a"), north.entries.map { it.id })
        val pacific = ZoneRules.inside(all, MapBounds(-25.0, 170.0, -10.0, -165.0))
        assertEquals(listOf("7", "b", "2", "1", "x.jpg"), pacific.entries.map { it.id })
        assertEquals(1 to 1, pacific.count(ZoneKind.DAY) to pacific.count(ZoneKind.MEDIA))
        assertEquals(emptyList<ZoneEntry>(), ZoneRules.inside(all, MapBounds(-25.0, 170.0, -10.0, -165.0), 2025).entries)
        assertEquals(0, ZoneRules.inside(all, MapBounds(0.0, 0.0, 1.0, 1.0)).count(ZoneKind.DAY))
    }

    @Test
    fun `ce que le panneau cache ne compte pas`() {
        val view = MapView(oslo, 10.0)
        val (width, height) = 400.0 to 800.0
        assertTrue(oslo in MapRules.bounds(view, width, height, 399.0))
        assertTrue(oslo !in MapRules.bounds(view, width, height, 401.0))
        val (x, y) = MapRules.onScreen(view, oslo, width, height)
        assertEquals(200.0 to 400.0, x to y)
        val moved = MapRules.shift(view, 150.0)
        assertEquals(250.0, MapRules.onScreen(moved, oslo, width, height).second, 1e-6)
    }

    @Test
    fun `dix mille choses se filtrent vite`() {
        val many = ZoneRules.sorted(List(10_000) { entry(ZoneKind.DAY, "$it", it % 3000L, Place((it % 170) - 85.0, (it % 360) - 180.0)) })
        val start = System.nanoTime()
        repeat(10) { ZoneRules.inside(many, MapBounds(-10.0, 100.0, 40.0, -100.0)) }
        val spent = (System.nanoTime() - start) / 10_000_000
        assertTrue("$spent ms", spent < 200)
    }
}
