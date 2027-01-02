package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class PlaceRulesTest {
    private val bellecour = Place(45.7578, 4.8320)

    @Test
    fun `distances, meme par-dessus le changement de date et au pole`() {
        assertEquals(0.0, PlaceRules.distance(bellecour, bellecour), 0.0)
        assertEquals(392_000.0, PlaceRules.distance(bellecour, Place(48.8566, 2.3522)), 3_000.0)
        assertEquals(22_239.0, PlaceRules.distance(Place(0.0, 179.9), Place(0.0, -179.9)), 10.0)
        assertEquals(0.0, PlaceRules.distance(Place(90.0, 0.0), Place(90.0, 120.0)), 0.01)
    }

    @Test
    fun `un nom vaut autour de lui, un peu plus loin si la mesure est imprecise`() {
        val names = listOf("Maison" to bellecour, "Bureau" to Place(45.7590, 4.8320))
        fun at(place: Place, accuracy: Double? = null) = PlaceRules.nameAt(names, place, accuracy) { it.second }?.first
        assertEquals("Maison", at(Place(45.7579, 4.8320)))
        assertEquals("le plus proche gagne", "Bureau", at(Place(45.7586, 4.8320)))
        val aside = Place(45.7578, 4.8342)
        assertNull("170 m", at(aside))
        assertEquals("Maison", at(aside, 80.0))
        assertNull("une mesure très mauvaise n'étend pas sans fin", at(Place(45.7530, 4.8320), 5_000.0))
    }

    @Test
    fun `un point a toujours le meme nom de case`() {
        assertEquals("45.7578,4.8320", PlaceRules.spot(bellecour))
        assertEquals("-0.0000,-179.9999", PlaceRules.spot(Place(-0.00001, -179.99991)))
        listOf(bellecour, Place(-90.0, 180.0), Place(-0.00001, 0.0)).forEach { assertTrue(PlaceRules.isSpot(PlaceRules.spot(it))) }
        assertFalse(PlaceRules.isSpot("45,7578;4,8320"))
    }

    @Test
    fun `pres de, d', du et des`() {
        assertEquals(
            listOf("de Lyon", "d’Écully", "du Mans", "des Abymes", "de La Rochelle"),
            listOf("Lyon", "Écully", "Le Mans", "Les Abymes", "La Rochelle").map(PlaceRules::of),
        )
    }

    private val cities by lazy { GZIPInputStream(File("src/main/assets/places.bin").inputStream()).use(CityIndex::read) }

    @Test
    fun `la ville la plus proche, en France et ailleurs`() {
        assertEquals(246_716, cities.size)
        fun near(latitude: Double, longitude: Double) = cities.nearest(Place(latitude, longitude))?.let { it.name to it.country }
        assertEquals("Lyon" to "FR", near(45.7578, 4.8320))
        assertEquals("Paris" to "FR", near(48.8530, 2.3499))
        assertEquals("La Terre-Adélie n'est pas à Paris", null, near(-40.0, -120.0))
        val world = listOf(
            Triple(45.0703, 7.6869, "Turin" to "IT"), Triple(51.5007, -0.1246, "Londres" to "GB"), Triple(40.7580, -73.9855, "New York" to "US"),
            Triple(45.5075, -73.5540, "Montréal" to "CA"), Triple(19.4326, -99.1332, "Mexico" to "MX"), Triple(30.0444, 31.2357, "Le Caire" to "EG"),
            Triple(14.6928, -17.4467, "Dakar" to "SN"), Triple(-33.8568, 151.2153, "Sydney" to "AU"), Triple(39.9042, 116.4074, "Pékin" to "CN"),
            Triple(-34.6037, -58.3816, "Buenos Aires" to "AR"), Triple(46.2044, 6.1432, "Genève" to "CH"),
        )
        world.forEach { (latitude, longitude, city) -> assertEquals(city, near(latitude, longitude)) }
        assertEquals("FR", cities.nearest(Place(-21.1151, 55.5364))?.country)
        assertNull("au milieu de l'océan", cities.nearest(Place(0.0, -30.0)))
        listOf(Place(90.0, 0.0), Place(-90.0, 0.0), Place(-16.8, 180.0), Place(-16.8, -180.0)).forEach { cities.nearest(it) }
    }

    @Test
    fun `de part et d'autre du changement de date`() {
        val fiji = CityIndex.read("-16800\t179990\t10\tFJ\tTaveuni\n-16000\t0\t10\tXX\tAilleurs\n".byteInputStream())
        assertEquals("Taveuni", fiji.nearest(Place(-16.8, -179.99))?.name)
        assertEquals(2.1, fiji.nearest(Place(-16.8, -179.99))!!.distance, 0.1)
    }

    @Test
    fun `mes endroits d'abord les plus utilises, puis les derniers`() {
        val day = java.time.LocalDate.of(2026, 5, 1)
        val (home, work, beach) = listOf(Place(48.0, 11.0), Place(48.1, 11.1), Place(-20.0, 57.5))
        val noted = listOf(day to beach, day.minusDays(1) to home, day.minusDays(2) to Place(48.0003, 11.0), day.minusDays(3) to work, day.minusDays(4) to Place(-20.0001, 57.5))
        val known = PlaceRules.known(listOf("Bureau" to work, "Maison" to home), noted)
        assertEquals(listOf("Maison", "Bureau", null), known.map { it.name })
        assertEquals(listOf(2, 1, 2), known.map { it.days })
        assertEquals(KnownPlace(beach, null, 2, day), known.last())
        assertEquals("un nom jamais utilisé reste proposé", 0, PlaceRules.known(listOf("Chalet" to beach), emptyList()).single().days)
    }
}
