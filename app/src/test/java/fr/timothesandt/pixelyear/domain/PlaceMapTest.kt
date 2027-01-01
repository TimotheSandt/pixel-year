package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.random.Random

class PlaceMapTest {
    private val lyon = Place(45.7578, 4.8320)
    private val paris = Place(48.8566, 2.3522)
    private val first = LocalDate.of(2026, 3, 1)
    private fun day(offset: Long) = first.plusDays(offset)
    private fun groups(traces: List<Trace>, values: Map<LocalDate, Int> = emptyMap(), level: Int = 40) = MapRules.groups(traces, values, level)

    @Test
    fun `une journee compte une seule fois par endroit`() {
        val traces = listOf(Trace(lyon, day(0)), Trace(lyon, day(0), file = "a"), Trace(lyon, day(0), file = "b"), Trace(lyon, day(1)))
        val group = groups(traces, mapOf(day(0) to 80, day(1) to 40)).single()
        assertEquals(listOf(day(1) to 40, day(0) to 80), group.days.map { it.date to it.score })
        assertEquals(60, group.average)
        assertEquals(setOf("a", "b"), group.files)
    }

    @Test
    fun `les moments d'ici passent avant la valeur de la journee`() {
        val traces = listOf(Trace(lyon, day(0)), Trace(lyon, day(0), score = 20, momentId = 1), Trace(lyon, day(0), score = 40, momentId = 2))
        val here = groups(traces, mapOf(day(0) to 90)).single().days.single()
        assertEquals(DayHere(day(0), 30, fromMoments = true, moments = setOf(1, 2)), here)
    }

    @Test
    fun `une journee a deux endroits compte dans chacun, avec sa note de la-bas`() {
        val traces = listOf(Trace(lyon, day(0)), Trace(paris, day(0), score = 20, momentId = 1))
        val byPlace = groups(traces, mapOf(day(0) to 90)).associate { it.place to it.average }
        assertEquals(mapOf(lyon to 90, paris to 20), byPlace)
        assertEquals("vus de loin, une seule journée", 1, groups(traces, mapOf(day(0) to 90), level = 0).single().days.size)
    }

    @Test
    fun `sans note, ou sans jour connu, pas de moyenne`() {
        val group = groups(listOf(Trace(lyon, day(0)), Trace(lyon, null, file = "a", years = 2025..2026))).single()
        assertNull(group.average)
        assertEquals(1, group.days.size)
        assertEquals("une journée sans note ne baisse pas la moyenne", 70, groups(listOf(Trace(lyon, day(0)), Trace(lyon, day(1))), mapOf(day(0) to 70)).single().average)
    }

    @Test
    fun `des points identiques ne font qu'un rond, au plus pres aussi`() {
        val traces = List(50) { Trace(lyon, day(it.toLong())) }
        for (level in 0..MapRules.MAX_LEVEL) {
            val group = groups(traces, level = level).single()
            assertEquals(50, group.days.size)
            assertEquals(0.0, PlaceRules.distance(lyon, group.marker), 0.01)
            assertEquals(0.0, group.spread, 0.0)
        }
    }

    @Test
    fun `deux points separes par le changement de date se regroupent entre eux`() {
        val west = Place(-16.8, 179.99)
        val east = Place(-16.8, -179.99)
        val group = groups(listOf(Trace(west, day(0)), Trace(east, day(1))), level = 32).single()
        assertTrue("posé sur un vrai lieu", group.marker in listOf(west, east))
        assertEquals(2, groups(listOf(Trace(west, day(0)), Trace(east, day(1))), level = 60).size)
        assertEquals(1, groups(listOf(Trace(Place(0.0, 180.0), day(0)), Trace(Place(0.0, -180.0), day(1))), level = MapRules.MAX_LEVEL).size)
    }

    @Test
    fun `les poles restent sur la carte`() {
        val traces = listOf(Place(90.0, 0.0), Place(-90.0, 0.0), Place(90.0, 180.0), Place(-90.0, -180.0)).mapIndexed { i, it -> Trace(it, day(i.toLong())) }
        for (level in listOf(0, 22, 72)) {
            val found = groups(traces, level = level)
            assertEquals(4, found.sumOf { it.days.size })
            found.forEach { assertTrue("${it.marker}", it.marker.latitude in -85.06..85.06) }
        }
        MapRules.fit(traces.map { it.place }, 400.0, 600.0)
    }

    @Test
    fun `dix mille points, aucun perdu, meme resultat dans un autre ordre`() {
        val random = Random(7)
        val traces = List(10_000) { Trace(Place(random.nextDouble(-90.0, 90.0), random.nextDouble(-180.0, 180.0)), day(it % 900L)) }
        for (level in listOf(0, 18, 36, 56, 72)) {
            val start = System.nanoTime()
            val found = groups(traces, level = level)
            val spent = (System.nanoTime() - start) / 1_000_000
            assertEquals(10_000, found.sumOf { it.traces.size })
            assertEquals(found.size, found.map { it.key }.toSet().size)
            assertTrue("$spent ms au palier $level", spent < 2_000)
        }
        fun shape(all: List<PlaceGroup>) = all.associate { it.key to it.traces.size }
        assertEquals(shape(groups(traces, level = 22)), shape(groups(traces.shuffled(random), level = 22)))
    }

    @Test
    fun `deux voisins de part et d'autre d'un bord de case ne font qu'un rond`() {
        // La longitude 0 est un bord de case à tous les paliers.
        val traces = listOf(Trace(Place(48.0, -0.0004), day(0)), Trace(Place(48.0, 0.0004), day(1)))
        assertEquals(1, groups(traces).size)
        assertEquals("de tout près, deux", 2, groups(traces, level = MapRules.MAX_LEVEL).size)
        val jitter = listOf(Trace(Place(48.0, -0.0001), day(0)), Trace(Place(48.0, 0.0001), day(1)))
        assertEquals("15 m d'écart : le même endroit, à tous les zooms", 1, groups(jitter, level = MapRules.MAX_LEVEL).size)
    }

    /** Écart de deux points à l'écran, en dp, au début du palier. */
    private fun gap(a: Place, b: Place, level: Int): Double {
        val world = 512 * 2.0.pow(level / 4.0)
        fun y(it: Place) = ln(tan(PI / 4 + Math.toRadians(it.latitude) / 2)) / (2 * PI)
        return hypot((a.longitude - b.longitude) / 360, y(a) - y(b)) * world
    }

    @Test
    fun `deux points ne se regroupent que s'ils se touchent, et ne se recouvrent jamais`() {
        val random = Random(3)
        val town = List(150) { Trace(Place(48.0 + random.nextDouble(-0.05, 0.05), 11.0 + random.nextDouble(-0.08, 0.08)), day(it % 90L)) }
        for (size in listOf(1.0, 1.6)) for (level in 20..MapRules.MAX_LEVEL step 3) {
            val found = MapRules.groups(town, emptyMap(), level, size = size)
            fun reach(group: PlaceGroup) = (MapRules.radius(group.days.size) + MapRules.EDGE) * size
            for (i in found.indices) for (j in 0 until i) {
                val apart = gap(found[i].marker, found[j].marker, level)
                assertTrue("$apart dp au palier $level", apart >= reach(found[i]) + reach(found[j]) - 1e-6)
            }
        }
        val pair = listOf(Trace(Place(0.0, 0.0), day(0)), Trace(Place(0.0, 0.1), day(1)))
        // 0,1 degré : 2,3 dp au zoom 4, puis 18,6 dp au zoom 7. Deux petits points se touchent sous 16 dp.
        assertEquals(1, groups(pair, level = 16).size)
        assertEquals(1, groups(pair, level = 26).size)
        assertEquals(2, groups(pair, level = 28).size)
    }

    @Test
    fun `un endroit nomme fait un seul point avec ce qui l'entoure, et garde sa place`() {
        val home = Place(48.0, 11.0)
        val around = List(12) { Trace(Place(48.0 + (it - 6) * 0.0001, 11.0005), day(it.toLong())) }
        val next = Trace(Place(48.003, 11.0), day(20))
        assertTrue(groups(around + next, level = MapRules.MAX_LEVEL).size > 2)
        val (named, other) = MapRules.groups(around + next, emptyMap(), MapRules.MAX_LEVEL, listOf(home)).sortedByDescending { it.days.size }
        assertEquals(home to 12, named.place to named.days.size)
        assertEquals(0.0, named.spread, 0.0)
        assertEquals(1, other.days.size)
        val far = MapRules.groups(around + next, emptyMap(), 30, listOf(home)).single()
        assertEquals("avec un autre endroit, ce n'est plus lui seul", 13, far.days.size)
        assertTrue(far.spread > 100)
    }

    @Test
    fun `plus on approche, plus les ronds se separent`() {
        val traces = List(200) { Trace(Place(45.7 + it * 0.001, 4.8 + it * 0.0007), day(it.toLong())) }
        val counts = (0..MapRules.MAX_LEVEL).map { groups(traces, level = it).size }
        assertEquals(1, counts.first())
        assertEquals(200, counts.last())
        // Une rangée régulière peut passer de trois à quatre par point ; jamais un retour en arrière plus fort.
        assertTrue("$counts", counts.zipWithNext().all { (far, near) -> near >= far * 0.7 })
    }

    @Test
    fun `un rond large porte le nom du lieu ou l'on va le plus, pas de celui du milieu`() {
        val middle = Place(47.3, 3.6)
        val traces = List(9) { Trace(Place(lyon.latitude + it * 0.0003, lyon.longitude), day(it.toLong())) } + Trace(paris, day(20)) + Trace(middle, day(21))
        val group = groups(traces, level = 4).single()
        assertTrue("${group.place}", PlaceRules.distance(group.place, lyon) < 1000)
        assertEquals(392_000.0, group.spread, 3_000.0)
    }

    @Test
    fun `le nom vient du lieu le plus frequent`() {
        val near = Place(45.7580, 4.8322)
        val group = groups(listOf(Trace(near, day(0)), Trace(lyon, day(1), accuracy = 9.0), Trace(lyon, day(2), accuracy = 9.0))).single()
        assertEquals(lyon, group.place)
        assertEquals(9.0, group.accuracy)
        assertEquals(27.0, group.spread, 2.0)
    }

    @Test
    fun `tout voir cadre les lieux, meme autour du changement de date`() {
        val (width, height) = 400.0 to 600.0
        fun check(places: List<Place>): MapView = MapRules.fit(places, width, height).also { view ->
            val bounds = MapRules.bounds(view, width, height)
            places.forEach { assertTrue("$it hors de $bounds", it in bounds) }
        }
        assertEquals(6.0, check(listOf(lyon, paris)).zoom, 1.0)
        val fiji = check(listOf(Place(-16.0, 179.0), Place(-18.0, -179.0)))
        assertTrue("zoom ${fiji.zoom}", fiji.zoom > 5)
        assertEquals(180.0, kotlin.math.abs(fiji.center.longitude), 0.01)
        assertEquals("un seul lieu : pas plus près qu'un quartier", MapView(lyon, 13.0).zoom, check(listOf(lyon)).zoom, 0.0)
        check(listOf(Place(60.0, -170.0), Place(-50.0, 10.0), Place(0.0, 120.0)))
        assertEquals(MapRules.WORLD_VIEW, MapRules.fit(emptyList(), width, height))
        val world = MapRules.bounds(MapRules.WORLD_VIEW, 720.0, height)
        listOf(paris, Place(-33.9, 151.2), Place(40.7, -74.0), Place(-34.6, -58.4), Place(35.7, 139.7), Place(-33.9, 18.4)).forEach { assertTrue("$it", it in world) }
    }

    @Test
    fun `un rond que le panneau cacherait remonte, un autre ne bouge pas`() {
        val view = MapView(lyon, 10.0)
        assertEquals(view, MapRules.reveal(view, Place(45.95, 4.83), 600.0, 360.0))
        val low = Place(45.6, 4.83)
        val moved = MapRules.reveal(view, low, 600.0, 360.0)
        assertTrue(moved.center.latitude < low.latitude)
        assertEquals(view.zoom, moved.zoom, 0.0)
        assertEquals(lyon.longitude, moved.center.longitude, 1e-9)
    }

    private val cities by lazy { GZIPInputStream(File("src/main/assets/places.bin").inputStream()).use(CityIndex::read) }

    @Test
    fun `les plus grandes villes d'une zone, par-dessus le changement de date aussi`() {
        val around = MapRules.bounds(MapView(lyon, 9.0), 400.0, 600.0)
        val largest = cities.largest(around, 5)
        assertEquals("Lyon", largest.first().name)
        assertEquals(5, largest.size)
        assertTrue(largest.all { it.place in around })
        assertEquals("Villeurbanne", cities.largest(around, 1) { it.name != "Lyon" }.single().name)
        assertTrue(cities.largest(MapBounds(-20.0, 177.0, -15.0, -178.0), 10).any { it.country == "FJ" })
        assertEquals(20, cities.largest(MapBounds(-90.0, -180.0, 90.0, 180.0), 20).size)
    }
}
