package fr.timothesandt.pixelyear.ui.map

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.place.Region
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MapStyleTest {
    private val assets = ApplicationProvider.getApplicationContext<PixelYearApplication>().assets
    private val area = MapBounds(-13.0, 44.0, -12.0, 45.0)
    private val regions = listOf("a", "b").map { Region(File("/data/regions/$it.mbtiles"), it, 1, area, listOf(area)) }
    private val styles = listOf(mapStyle(false, emptyList()), mapStyle(true, emptyList()), mapStyle(false, regions), mapStyle(true, regions))

    /** Toutes les valeurs de texte d'un style, à toute profondeur. */
    private fun texts(value: Any?): List<String> = when (value) {
        is JSONObject -> value.keys().asSequence().toList().flatMap { texts(value.get(it)) }
        is org.json.JSONArray -> (0 until value.length()).flatMap { texts(value.get(it)) }
        is String -> listOf(value)
        else -> emptyList()
    }

    @Test
    fun `aucune adresse Internet, seulement des fichiers du telephone`() {
        styles.forEach { style ->
            assertFalse(style.contains("http", ignoreCase = true))
            val addresses = texts(JSONObject(style)).filter { "://" in it }
            assertTrue("$addresses", addresses.isNotEmpty() && addresses.all { it.startsWith("asset://map/") || it.startsWith("pmtiles://asset://map/") || it.startsWith("mbtiles:///data/regions/") })
        }
    }

    @Test
    fun `chaque fichier nomme existe dans l'app, sans adresse Internet dedans`() {
        val style = JSONObject(styles.first())
        val files = texts(style).filter { it.startsWith("asset://") && '{' !in it }.map { it.removePrefix("asset://") }
        assertEquals(2, files.size)
        val archives = texts(style).filter { it.startsWith("pmtiles://asset://") }.map { it.removePrefix("pmtiles://asset://") }
        assertEquals(setOf("map/relief.pmtiles", "map/fond.pmtiles"), archives.toSet())
        archives.forEach { name -> assertEquals(name, "PMTiles", assets.open(name).use { String(it.readNBytes(7)) }) }
        files.forEach { name ->
            val text = assets.open(name).reader().readText()
            assertFalse(name, "://" in text)
            assertEquals("FeatureCollection", JSONObject(text).getString("type"))
        }
        assertTrue(JSONObject(styles[1]).getJSONObject("sources").getJSONObject("relief").getString("url").endsWith("map/relief-nuit.pmtiles"))
        val fonts = texts(style).filter { it == "NotoSansRegular" }.toSet().single()
        val ranges = assets.list("map/fonts/$fonts").orEmpty().toSet()
        assertEquals(setOf("0-255.pbf", "256-511.pbf", "512-767.pbf", "768-1023.pbf", "1024-1279.pbf", "7680-7935.pbf", "8192-8447.pbf"), ranges)
    }

    @Test
    fun `chaque calque a sa source, et les ronds passent au-dessus de tout`() {
        styles.forEach { text ->
            val style = JSONObject(text)
            val layers = style.getJSONArray("layers").let { all -> List(all.length()) { all.getJSONObject(it) } }
            assertEquals(layers.size, layers.map { it.getString("id") }.toSet().size)
            layers.filter { it.getString("type") != "background" }.forEach { assertTrue(style.getJSONObject("sources").has(it.getString("source"))) }
            assertEquals("les noms, puis les pointes et les étiquettes, puis les points d'accroche", listOf("names-left", "names-right", "names-top", "names-bottom", "open", "held", POINTERS, QUOTES, "anchors"), layers.takeLast(9).map { it.getString("id") })
            val firstText = layers.indexOfFirst { it.getString("type") == "symbol" }
            assertEquals("les taches se posent sous tous les textes", FIRST_TEXT, layers[firstText].getString("id"))
        }
    }

    @Test
    fun `un nom que les polices ne savent pas ecrire n'est pas envoye`() {
        listOf("Saint-Étienne", "Brașov", "Việt Trì", "L’Haÿ-les-Roses", "Київ", "Αθήνα").forEach { assertTrue(it, isWritable(it)) }
        listOf("القاهرة", "東京").forEach { assertFalse(it, isWritable(it)) }
    }
}
