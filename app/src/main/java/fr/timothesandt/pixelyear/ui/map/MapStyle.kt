package fr.timothesandt.pixelyear.ui.map

import androidx.core.graphics.toColorInt
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.domain.NameLayout
import fr.timothesandt.pixelyear.domain.PaintSpots
import fr.timothesandt.pixelyear.domain.Side
import fr.timothesandt.pixelyear.place.Region
import org.json.JSONArray
import org.json.JSONObject

/** Un atlas calme : le fond a ses couleurs, plus douces que celles des notes, qui restent ce qu'on voit d'abord. */
internal class MapColors(
    val sea: String,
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
    /** Le fichier d'images du relief. */
    val relief: String,
)

private val LIGHT = MapColors(
    sea = "#a9d0e8", coast = "#7ba6c4", river = "#86b7d6", land = "#e8efd9",
    forest = "#bfdbae", grass = "#d6e8bd", field = "#f1edd3", sand = "#f4e6bd", rock = "#dcd8d1", wet = "#cfe5d9",
    town = "#e6dfe6", works = "#dfd9e2", building = "#d2c8d5", border = "#7d6f90", inner = "#9d93ab",
    street = "#ffffff", road = "#fde3a1", motorway = "#f7bd7c", roadEdge = "#c9bcae", rail = "#a99fb4",
    text = "#2b2438", country = "#5a4a70", seaText = "#3d6c8f", halo = "#ffffff", relief = "relief",
)
private val DARK = MapColors(
    sea = "#1b274f", coast = "#5b6ea6", river = "#4a62a0", land = "#2c4a48",
    forest = "#25443a", grass = "#33523f", field = "#46503f", sand = "#5d5745", rock = "#5a5d55", wet = "#2a4a52",
    town = "#454a5c", works = "#3e4356", building = "#5a5a72", border = "#cfc6e2", inner = "#8f8ba8",
    street = "#66697f", road = "#8f7d55", motorway = "#b07f4c", roadEdge = "#1c2336", rail = "#7d7a95",
    text = "#f6f2fa", country = "#ddd2f0", seaText = "#a9bbea", halo = "#17141f", relief = "relief-nuit",
)

internal fun mapColors(dark: Boolean): MapColors = if (dark) DARK else LIGHT

/** En ARGB. */
fun seaColor(dark: Boolean): Int = (if (dark) DARK else LIGHT).sea.toColorInt()

const val TOWNS = "towns"
const val SPOTS = "spots"
const val QUOTES = "quotes"
const val POINTERS = "pointers"

/** Le premier texte : les taches se posent juste dessous. */
const val FIRST_TEXT = "sea-names"

/** Le nom d'un endroit : sa taille en dp, et sa largeur la plus grande en nombre de fois cette taille. */
const val NAME_SIZE = 13.0
const val NAME_EMS = 9.0

/** Les villes du fond, en dp. */
const val TOWN_SIZE = 12.0

/** Le zoom où les lieux précis prennent leur propre nom, et où la ville cesse de prêter le sien : d'assez près pour que les endroits d'une ville se séparent. */
const val CITY_NAME_ZOOM = 9.0

/**
 * Le style de la carte, pour MapLibre. Tout ce qu'il nomme est sur le téléphone : le fond et les polices dans l'app, les
 * [regions] parmi ses fichiers. Aucune adresse Internet (`MapStyleTest`). [textScale] : la taille de texte du téléphone.
 */
fun mapStyle(dark: Boolean, regions: List<Region>, textScale: Double = 1.0): String {
    val colors = if (dark) DARK else LIGHT
    val sources = JSONObject()
        .put("relief", JSONObject().put("type", "raster").put("url", "pmtiles://asset://map/${colors.relief}.pmtiles").put("tileSize", 512))
        .put("base", JSONObject().put("type", "vector").put("url", "pmtiles://asset://map/fond.pmtiles"))
        .put("countries", geoJson("asset://map/pays.json"))
        .put("sea-names", geoJson("asset://map/noms-mers.json"))
    val layers = mutableListOf(
        JSONObject().put("id", "back").put("type", "background").put("paint", JSONObject().put("background-color", colors.sea)),
        layer("relief", "raster", "relief").paint("raster-fade-duration" to 0),
    )
    fun base(id: String, from: String, type: String, minZoom: Double, vararg paint: Pair<String, Any>): JSONObject =
        layer(id, type, "base").put("source-layer", from).put("minzoom", minZoom).paint(*paint).also { layers += it }
    base("towns-shape", "villes", "fill", 5.0, "fill-color" to colors.town, "fill-opacity" to fade(5.0, 0.0, 6.5, 0.75))
    // L'image déborde sur la mer : la vraie côte la recouvre, nette à tous les zooms.
    base("sea", "mer", "fill", 0.0, "fill-color" to colors.sea)
    // De près, cette côte simplifiée est à côté de la vraie : mieux vaut ne pas la souligner.
    base("coast", "cote", "line", 0.0, "line-color" to colors.coast, "line-width" to widths(1, 0.4, 9, 1.4), "line-opacity" to fade(7.5, 1.0, 9.5, 0.0))
    base("big-rivers", "rivieres", "line", 2.0, "line-color" to colors.river, "line-width" to widths(3, 0.5, 9, 2.2)).put("filter", fromZoom())
    base("lakes", "lacs", "fill", 0.0, "fill-color" to colors.sea, "fill-outline-color" to colors.coast)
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
    detail("ocean", "fill", "ocean", DETAIL_ZOOM) { paint("fill-color" to colors.sea) }
    detail("water", "fill", "water_polygons", 6.0) { paint("fill-color" to colors.sea) }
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
    layers += layer("sea-names", "symbol", "sea-names").put("minzoom", 1.0).text(colors, """["get","n"]""", size(11.5), colors.seaText).put("filter", fromZoom()).apply {
        getJSONObject("layout").put("text-letter-spacing", 0.12).put("text-max-width", 7)
    }
    detail("street-names", "symbol", "street_labels", 14.0) { text(colors, READABLE_NAME, size(11.0)).getJSONObject("layout").put("symbol-placement", "line") }
    // Les villes de l'app, là où aucune région ne donne les siennes.
    sources.put(TOWNS, geoJson(empty()))
    layers += layer(TOWNS, "symbol", TOWNS).put("minzoom", 2.5).text(colors, """["get","name"]""", size(12.0)).apply {
        getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["get","people"]]""")).put("text-padding", 6)
            .put("text-size", JSONArray("""["interpolate",["linear"],["get","people"],50,${size(11.5)},3000,${size(13.0)},30000,${size(15.0)}]"""))
    }
    detail("places", "symbol", "place_labels", DETAIL_ZOOM) {
        text(colors, READABLE_NAME, size(13.0)).getJSONObject("layout").put("symbol-sort-key", JSONArray("""["-",0,["coalesce",["get","population"],0]]"""))
    }
    layers += layer("countries", "symbol", "countries").text(colors, """["get","n"]""", size(13.0), colors.country).put("filter", fromZoom(WORLD_COUNTRIES)).put("maxzoom", 6.5).apply {
        getJSONObject("layout").put("symbol-sort-key", JSONArray("""["get","r"]""")).put("text-letter-spacing", 0.06).put("text-max-width", 7)
    }

    sources.put(SPOTS, geoJson(empty()))
    sources.put(QUOTES, geoJson(empty()))
    // Le côté est choisi par l'app, qui connaît les étiquettes (`NameLayout`). Un calque par côté.
    mapOf(Side.RIGHT to "left", Side.LEFT to "right", Side.BOTTOM to "top", Side.TOP to "bottom").forEach { (side, anchor) ->
        layers += layer("names-$anchor", "symbol", SPOTS).put("filter", JSONArray("""["==",["get","side"],"$side"]""")).text(colors, """["get","name"]""", size(NAME_SIZE)).apply {
            getJSONObject("layout").put("text-variable-anchor", JSONArray(listOf(anchor))).put("text-justify", "auto").put("text-padding", 1)
                .put("text-max-width", NAME_EMS).put("symbol-sort-key", JSONArray("""["-",0,["get","days"]]""")).put("text-radial-offset", growing(NameLayout.GAP, size(NAME_SIZE)))
            getJSONObject("paint").put("text-halo-width", 1.8)
        }
    }
    // L'endroit ouvert, puis un lieu désigné du doigt, qui n'a pas de tache.
    layers += layer("open", "circle", SPOTS).put("filter", JSONArray("""["has","open"]""")).paint("circle-radius" to growing(5.0, 1.0), "circle-opacity" to 0, "circle-stroke-color" to colors.text, "circle-stroke-width" to 2.5)
    layers += layer("held", "circle", SPOTS).put("filter", JSONArray("""["has","held"]""")).paint("circle-radius" to 8, "circle-color" to colors.halo, "circle-stroke-color" to colors.text, "circle-stroke-width" to 3)
    // Placées avant les noms, qui disparaissent plutôt que de les toucher.
    layers += quoteLayer(POINTERS)
    layers += quoteLayer(QUOTES)
    layers += layer("anchors", "circle", QUOTES).put("filter", JSONArray("""["==",["get","layer"],"$QUOTES"]"""))
        .paint("circle-radius" to 2.5, "circle-color" to colors.halo, "circle-stroke-color" to colors.text, "circle-stroke-width" to 1.5)
    return JSONObject().put("version", 8).put("glyphs", "asset://map/fonts/{fontstack}/{range}.pbf").put("sources", sources).put("layers", JSONArray(layers)).toString()
}

/** Vus du monde entier, les plus grands pays ont déjà leur nom : ils se placent selon leur importance. */
private const val WORLD_COUNTRIES = 3.0

/** À partir d'ici, une région dessine sa propre côte. */
private const val DETAIL_ZOOM = 8.0

/** Des images déjà dessinées, attachées à un lieu. Placées avant les noms, qui leur laissent donc la place. */
private fun quoteLayer(id: String) = layer(id, "symbol", QUOTES).put(
    "filter", JSONArray("""["==",["get","layer"],"$id"]"""),
).put(
    "layout",
    JSONObject().put("icon-image", JSONArray("""["get","icon"]""")).put("icon-offset", JSONArray("""["array","number",2,["get","offset"]]"""))
        .put("icon-allow-overlap", true).put("icon-padding", 2),
)

private fun geoJson(data: Any) = JSONObject().put("type", "geojson").put("data", data).put("maxzoom", 12)
private fun empty() = JSONObject().put("type", "FeatureCollection").put("features", JSONArray())
internal fun layer(id: String, type: String, source: String) = JSONObject().put("id", id).put("type", type).put("source", source)
internal fun JSONObject.paint(vararg values: Pair<String, Any>) = put("paint", JSONObject(values.toMap()))
private fun kinds(names: List<String>) = """["in",["get","kind"],["literal",${JSONArray(names)}]]"""

/** Ce qui ne mérite d'être montré qu'à partir de son propre zoom, `z`, compté pour des cases deux fois plus petites. */
private fun fromZoom(sooner: Double = 1.0) = JSONArray("""["<=",["get","z"],["+",["zoom"],$sooner]]""")
/** Le rayon d'une tache à tous les zooms, plus [more] dp, divisé par [unit] : ce que dit `PaintSpots.radiusAt`, redit à la carte. */
private fun growing(more: Double, unit: Double): JSONArray {
    val usual = """["get","usual"]"""
    // La courbe est droite en fonction du rayon, sauf tout près, où elle plafonne : deux rayons suffisent à la connaître.
    val (small, large) = 10.0 to 20.0
    val steps = PaintSpots.zoomSteps.joinToString(",") { zoom ->
        val slope = (PaintSpots.radiusAt(large, zoom) - PaintSpots.radiusAt(small, zoom)) / (large - small)
        """$zoom,["/",["+",["*",$usual,$slope],${PaintSpots.radiusAt(small, zoom) - slope * small + more}],$unit]"""
    }
    return JSONArray("""["interpolate",["linear"],["zoom"],$steps]""")
}

internal fun fade(fromZoom: Double, from: Double, toZoom: Double, to: Double) = JSONArray("""["interpolate",["linear"],["zoom"],$fromZoom,$from,$toZoom,$to]""")
internal fun widths(fromZoom: Int, from: Double, toZoom: Int, to: Double) =
    JSONArray("""["interpolate",["exponential",1.5],["zoom"],$fromZoom,$from,$toZoom,$to]""")

internal fun JSONObject.text(colors: MapColors, field: String, size: Double, color: String = colors.text) = put(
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
