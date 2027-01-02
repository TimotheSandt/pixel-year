package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.random.Random

class PlaceMapTest {
    private val lyon = Place(45.7578, 4.8320)
    private val paris = Place(48.8566, 2.3522)
    private val first = LocalDate.of(2026, 3, 1)
    private fun day(offset: Long) = first.plusDays(offset)
    private fun groups(traces: List<Trace>, values: Map<LocalDate, Int> = emptyMap(), names: List<Place> = emptyList()) = MapRules.places(traces, values, names)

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
    }

    @Test
    fun `sans note, ou sans jour connu, pas de moyenne`() {
        val group = groups(listOf(Trace(lyon, day(0)), Trace(lyon, null, file = "a", years = 2025..2026))).single()
        assertNull(group.average)
        assertEquals(1, group.days.size)
        assertEquals("une journée sans note ne baisse pas la moyenne", 70, groups(listOf(Trace(lyon, day(0)), Trace(lyon, day(1))), mapOf(day(0) to 70)).single().average)
    }

    @Test
    fun `deux mesures proches sont le meme endroit, pose la ou l'on est alle le plus`() {
        val near = Place(45.7580, 4.8322)
        val group = groups(listOf(Trace(near, day(0)), Trace(lyon, day(1), accuracy = 9.0), Trace(lyon, day(2), accuracy = 9.0))).single()
        assertEquals(lyon to 9.0, group.place to group.accuracy)
        assertEquals(3, group.days.size)
        assertEquals("100 m plus loin, un autre endroit", 2, groups(listOf(Trace(lyon, day(0)), Trace(Place(45.7587, 4.8320), day(1)))).size)
    }

    @Test
    fun `le changement de date et les poles ne separent ni ne perdent rien`() {
        assertEquals(1, groups(listOf(Trace(Place(-16.8, 179.9999), day(0)), Trace(Place(-16.8, -179.9999), day(1)))).size)
        assertEquals(2, groups(listOf(Trace(Place(-16.8, 179.99), day(0)), Trace(Place(-16.8, -179.99), day(1)))).size)
        val traces = listOf(Place(90.0, 0.0), Place(-90.0, 0.0), Place(89.0, 180.0), Place(-89.0, -180.0)).mapIndexed { i, it -> Trace(it, day(i.toLong())) }
        assertEquals(4, groups(traces).sumOf { it.days.size })
        MapRules.fit(traces.map { it.place }, 400.0, 600.0)
    }

    @Test
    fun `dix mille points, aucun perdu, meme resultat dans un autre ordre`() {
        val random = Random(7)
        val traces = List(10_000) { Trace(Place(48.0 + random.nextDouble(-0.05, 0.05), random.nextDouble(-0.05, 0.05)), day(it % 900L)) }
        val start = System.nanoTime()
        val found = groups(traces)
        val spent = (System.nanoTime() - start) / 1_000_000
        assertEquals(10_000, found.sumOf { it.traces.size })
        assertEquals(found.size, found.map { it.key }.toSet().size)
        assertTrue("$spent ms", spent < 3_000)
        fun shape(all: List<PlaceGroup>) = all.associate { it.key to it.traces.size }
        assertEquals(shape(found), shape(groups(traces.shuffled(random))))
    }

    @Test
    fun `un endroit nomme prend tout ce qui l'entoure, et garde sa place`() {
        val home = Place(48.0, 11.0)
        val around = List(12) { Trace(Place(48.0 + (it - 6) * 0.0001, 11.0008), day(it.toLong())) }
        val next = Trace(Place(48.003, 11.0), day(20))
        assertTrue(groups(around + next).size > 2)
        val (named, other) = groups(around + next, names = listOf(home)).sortedByDescending { it.days.size }
        assertEquals(home to 12, named.place to named.days.size)
        assertEquals(1, other.days.size)
    }

    @Test
    fun `un souvenir memorable marque son endroit`() {
        val traces = listOf(Trace(lyon, day(0)), Trace(lyon, day(1)), Trace(paris, day(2)))
        assertEquals(mapOf(lyon to true, paris to false), MapRules.places(traces, emptyMap()) { it.date == day(1) }.associate { it.place to it.memorable })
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
    fun `un endroit que le panneau cacherait remonte, un autre ne bouge pas`() {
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
    fun `de loin, un quartier ou une banlieue porte le nom de sa grande ville`() {
        assertEquals("Lisbonne", cities.largeNear(Place(38.757, -9.115), 500)?.name)
        assertEquals("Lyon", cities.largeNear(Place(45.771, 4.890), 500)?.name)
        assertEquals("au milieu de l'océan", null, cities.largeNear(Place(-40.0, -120.0), 0))
        assertEquals("pas de ville assez grande autour", null, cities.largeNear(Place(64.9, -18.5), 3000))
    }

    @Test
    fun `tout voir laisse la place des taches et des noms`() {
        val places = listOf(Place(-34.6, -58.4), Place(28.6, 77.2), Place(64.1, -21.9), Place(-1.3, 36.8))
        val view = MapRules.fit(places, 411.0, 480.0, 68.0, 44.0)
        places.map { MapRules.onScreen(view, it, 411.0, 480.0) }.forEach { (x, y) -> assertTrue("$x $y", x in 67.0..344.0 && y in 43.0..437.0) }
    }

    @Test
    fun `si le monde ne tient pas, la partie ou il y a le plus de jours, entiere`() {
        val places = List(20) { Place(38.7 + it * 0.1, -9.1) } + Place(35.0, 135.8) + Place(-34.6, -58.4)
        val view = MapRules.fit(places, 411.0, 480.0, 68.0, 44.0, MapRules.farthest(740.0))
        assertEquals(0.53, view.zoom, 0.01)
        val shown = places.map { MapRules.onScreen(view, it, 411.0, 480.0).first }
        assertTrue("$shown", shown.count { it in 67.0..344.0 } == 21 && shown.none { it in 0.0..40.0 || it in 371.0..411.0 })
    }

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
