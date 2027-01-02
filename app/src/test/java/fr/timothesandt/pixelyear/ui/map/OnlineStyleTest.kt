package fr.timothesandt.pixelyear.ui.map

import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.online.MapFailure
import fr.timothesandt.pixelyear.online.MapKind
import fr.timothesandt.pixelyear.online.MapServices
import fr.timothesandt.pixelyear.online.OnlineMapState
import fr.timothesandt.pixelyear.place.Region
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineStyleTest {
    private val streets = OnlineMapState(allowed = true, kind = MapKind.STREETS)
    private val satellite = streets.copy(kind = MapKind.SATELLITE)
    private val region = Region(File("/data/regions/a.mbtiles"), "a", 1, MapBounds(-13.0, 44.0, -12.0, 45.0), emptyList())

    private fun style(state: OnlineMapState, dark: Boolean = false) = state.dress(mapStyle(dark, state.regions(listOf(region))), dark, 1.0)
    private fun layers(style: String) = JSONObject(style).getJSONArray("layers").let { all -> List(all.length()) { all.getJSONObject(it) } }
    private fun addresses(value: Any?): List<String> = when (value) {
        is JSONObject -> value.keys().asSequence().toList().flatMap { addresses(value.get(it)) }
        is JSONArray -> (0 until value.length()).flatMap { addresses(value.get(it)) }
        is String -> listOf(value).filter { it.startsWith("http") }
        else -> emptyList()
    }

    @Test
    fun `sans accord, le style de la carte hors ligne n'est pas touche`() {
        listOf(OnlineMapState(), OnlineMapState(kind = MapKind.SATELLITE), OnlineMapState(allowed = true, kind = MapKind.OFFLINE)).forEach {
            assertEquals(mapStyle(false, listOf(region)), style(it))
        }
    }

    @Test
    fun `une seule adresse par fond, et des polices toujours sur le telephone`() {
        listOf(false, true).forEach { dark ->
            assertEquals(listOf(MapServices.STREETS), addresses(JSONObject(style(streets, dark))))
            assertEquals(listOf(MapServices.SATELLITE), addresses(JSONObject(style(satellite, dark))))
        }
        assertTrue(JSONObject(style(streets)).getString("glyphs").startsWith("asset://"))
        assertEquals(13, JSONObject(style(satellite)).getJSONObject("sources").getJSONObject("online").getInt("maxzoom"))
    }

    @Test
    fun `tout passe sous les taches et les mots, et rien n'est demande de loin pour les rues`() {
        listOf(streets, satellite).forEach { state ->
            val all = layers(style(state))
            val ids = all.map { it.getString("id") }
            assertEquals(ids.size, ids.toSet().size)
            assertEquals(listOf("open", "held", POINTERS, QUOTES, "anchors"), ids.takeLast(5))
            assertEquals("les taches restent sous tous les textes", FIRST_TEXT, all.first { it.getString("type") == "symbol" }.getString("id"))
        }
        layers(style(streets)).filter { it.getString("id").startsWith("online-") }.forEach { assertTrue(it.getString("id"), it.getDouble("minzoom") >= STREETS_ZOOM) }
    }

    @Test
    fun `en panne, la carte hors ligne et les cartes detaillees reviennent dessous`() {
        val working = layers(style(streets)).map { it.getString("id") }
        assertTrue("online-ground" in working)
        assertFalse("ses noms seraient écrits deux fois", working.any { it.startsWith("street-names") })
        val broken = layers(style(streets.copy(failure = MapFailure.NO_NETWORK)))
        assertFalse(broken.any { it.getString("id") == "online-ground" })
        assertTrue(broken.any { it.getString("id") == "street-names0" })
        assertFalse(broken.single { it.getString("id") == TOWNS }.has("maxzoom"))
    }
}
