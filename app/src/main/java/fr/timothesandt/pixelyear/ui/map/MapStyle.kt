package fr.timothesandt.pixelyear.ui.map

import androidx.core.graphics.toColorInt
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.place.Region
import org.json.JSONArray
import org.json.JSONObject

/** Un atlas calme : le fond a ses couleurs, plus douces que celles des notes, qui restent ce qu'on voit d'abord. */
private class MapColors(
    /** Du bord au plus profond. */
    val seas: List<String>,
    val coast: String,
    val river: String,
    val land: String,
    val forest: String,
    val grass: String,
    val field: String,
    val sand: String,
    val rock: String,
    val wet: String,
    val town: String,
    val works: String,
    val building: String,
    val border: String,
    val inner: String,
    val street: String,
    val road: String,
    val motorway: String,
    val roadEdge: String,
    val rail: String,
    val text: String,
    val country: String,
    val seaText: String,
    val halo: String,
    /** Autour du contour d'un point, pour qu'il se détache aussi d'un fond de la couleur du contour. */
    val shade: String,
    /** L'image du relief n'existe qu'en clair : en sombre, elle est assombrie au dessin. */
    val relief: Map<String, Any>,
)

private val LIGHT = MapColors(
    seas = listOf("#b9dbee", "#a9d0e8", "#9ac4e0", "#8cb8d8"), coast = "#7ba6c4", river = "#86b7d6", land = "#e8efd9",
    forest = "#bfdbae", grass = "#d6e8bd", field = "#f1edd3", sand = "#f4e6bd", rock = "#dcd8d1", wet = "#cfe5d9",
    town = "#e6dfe6", works = "#dfd9e2", building = "#d2c8d5", border = "#7d6f90", inner = "#9d93ab",
    street = "#ffffff", road = "#fde3a1", motorway = "#f7bd7c", roadEdge = "#c9bcae", rail = "#a99fb4",
    text = "#2b2438", country = "#5a4a70", seaText = "#3d6c8f", halo = "#ffffff", shade = "#1d1829",
    relief = mapOf("raster-saturation" to 0.08, "raster-contrast" to 0.04),
)
private val DARK = MapColors(
    seas = listOf("#17324a", "#132b41", "#102438", "#0d1e30"), coast = "#3f6483", river = "#2f5a7a", land = "#2c352f",
    forest = "#26392d", grass = "#2f3f31", field = "#373629", sand = "#453e2c", rock = "#3a3740", wet = "#253b38",
    town = "#37323f", works = "#332f3c", building = "#474051", border = "#a294b8", inner = "#75698a",
    street = "#4f485d", road = "#7c6a45", motorway = "#94683f", roadEdge = "#1d1926", rail = "#625873",
    text = "#f1ecf7", country = "#d4c6e8", seaText = "#8fb9d8", halo = "#15121d", shade = "#f6f2fa",
    relief = mapOf("raster-brightness-max" to 0.4, "raster-saturation" to -0.15, "raster-contrast" to 0.1),
)

/** En ARGB. */
fun seaColor(dark: Boolean): Int = (if (dark) DARK else LIGHT).seas.first().toColorInt()

const val TOWNS = "towns"
const val MARKERS = "markers"
const val CIRCLES = "circles"

/** Le zoom où la note s'écrit sous son point : d'assez près pour que les endroits d'une ville se séparent. */
const val SCORE_ZOOM = 9.0

/**
 * Le style de la carte, pour MapLibre. Tout ce qu'il nomme est sur le téléphone : le fond et les polices dans l'app, les
 * [regions] parmi ses fichiers. Aucune adresse Internet (`MapStyleTest`). [textScale] : la taille de texte du téléphone.
 */
fun mapStyle(dark: Boolean, regions: List<Region>, textScale: Double = 1.0): String {
    val colors = if (dark) DARK else LIGHT
    val sources = JSONObject()
        .put("relief", JSONObject().put("type", "raster").put("url", "pmtiles://asset://map/relief.pmtiles").put("tileSize", 512))
        .put("base", JSONObject().put("type", "vector").put("url", "pmtiles://asset://map/fond.pmtiles"))
        .put("countries", geoJson("asset://map/pays.json"))
        .put("sea-names", geoJson("asset://map/noms-mers.json"))
    val layers = mutableListOf(
        JSONObject().put("id", "back").put("type", "background").put("paint", JSONObject().put("background-color", colors.land)),
        layer("relief", "raster", "relief").put("paint", JSONObject(colors.relief).put("raster-fade-duration", 0)),
    )
    fun base(id: String, from: String, type: String, minZoom: Double, vararg paint: Pair<String, Any>): JSONObject =
        layer(id, type, "base").put("source-layer", from).put("minzoom", minZoom).paint(*paint).also { layers += it }
    base("towns-shape", "villes", "fill", 5.0, "fill-color" to colors.town, "fill-opacity" to fade(5.0, 0.0, 6.5, 0.75))
    // L'image déborde sur la mer : la vraie côte la recouvre, nette à tous les zooms.
    listOf(0, 200, 2000, 4000).forEachIndexed { i, depth ->
        base("sea$depth", "mer", "fill", 0.0, "fill-color" to colors.seas[i]).put("filter", JSONArray("""["==",["get","p"],$depth]"""))
    }
    base("coast", "cote", "line", 0.0, "line-color" to colors.coast, "line-width" to widths(1, 0.4, 9, 1.4))
    base("big-rivers", "rivieres", "line", 2.0, "line-color" to colors.river, "line-width" to widths(3, 0.5, 9, 2.2)).put("filter", fromZoom())
    base("lakes", "lacs", "fill", 0.0, "fill-color" to colors.seas[0], "fill-outline-color" to colors.coast)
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
    val grounds = listOf(
        listOf("residential", "garages") to colors.town,
        listOf("industrial", "commercial", "retail", "railway", "landfill", "brownfield", "quarry", "farmyard") to colors.works,
        listOf("farmland", "greenhouse_horticulture", "plant_nursery", "greenfield") to colors.field,
        listOf("grass", "grassland", "meadow", "park", "garden", "village_green", "recreation_ground", "cemetery", "allotments", "orchard", "vineyard", "heath", "scrub") to colors.grass,
        listOf("forest", "wood") to colors.forest,
        listOf("sand", "beach", "shingle") to colors.sand,
        listOf("rock", "bare_rock", "scree") to colors.rock,
        listOf("marsh", "bog", "string_bog", "swamp", "wet_meadow", "wetland") to colors.wet,
    )
    detail("land", "fill", "land", DETAIL_ZOOM, kinds(grounds.flatMap { it.first })) {
        val match = JSONArray(listOf("match", JSONArray(listOf("get", "kind"))))
        grounds.forEach { (names, color) -> match.put(JSONArray(names)).put(color) }
        paint("fill-color" to match.put(colors.land))
    }
    detail("ocean", "fill", "ocean", DETAIL_ZOOM) { paint("fill-color" to colors.seas[0]) }
    detail("water", "fill", "water_polygons", 6.0) { paint("fill-color" to colors.seas[0]) }
    detail("rivers", "line", "water_lines", 9.0) { paint("line-color" to colors.river, "line-width" to widths(9, 0.6, 16, 4.0)) }
    detail("buildings", "fill", "buildings", 14.0) { paint("fill-color" to colors.building) }
    detail("rails", "line", "streets", 11.0, """["==",["get","rail"],true]""") { paint("line-color" to colors.rail, "line-width" to widths(11, 0.5, 16, 1.5)) }
    detail("paths", "line", "streets", 14.0, kinds(listOf("footway", "path", "track", "cycleway", "steps", "bridleway", "service"))) {
        paint("line-color" to colors.street, "line-width" to widths(14, 0.6, 18, 3.0))
    }
    // Chaque route deux fois : son bord d'abord, pour qu'elle se détache du sol sans couleur criarde.
    fun roads(id: String, minZoom: Double, names: List<String>, color: String, from: Pair<Int, Double>, to: Pair<Int, Double>) {
        val round = JSONObject().put("line-cap", "round").put("line-join", "round")
        detail("$id-edge", "line", "streets", maxOf(minZoom, 11.0), kinds(names)) {
            paint("line-color" to colors.roadEdge, "line-width" to widths(from.first, from.second + 0.8, to.first, to.second + 2)).put("layout", round)
        }
        detail(id, "line", "streets", minZoom, kinds(names)) { paint("line-color" to color, "line-width" to widths(from.first, from.second, to.first, to.second)).put("layout", round) }
    }
    roads("streets", 12.0, listOf("residential", "unclassified", "living_street", "pedestrian", "tertiary"), colors.street, 12 to 0.8, 18 to 12.0)
    roads("roads", 8.0, listOf("primary", "secondary"), colors.road, 8 to 0.6, 18 to 14.0)
    roads("motorways", 5.0, listOf("motorway", "trunk"), colors.motorway, 5 to 0.5, 18 to 16.0)
    base("inner-borders", "regions", "line", 3.5, "line-color" to colors.inner, "line-width" to widths(4, 0.4, 9, 1.0), "line-opacity" to fade(3.5, 0.0, 5.0, 0.8))
        .getJSONObject("paint").put("line-dasharray", JSONArray(listOf(3, 2)))
    base("borders", "frontieres", "line", 0.0, "line-color" to colors.border, "line-width" to widths(2, 0.6, 8, 1.8), "line-opacity" to 0.8)

    fun size(value: Double) = value * textScale
    detail("street-names", "symbol", "street_labels", 14.0) { text(colors, READABLE_NAME, size(11.0)).getJSONObject("layout").put("symbol-placement", "line") }
    layers += layer("sea-names", "symbol", "sea-names").put("minzoom", 1.0).text(colors, """["get","n"]""", size(11.5), colors.seaText).put("filter", fromZoom()).apply {
        getJSONObject("layout").put("text-letter-spacing", 0.12).put("text-max-width", 7)
    }
    // Les villes de l'app, là où aucune région ne donne les siennes.
    sources.put(TOWNS, geoJson(empty()))
    layers += layer(TOWNS, "symbol", TOWNS).put("minzoom", 2.5).text(colors, """["get","name"]""", size(12.0)).apply {
        getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["get","people"]]""")).put("text-padding", 6)
            .put("text-size", JSONArray("""["interpolate",["linear"],["get","people"],50,${size(11.5)},3000,${size(13.0)},30000,${size(15.0)}]"""))
    }
    detail("places", "symbol", "place_labels", DETAIL_ZOOM) {
        text(colors, READABLE_NAME, size(13.0)).getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["coalesce",["get","population"],0]]"""))
    }
    layers += layer("countries", "symbol", "countries").text(colors, """["get","n"]""", size(13.0), colors.country).put("filter", fromZoom()).put("maxzoom", 6.5).apply {
        getJSONObject("layout").put("symbol-sort-key", JSONArray("""["get","r"]""")).put("text-letter-spacing", 0.06).put("text-max-width", 7)
    }

    sources.put(MARKERS, geoJson(empty()))
    fun grown(by: Double) = JSONArray("""["+",["get","radius"],["case",["get","open"],${by + 1.5},$by]]""")
    layers += layer("shades", "circle", MARKERS).paint("circle-color" to colors.shade, "circle-opacity" to 0.55, "circle-radius" to grown(MapRules.EDGE + 1))
    layers += layer(CIRCLES, "circle", MARKERS).paint(
        "circle-color" to JSONArray("""["get","color"]"""),
        "circle-radius" to JSONArray("""["get","radius"]"""),
        "circle-stroke-color" to JSONArray("""["get","edge"]"""),
        "circle-stroke-width" to JSONArray("""["case",["get","open"],${MapRules.EDGE + 1.5},${MapRules.EDGE}]"""),
    )
    // La note cherche un côté libre, et attend qu'on approche s'il n'y en a pas.
    layers += layer("scores", "symbol", MARKERS).put("minzoom", SCORE_ZOOM).text(colors, """["get","score"]""", size(13.0)).apply {
        getJSONObject("layout").put("text-variable-anchor", JSONArray(listOf("top", "right", "left", "bottom"))).put("text-justify", "auto").put("text-padding", 1)
            .put("text-radial-offset", JSONArray("""["/",["+",["get","radius"],${MapRules.EDGE + 2}],${size(13.0)}]"""))
        getJSONObject("paint").put("text-halo-width", 2.0)
    }
    layers += layer("counts", "symbol", MARKERS).text(colors, """["get","count"]""", size(11.0)).apply {
        getJSONObject("layout").put("text-allow-overlap", true).put("text-padding", 0)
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
private fun kinds(names: List<String>) = """["in",["get","kind"],["literal",${JSONArray(names)}]]"""

/** Ce qui ne mérite d'être montré qu'à partir de son propre zoom, `z`, compté pour des cases deux fois plus petites. */
private fun fromZoom() = JSONArray("""["<=",["get","z"],["+",["zoom"],1]]""")
private fun fade(fromZoom: Double, from: Double, toZoom: Double, to: Double) = JSONArray("""["interpolate",["linear"],["zoom"],$fromZoom,$from,$toZoom,$to]""")
private fun widths(fromZoom: Int, from: Double, toZoom: Int, to: Double) =
    JSONArray("""["interpolate",["exponential",1.5],["zoom"],$fromZoom,$from,$toZoom,$to]""")

private fun JSONObject.text(colors: MapColors, field: String, size: Double, color: String = colors.text) = put(
    "layout",
    JSONObject().put("text-field", JSONArray(field)).put("text-font", JSONArray(listOf("NotoSansRegular"))).put("text-size", size),
).paint("text-color" to color, "text-halo-color" to colors.halo, "text-halo-width" to 1.3)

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
