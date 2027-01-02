package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionRulesTest {
    private val good = mapOf(
        "format" to "pbf", "minzoom" to "0", "maxzoom" to "14", "bounds" to "44.62646,-13.47243,45.6784,-12.14406",
        "json" to """{"vector_layers":[{"id":"ocean"},{"id":"streets"},{"id":"place_labels"}]}""",
    )

    @Test
    fun `une carte Shortbread est acceptee`() {
        assertEquals(MapBounds(-13.47243, 44.62646, -12.14406, 45.6784), RegionRules.boundsOf(good))
    }

    @Test
    fun `tout ce que la carte ne saurait pas lire est refuse avant elle`() {
        val changes = listOf(
            "format" to "png", "format" to null, "minzoom" to "zéro", "maxzoom" to "", "maxzoom" to "99999999999", "minzoom" to "15", "maxzoom" to null,
            "bounds" to null, "bounds" to "1,2,3", "bounds" to "a,b,c,d", "bounds" to "10,0,5,1", "bounds" to "0,-100,1,1", "bounds" to "NaN,0,1,1",
            "json" to null, "json" to """{"vector_layers":[{"id":"transportation"}]}""", "scale" to "deux",
        )
        changes.forEach { (key, value) ->
            val metadata = good - key + listOfNotNull(value?.let { key to it })
            assertNull("$key = $value", RegionRules.boundsOf(metadata))
        }
    }

    @Test
    fun `le debut du fichier suffit a refuser un autre format`() {
        assertTrue(RegionRules.isSqlite("SQLite format 3\u0000suite".toByteArray()))
        assertFalse(RegionRules.isSqlite("<html>403 Forbidden".toByteArray()))
        assertFalse(RegionRules.isSqlite(ByteArray(0)))
    }

    @Test
    fun `le nom de la region vient du fichier`() {
        assertEquals("Mayotte", RegionRules.nameOf("mayotte-shortbread-1.0.mbtiles"))
        assertEquals("Rhone-alpes", RegionRules.nameOf("rhone-alpes-shortbread-1.0.mbtiles"))
        assertEquals("Corse", RegionRules.nameOf("corse-shortbread-1.0 (1).mbtiles"))
        assertEquals("Passwd", RegionRules.nameOf("../../etc/passwd"))
        assertNull(RegionRules.nameOf(".mbtiles"))
    }

    @Test
    fun `la terre couverte suit les cases, regroupees par ligne`() {
        val row = (1 shl RegionRules.LAND_ZOOM) - 1 - 548
        val land = RegionRules.landOf(listOf(640 to row, 641 to row, 643 to row, -5 to 3, 640 to 5000))
        assertEquals(2, land.size)
        assertEquals(45.0, land[0].west, 1e-9)
        assertEquals(45.703125, land[0].east, 1e-9)
        assertEquals(-12.55, land[0].north, 0.01)
        assertTrue(Place(-12.78, 45.23) in land[0])
        assertNotNull(land[1])
    }
}
