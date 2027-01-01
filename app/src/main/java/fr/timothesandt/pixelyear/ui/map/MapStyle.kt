package fr.timothesandt.pixelyear.ui.map

import androidx.core.graphics.toColorInt
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.place.Region
import org.json.JSONArray
import org.json.JSONObject

/** Le fond s'efface : la seule couleur vive reste celle des notes. */
private class MapColors(
    val sea: String,
    val land: String,
    val green: String,
    val built: String,
    val border: String,
    val street: String,
    val road: String,
    val rail: String,
    val text: String,
)

private val LIGHT = MapColors(
    sea = "#cfdde9", land = "#f6f3f9", green = "#e2ebdf", built = "#e6e0ec", border = "#a79db6",
    street = "#ffffff", road = "#d9cfe2", rail = "#c3bacd", text = "#4f475e",
)
private val DARK = MapColors(
    sea = "#14202c", land = "#2a2536", green = "#26302c", built = "#353044", border = "#6c6380",
    street = "#3d374c", road = "#575068", rail = "#4b445b", text = "#d3ccdf",
)

/** En ARGB. */
fun seaColor(dark: Boolean): Int = (if (dark) DARK else LIGHT).sea.toColorInt()

const val TOWNS = "towns"
const val MARKERS = "markers"
const val CIRCLES = "circles"

/**
 * Le style de la carte, pour MapLibre. Tout ce qu'il nomme est sur le téléphone : le fond et les polices dans l'app, les
 * [regions] parmi ses fichiers. Aucune adresse Internet (`MapStyleTest`).
 */
fun mapStyle(dark: Boolean, regions: List<Region>): String {
    val colors = if (dark) DARK else LIGHT
    val sources = JSONObject()
        .put("land", geoJson("asset://map/terres.json"))
        .put("borders", geoJson("asset://map/frontieres.json"))
        .put("lakes", geoJson("asset://map/lacs.json"))
    val layers = mutableListOf(
        JSONObject().put("id", "sea").put("type", "background").put("paint", JSONObject().put("background-color", colors.sea)),
        layer("land", "fill", "land").paint("fill-color" to colors.land),
        layer("lakes", "fill", "lakes").paint("fill-color" to colors.sea),
    )
    regions.forEachIndexed { i, region ->
        sources.put("region$i", JSONObject().put("type", "vector").put("url", "mbtiles://${region.file.path}"))
        // Ce fichier ne dessine que la mer : sous lui, tout ce qu'il couvre est d'abord de la terre.
        sources.put("ground$i", geoJson(rectangles(region.land)))
        layers += layer("ground$i", "fill", "ground$i").put("minzoom", DETAIL_ZOOM).paint("fill-color" to colors.land, "fill-antialias" to false)
    }
    // Chaque calque pour toutes les régions à la fois : deux voisines ne se recouvrent pas.
    fun detail(id: String, type: String, from: String, minZoom: Double, filter: String? = null, change: JSONObject.() -> Unit) =
        regions.indices.forEach { i ->
            val made = layer("$id$i", type, "region$i").put("source-layer", from).put("minzoom", minZoom)
            if (filter != null) made.put("filter", JSONArray(filter))
            layers += made.apply(change)
        }
    detail("green", "fill", "land", 9.0, kinds("forest", "wood", "grass", "grassland", "meadow", "park", "scrub", "heath", "garden", "village_green", "recreation_ground", "cemetery", "orchard", "vineyard")) {
        paint("fill-color" to colors.green)
    }
    detail("ocean", "fill", "ocean", DETAIL_ZOOM) { paint("fill-color" to colors.sea) }
    detail("water", "fill", "water_polygons", 6.0) { paint("fill-color" to colors.sea) }
    detail("rivers", "line", "water_lines", 9.0) { paint("line-color" to colors.sea, "line-width" to widths(9, 0.6, 16, 4.0)) }
    detail("buildings", "fill", "buildings", 14.0) { paint("fill-color" to colors.built) }
    detail("rails", "line", "streets", 11.0, """["==",["get","rail"],true]""") { paint("line-color" to colors.rail, "line-width" to widths(11, 0.5, 16, 1.5)) }
    detail("paths", "line", "streets", 14.0, kinds("footway", "path", "track", "cycleway", "steps", "bridleway", "service")) {
        paint("line-color" to colors.street, "line-width" to widths(14, 0.6, 18, 3.0))
    }
    detail("streets", "line", "streets", 12.0, kinds("residential", "unclassified", "living_street", "pedestrian", "tertiary", "secondary")) {
        paint("line-color" to colors.street, "line-width" to widths(12, 0.8, 18, 12.0))
        put("layout", JSONObject().put("line-cap", "round"))
    }
    detail("roads", "line", "streets", 5.0, kinds("motorway", "trunk", "primary")) {
        paint("line-color" to colors.road, "line-width" to widths(5, 0.5, 18, 16.0))
        put("layout", JSONObject().put("line-cap", "round"))
    }
    layers += layer("borders", "line", "borders").paint("line-color" to colors.border, "line-width" to widths(2, 0.5, 8, 1.4))
    detail("street-names", "symbol", "street_labels", 14.0) { text(colors, READABLE_NAME, 11.0).getJSONObject("layout").put("symbol-placement", "line") }
    detail("places", "symbol", "place_labels", DETAIL_ZOOM) {
        text(colors, READABLE_NAME, 13.0).getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["coalesce",["get","population"],0]]"""))
    }
    // Les villes de l'app, là où aucune région ne donne les siennes.
    sources.put(TOWNS, geoJson(empty()))
    layers += layer(TOWNS, "symbol", TOWNS).text(colors, """["get","name"]""", 13.0).apply {
        getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["get","people"]]"""))
    }
    sources.put(MARKERS, geoJson(empty()))
    layers += layer(CIRCLES, "circle", MARKERS).paint(
        "circle-color" to JSONArray("""["get","color"]"""),
        "circle-radius" to JSONArray("""["get","radius"]"""),
        "circle-stroke-color" to JSONArray("""["get","edge"]"""),
        "circle-stroke-width" to JSONArray("""["case",["get","open"],4,2]"""),
    )
    layers += layer("counts", "symbol", MARKERS).text(colors, """["get","count"]""", 15.0).apply {
        getJSONObject("layout").put("text-allow-overlap", true).put("text-ignore-placement", true)
        put("paint", JSONObject().put("text-color", JSONArray("""["get","ink"]""")))
    }
    return JSONObject().put("version", 8).put("glyphs", "asset://map/fonts/{fontstack}/{range}.pbf").put("sources", sources).put("layers", JSONArray(layers)).toString()
}

/** À partir d'ici, une région dessine sa propre côte. */
private const val DETAIL_ZOOM = 8.0

private fun geoJson(data: Any) = JSONObject().put("type", "geojson").put("data", data).put("maxzoom", 12)
private fun empty() = JSONObject().put("type", "FeatureCollection").put("features", JSONArray())
private fun layer(id: String, type: String, source: String) = JSONObject().put("id", id).put("type", type).put("source", source)
private fun JSONObject.paint(vararg values: Pair<String, Any>) = put("paint", JSONObject(values.toMap()))
private fun kinds(vararg names: String) = """["in",["get","kind"],["literal",${JSONArray(names.toList())}]]"""
private fun widths(fromZoom: Int, from: Double, toZoom: Int, to: Double) =
    JSONArray("""["interpolate",["exponential",1.5],["zoom"],$fromZoom,$from,$toZoom,$to]""")

private fun JSONObject.text(colors: MapColors, field: String, size: Double) = put(
    "layout",
    JSONObject().put("text-field", JSONArray(field)).put("text-font", JSONArray(listOf("NotoSansRegular"))).put("text-size", size),
).paint("text-color" to colors.text, "text-halo-color" to colors.land, "text-halo-width" to 1.4)

private fun rectangles(all: List<MapBounds>) = JSONObject().put("type", "FeatureCollection").put(
    "features",
    JSONArray(
        all.map { (south, west, north, east) ->
            val ring = listOf(west to south, east to south, east to north, west to north, west to south).map { (x, y) -> JSONArray(listOf(x, y)) }
            JSONObject().put("type", "Feature").put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray(listOf(JSONArray(ring)))))
        },
    ),
)

/**
 * La police de la carte dessine les alphabets latin, grec et cyrillique. Un nom dans un autre alphabet, qui vient alors
 * après tous ceux-là dans l'ordre des caractères, est remplacé par son nom anglais si le fichier le donne.
 */
private const val READABLE_NAME =
    """["case",["<",["to-string",["get","name"]],"\u0530"],["to-string",["get","name"]],["to-string",["coalesce",["get","name_en"],["get","name"]]]]"""

/** Tout le nom s'écrit-il avec la police de la carte ? Sinon il n'en resterait que des morceaux. */
fun isWritable(name: String): Boolean = name.all { it.code < 0x500 || it.code in 0x1E00..0x1EFF || it.code in 0x2000..0x20FF }
