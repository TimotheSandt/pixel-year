package fr.timothesandt.pixelyear.ui.map

import android.graphics.Bitmap
import android.graphics.PointF
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.PaintSpot
import fr.timothesandt.pixelyear.domain.PaintSpots
import fr.timothesandt.pixelyear.ui.map.MapLibreSurface.toView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.ImageSource
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pose les taches sur la carte, en une image attachée au sol : elle glisse donc avec lui sans le moindre décalage, ce
 * qu'un dessin par-dessus la vue ne ferait pas. Plus large que l'écran, elle n'est refaite qu'au zoom ou au bord. Pendant
 * un zoom, une version plus grossière suit le geste ; la fine vient à l'arrêt.
 *
 * Deux images en alternance : la nouvelle se prépare cachée, puis prend la place de l'autre d'un coup.
 */
class PaintBrush(private val density: Float) {
    private class Wish(val view: MapView, val width: Double, val height: Double, val fine: Boolean)

    /** Ce que la dernière image couvre, en dp du monde à son zoom. */
    private class Painted(val zoom: Double, val fine: Boolean, val groups: IntArray, val left: Double, val top: Double, val right: Double, val bottom: Double)

    private val wishes = Channel<Wish>(Channel.CONFLATED)
    private var painted: Painted? = null
    private var turn = 0

    private fun wish(map: MapLibreMap, fine: Boolean): Wish? =
        map.cameraPosition.toView()?.let { Wish(it, (map.width / density).toDouble(), (map.height / density).toDouble(), fine) }

    fun onMove(map: MapLibreMap) {
        val wish = wish(map, fine = false) ?: return
        val last = painted ?: return
        if (abs(last.zoom - wish.view.zoom) > SAME_ZOOM || isNearEdge(wish, last)) wishes.trySend(if (abs(last.zoom - wish.view.zoom) > SAME_ZOOM) wish else Wish(wish.view, wish.width, wish.height, last.fine))
    }

    fun onRest(map: MapLibreMap) {
        val wish = wish(map, fine = true) ?: return
        val last = painted ?: return
        if (!last.fine || last.zoom != wish.view.zoom || isNearEdge(wish, last)) wishes.trySend(wish)
    }

    private fun isNearEdge(wish: Wish, last: Painted): Boolean {
        val (left, top) = MapRules.corner(wish.view, wish.width, wish.height)
        val world = MapRules.worldSize(wish.view.zoom)
        // Le monde entier tient dans l'image : rien à refaire.
        val wide = last.right - last.left >= world - 1
        return !wide && (left < last.left + NEAR || left + wish.width > last.right - NEAR) ||
            top < last.top + NEAR && last.top > 1 || top + wish.height > last.bottom - NEAR && last.bottom < world - 1
    }

    /** Peint [spots] maintenant, puis chaque fois que la carte le demande. Ne finit pas : annulé avec l'écran ou par d'autres taches. */
    suspend fun paintAll(map: MapLibreMap, style: Style, spots: List<MapSpot>) {
        painted = null
        wish(map, fine = true)?.let { wishes.trySend(it) }
        for (wish in wishes) {
            val (image, area) = withContext(Dispatchers.Default) { paint(wish, spots) }
            if (!style.isFullyLoaded) return
            show(style, image, area)
        }
    }

    private fun paint(wish: Wish, spots: List<MapSpot>): Pair<Bitmap, Painted> {
        val scale = if (wish.fine) density / SCREEN_PIXELS else COARSE
        val world = MapRules.worldSize(wish.view.zoom)
        val (screenLeft, screenTop) = MapRules.corner(wish.view, wish.width, wish.height)
        val wide = min(wish.width + 2 * MARGIN, world)
        // Aligné sur les pixels de l'image, pour que le grain reste au même endroit du sol.
        val left = floor((screenLeft + (wish.width - wide) / 2) * scale) / scale
        val top = floor(max(0.0, screenTop - MARGIN) * scale) / scale
        val bottom = min(world, screenTop + wish.height + MARGIN)
        val (width, height) = max(1, (wide * scale).toInt()) to max(1, ((bottom - top) * scale).toInt())
        val groups = PaintSpots.groups(spots.map { it.place to it.days }, wish.view.zoom)
        val here = spots.mapIndexedNotNull { i, spot ->
            val (x, y) = MapRules.onScreen(wish.view, spot.place, wish.width, wish.height)
            val (right, down) = x + screenLeft - left to y + screenTop - top
            val radius = PaintSpots.radiusAt(spot.usual, wish.view.zoom)
            val far = radius * PaintSpots.REACH
            if (right < -far || down < -far || right > wide + far || down > bottom - top + far) null
            else PaintSpot(right, down, spot.usual, radius, spot.score, spot.key.hashCode() or 1, PaintSpots.weight(spot.days), groups[i])
        }
        val pixels = PaintSpots.paint(here, width, height, scale, PaintSpots.gapAt(wish.view.zoom), (left * scale).toInt(), (top * scale).toInt())
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888) to
            Painted(wish.view.zoom, wish.fine, groups, left, top, left + width / scale, top + height / scale)
    }

    private fun show(style: Style, image: Bitmap, area: Painted) {
        val world = MapRules.worldSize(area.zoom)
        fun at(right: Double, down: Double) = LatLng(MapRules.placeOn(area.zoom, right, down).latitude, right / world * 360 - 180)
        val corners = LatLngQuad(at(area.left, area.top), at(area.right, area.top), at(area.right, area.bottom), at(area.left, area.bottom))
        val next = 1 - turn
        val source = style.getSourceAs<ImageSource>("$PAINT$next")
        if (source == null) {
            style.addSource(ImageSource("$PAINT$next", corners, image))
            val layer = RasterLayer("$PAINT$next", "$PAINT$next").withProperties(PropertyFactory.rasterFadeDuration(0f))
            // La seconde toujours au-dessus de la première.
            val other = style.getLayer("${PAINT}1")
            style.addLayerBelow(layer, if (next == 0 && other != null) "${PAINT}1" else FIRST_TEXT)
        } else {
            source.setCoordinates(corners)
            source.setImage(image)
        }
        // Des taches qui se séparent ou se fondent : celle du dessus apparaît ou s'efface, l'autre reste pleine dessous.
        val fade = if (painted?.groups?.contentEquals(area.groups) == false) FADE else 0L
        show(style, next, 1f, if (next == 1) TransitionOptions(fade, 0) else TransitionOptions(0, 0))
        show(style, turn, 0f, if (turn == 1) TransitionOptions(fade, 0) else TransitionOptions(0, fade))
        turn = next
        painted = area
    }

    private fun show(style: Style, image: Int, opacity: Float, transition: TransitionOptions) {
        val layer = style.getLayer("$PAINT$image") as? RasterLayer ?: return
        layer.rasterOpacityTransition = transition
        layer.setProperties(PropertyFactory.rasterOpacity(opacity))
    }

    /** La tache sous le doigt, à [point] en pixels de l'écran. */
    fun touched(map: MapLibreMap, spots: List<MapSpot>, point: PointF): String? {
        val wish = wish(map, fine = false) ?: return null
        val drawn = spots.map { spot -> MapRules.onScreen(wish.view, spot.place, wish.width, wish.height).let { (x, y) -> PaintSpot(x, y, spot.usual, PaintSpots.radiusAt(spot.usual, wish.view.zoom), spot.score, 1) } }
        return PaintSpots.touched(drawn, (point.x / density).toDouble(), (point.y / density).toDouble())?.let { spots[it].key }
    }

    private companion object {
        const val PAINT = "paint"

        /** À l'arrêt, un pixel de l'image pour autant de l'écran : en dessous du visible, une fois lissé. */
        const val SCREEN_PIXELS = 1.5

        /** Pendant un zoom, pixels de l'image par dp. */
        const val COARSE = 0.75

        /** Peint autour de l'écran, en dp, et ce qu'il doit en rester avant d'en refaire. */
        const val MARGIN = 110.0
        const val NEAR = 40.0

        /** Pendant un geste, l'image posée au sol suffit tant que le zoom change de moins que cela. */
        const val SAME_ZOOM = 0.3

        /** Le temps qu'un groupe met à se séparer ou à se fondre, en millisecondes. */
        const val FADE = 180L
    }
}
