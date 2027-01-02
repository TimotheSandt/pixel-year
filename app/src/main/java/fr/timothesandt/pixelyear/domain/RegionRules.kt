package fr.timothesandt.pixelyear.domain

/** Ce qu'un fichier de carte détaillée doit être. Il vient d'Internet : rien n'est garanti. */
object RegionRules {
    /** Début de tout fichier SQLite, donc de tout MBTiles. */
    private val HEADER = "SQLite format 3\u0000".toByteArray()
    const val HEADER_SIZE = 16
    private const val LONGEST_NAME = 40
    private val SUFFIX = Regex("""(-shortbread(-[\d.]+)?)?( ?\(\d+\))?(\.mbtiles)?$""", RegexOption.IGNORE_CASE)

    /** Les calques dont la carte a besoin, dans la description que le fichier donne de lui-même. */
    private val LAYERS = listOf("ocean", "streets", "place_labels")

    /** Cases de ce zoom : assez fines pour suivre la région, assez peu nombreuses pour être dessinées. */
    const val LAND_ZOOM = 10
    private const val MOST_ZOOM = 22

    fun isSqlite(start: ByteArray): Boolean = start.size >= HEADER_SIZE && HEADER.indices.all { start[it] == HEADER[it] }

    /** Un nom de fichier sûr, et le même à chaque fois, pour le téléchargement [id]. */
    fun fileNameOf(id: String): String = id.map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")

    /** « mayotte-shortbread-1.0.mbtiles » devient « Mayotte ». Nul s'il ne reste rien. */
    fun nameOf(file: String): String? = file.substringAfterLast('/').replace(SUFFIX, "").filterNot { it.isISOControl() }.trim()
        .take(LONGEST_NAME).replaceFirstChar { it.uppercase() }.ifBlank { null }

    /**
     * La zone couverte, ou nul si ce n'est pas une carte utilisable. La bibliothèque de la carte lit ces valeurs sans
     * les vérifier, et s'arrête net sur un nombre illisible : tout est donc contrôlé avant.
     */
    fun boundsOf(metadata: Map<String, String>): MapBounds? {
        val zooms = listOf("minzoom", "maxzoom").map { metadata[it]?.toIntOrNull()?.takeIf { zoom -> zoom in 0..MOST_ZOOM } ?: return null }
        if (zooms[0] > zooms[1] || metadata["format"] != "pbf" || "scale" in metadata) return null
        val described = metadata["json"].orEmpty()
        if (LAYERS.any { "\"$it\"" !in described }) return null
        val corners = metadata["bounds"]?.split(',')?.map { it.toDoubleOrNull() ?: return null } ?: return null
        if (corners.size != 4) return null
        val (west, south, east, north) = corners
        if (west !in -180.0..180.0 || east !in west..180.0 || south !in -90.0..90.0 || north !in south..90.0) return null
        return MapBounds(south, west, north, east)
    }

    /**
     * Les rectangles du monde que le fichier couvre, pour y dessiner la terre : lui ne dessine que la mer. [tiles] :
     * colonne et ligne de ses cases au zoom [LAND_ZOOM], lignes comptées depuis le sud comme dans un MBTiles.
     */
    fun landOf(tiles: List<Pair<Int, Int>>): List<MapBounds> {
        val count = 1 shl LAND_ZOOM
        return tiles.filter { (column, row) -> column in 0 until count && row in 0 until count }.distinct()
            .groupBy({ it.second }, { it.first }).flatMap { (row, columns) ->
                val runs = mutableListOf<IntRange>()
                columns.sorted().forEach { column ->
                    val last = runs.lastOrNull()
                    if (last != null && last.last + 1 == column) runs[runs.lastIndex] = last.first..column else runs += column..column
                }
                runs.map { MapRules.tile(LAND_ZOOM, it.first, count - 1 - row, it.count()) }
            }
    }
}
