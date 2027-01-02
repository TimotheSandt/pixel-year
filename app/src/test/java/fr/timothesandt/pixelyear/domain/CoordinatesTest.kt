package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CoordinatesTest {
    private fun check(text: String, latitude: Double, longitude: Double) {
        val place = Coordinates.parse(text)
        assertNotNull(text, place)
        assertEquals(text, latitude, place!!.latitude, 1e-4)
        assertEquals(text, longitude, place.longitude, 1e-4)
    }

    @Test
    fun `formats courants`() {
        listOf(
            "-33.8568, 151.2153", "-33.8568 151.2153", "(-33.8568,151.2153)", "-33,8568 ; 151,2153", "-33,8568, 151,2153", "-33,8568 151,2153",
            "33.8568° S, 151.2153° E", "33,8568° S, 151,2153° E", "S33.8568 E151.2153", "33°51'24.48\"S 151°12'55.08\"E",
            "33° 51.408' S 151° 12.918' E", "S 33° 51.408', E 151° 12.918'", "33°51′24.48″S, 151°12′55.08″E", "−33.8568, 151.2153", "-33.8568°, 151.2153°",
        ).forEach { check(it, -33.8568, 151.2153) }
        check("40.7580° N, 73.9855° O", 40.758, -73.9855)
        check("40°45'28.8\"N 73°59'7.8\"W", 40.758, -73.9855)
        val own = Place(40.758, -73.9855)
        check(own.format(), 40.758, -73.9855)
    }

    @Test
    fun `liens d'autres apps, sans les ouvrir`() {
        check("geo:-33.8568,151.2153?z=17", -33.8568, 151.2153)
        check("geo:0,0?q=48.8584,2.2945(Tour Eiffel)", 48.8584, 2.2945)
        assertNull("une adresse à chercher, pas un point", Coordinates.parse("geo:0,0?q=Tour+Eiffel"))
        check("https://www.openstreetmap.org/#map=15/-33.8568/151.2153", -33.8568, 151.2153)
        check("https://www.openstreetmap.org/?mlat=-33.8568&mlon=151.2153#map=15/1.0/2.0", -33.8568, 151.2153)
        check("https://maps.example/place/X/@1.5,2.5,17z/data=!3d-33.8568!4d151.2153", -33.8568, 151.2153)
        check("https://maps.example/?q=-33.8568%2C151.2153", -33.8568, 151.2153)
    }

    @Test
    fun `tout le reste n'est pas un lieu`() {
        listOf("", "Paris", "12, 5", "48,2", "91.5, 10.0", "10.0, 181.0", "75011 Paris", "1.5", "https://example.org/", "48°75'N 2°10'E", "-48.5 N 2.5 E", "1.2.3, 4.5")
            .forEach { assertNull(it, Coordinates.parse(it)) }
    }
}
