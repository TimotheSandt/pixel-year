package fr.timothesandt.pixelyear.ui.map

import fr.timothesandt.pixelyear.online.MapKind
import fr.timothesandt.pixelyear.online.MapServices
import fr.timothesandt.pixelyear.online.OnlineMapState
import fr.timothesandt.pixelyear.place.Region
import org.json.JSONArray
import org.json.JSONObject

/** Les rues en ligne dessinent tout : une carte détaillée par-dessous écrirait les mêmes noms une deuxième fois. */
fun OnlineMapState.regions(all: List<Region>): List<Region> = if (isLive && shown == MapKind.STREETS) emptyList() else all

/**
 * Pose la carte en ligne sur [style], celui de la carte hors ligne. Le style est écrit ici et non lu chez le service : il
 * pourrait y nommer un jour n'importe quelle adresse, il demanderait des polices et des images en plus, et la carte hors
 * ligne ne serait plus dessous quand il manque.
 */
fun OnlineMapState.dress(style: String, dark: Boolean, textScale: Double): String {
    if (shown == MapKind.OFFLINE) return style
    val root = JSONObject(style)
    val layers = root.getJSONArray("layers").let { all -> MutableList(all.length()) { all.getJSONObject(it) } }
    // L'un sous les frontières et tous les textes, l'autre sous les noms de villes.
    fun putBefore(id: String, added: List<JSONObject>) = layers.addAll(layers.indexOfFirst { it.getString("id") == id }.also { check(it >= 0) { id } }, added)
    val sources = root.getJSONObject("sources")
    if (shown == MapKind.SATELLITE) {
        sources.put(
            ONLINE,
            JSONObject().put("type", "raster").put("tiles", JSONArray(listOf(MapServices.SATELLITE))).put("tileSize", 256).put("maxzoom", MapServices.SATELLITE_ZOOM),
        )
        putBefore(FIRST_LINE, listOf(layer("$ONLINE-image", "raster", ONLINE)))
    } else {
        sources.put(ONLINE, JSONObject().put("type", "vector").put("url", MapServices.STREETS))
        // De près, le fond hors ligne est trop grossier : sa côte passerait au milieu des rues. En panne, il revient.
        if (isLive) layers.filter { it.getString("id") in COARSE }.forEach { it.put("maxzoom", STREETS_ZOOM) }
        val colors = mapColors(dark)
        putBefore(FIRST_LINE, listOfNotNull(if (isLive) cover(colors) else null) + ground(colors) + streets(colors))
        putBefore(TOWNS, names(colors, textScale))
    }
    return root.put("layers", JSONArray(layers)).toString()
}

/** De plus loin, la carte hors ligne suffit : rien n'est demandé. */
const val STREETS_ZOOM = 8.0
private const val ONLINE = "online"
private const val FIRST_LINE = "inner-borders"
private val COARSE = setOf("inner-borders", "borders", TOWNS)

private fun cover(colors: MapColors) = JSONObject().put("id", "$ONLINE-ground").put("type", "background").put("minzoom", STREETS_ZOOM).paint("background-color" to colors.land)

private fun online(id: String, type: String, from: String, minZoom: Double, filter: String? = null, vararg paint: Pair<String, Any>) =
    layer("$ONLINE-$id", type, ONLINE).put("source-layer", from).put("minzoom", minZoom).paint(*paint).apply { if (filter != null) put("filter", JSONArray(filter)) }

private fun classes(vararg names: String) = """["in",["get","class"],["literal",${JSONArray(names.toList())}]]"""

private fun ground(colors: MapColors): List<JSONObject> {
    fun fill(id: String, from: String, color: String, vararg names: String) = online(id, "fill", from, STREETS_ZOOM, classes(*names), "fill-color" to color)
    return listOf(
        fill("town", "landuse", colors.town, "residential", "suburb", "quarter", "neighbourhood"),
        fill("works", "landuse", colors.works, "industrial", "commercial", "retail", "railway", "quarry", "hospital", "school", "university", "college", "kindergarten", "military"),
        fill("field", "landcover", colors.field, "farmland"),
        fill("grass", "landcover", colors.grass, "grass"),
        fill("garden", "landuse", colors.grass, "cemetery", "pitch", "playground", "stadium", "track", "zoo", "theme_park"),
        fill("forest", "landcover", colors.forest, "wood"),
        fill("sand", "landcover", colors.sand, "sand"),
        fill("rock", "landcover", colors.rock, "rock", "ice"),
        fill("wet", "landcover", colors.wet, "wetland"),
        online("water", "fill", "water", STREETS_ZOOM, """["!=",["get","brunnel"],"tunnel"]""", "fill-color" to colors.seas[0]),
        online("rivers", "line", "waterway", STREETS_ZOOM, """["!=",["get","brunnel"],"tunnel"]""", "line-color" to colors.river, "line-width" to widths(9, 0.6, 16, 4.0)),
        online("runways", "line", "aeroway", 10.0, classes("runway", "taxiway"), "line-color" to colors.works, "line-width" to widths(10, 1.0, 16, 24.0)),
        online("buildings", "fill", "building", 14.0, null, "fill-color" to colors.building, "fill-opacity" to fade(14.0, 0.3, 15.5, 1.0)),
    )
}

private fun streets(colors: MapColors): List<JSONObject> {
    val round = JSONObject().put("line-cap", "round").put("line-join", "round")
    // Le bord d'abord, pour que la route se détache du sol. Sous terre, elle s'efface.
    fun road(id: String, minZoom: Double, color: String, from: Pair<Int, Double>, to: Pair<Int, Double>, vararg names: String): List<JSONObject> {
        fun line(name: String, zoom: Double, shade: String, more: Double) = online(
            name, "line", "transportation", zoom, classes(*names),
            "line-color" to shade,
            "line-width" to widths(from.first, from.second + more, to.first, to.second + more * 2),
            "line-opacity" to JSONArray("""["case",["==",["get","brunnel"],"tunnel"],0.35,1]"""),
        ).put("layout", round)
        return listOf(line("$id-edge", maxOf(minZoom, 11.0), colors.roadEdge, 0.9), line(id, minZoom, color, 0.0))
    }
    return listOf(
        online("rails", "line", "transportation", 11.0, """["all",["==",["get","class"],"rail"],["!=",["get","brunnel"],"tunnel"]]""", "line-color" to colors.rail, "line-width" to widths(11, 0.5, 16, 1.5)),
        online("paths", "line", "transportation", 14.0, classes("path", "track"), "line-color" to colors.street, "line-width" to widths(14, 0.6, 18, 3.0)),
    ) + road("small", 13.0, colors.street, 13 to 0.6, 18 to 12.0, "minor", "service") +
        road("streets", 10.0, colors.street, 10 to 0.5, 18 to 14.0, "tertiary") +
        road("roads", STREETS_ZOOM, colors.road, 8 to 0.6, 18 to 15.0, "primary", "secondary") +
        road("motorways", STREETS_ZOOM, colors.motorway, 8 to 1.0, 18 to 16.0, "motorway", "trunk") +
        listOf(
            online("regions", "line", "boundary", STREETS_ZOOM, """["all",["==",["get","admin_level"],4],["!=",["get","maritime"],1]]""", "line-color" to colors.inner, "line-width" to 1, "line-dasharray" to JSONArray(listOf(3, 2))),
            online("borders", "line", "boundary", STREETS_ZOOM, """["all",["==",["get","admin_level"],2],["!=",["get","maritime"],1]]""", "line-color" to colors.border, "line-width" to 1.8),
        )
}

/** Le nom français, sinon celui du pays s'il est écrit avec les lettres de l'app, sinon sa transcription. */
private const val NAME =
    """["case",["has","name:fr"],["get","name:fr"],["<",["to-string",["get","name"]],"\u0530"],["to-string",["get","name"]],["to-string",["coalesce",["get","name:latin"],["get","name:en"],""]]]"""

private fun names(colors: MapColors, textScale: Double): List<JSONObject> {
    fun written(id: String, from: String, minZoom: Double, size: Double, color: String, filter: String?, field: String = NAME) =
        online(id, "symbol", from, minZoom, filter).text(colors, field, size * textScale, color)
    fun JSONObject.ranked() = apply { getJSONObject("layout").put("symbol-sort-key", JSONArray("""["to-number",["get","rank"],99]""")) }
    fun JSONObject.along() = apply { getJSONObject("layout").put("symbol-placement", "line") }
    return listOf(
        written("numbers", "housenumber", 17.0, 10.0, colors.country, null, """["to-string",["get","housenumber"]]"""),
        // Commerces et autres repères : les plus connus d'abord, tous de très près.
        written("shops", "poi", 15.0, 11.0, colors.country, """["<=",["to-number",["get","rank"],99],["step",["zoom"],4,16,12,17,200]]""").ranked()
            .apply { getJSONObject("layout").put("text-max-width", 8).put("text-padding", 4) },
        written("street-names", "transportation_name", 13.0, 11.0, colors.text, classes("minor", "service", "path", "track", "tertiary", "secondary", "primary", "trunk")).along(),
        written("river-names", "waterway", 12.0, 11.0, colors.seaText, null).along(),
        written("lake-names", "water_name", STREETS_ZOOM, 11.5, colors.seaText, """["==",["geometry-type"],"Point"]"""),
        written("quarters", "place", 12.0, 12.0, colors.country, classes("suburb", "quarter", "neighbourhood", "hamlet", "isolated_dwelling")).ranked(),
        written("villages", "place", 10.0, 12.5, colors.text, classes("village", "island")).ranked(),
        written("cities", "place", STREETS_ZOOM, 14.5, colors.text, classes("city", "town")).ranked(),
    )
}
