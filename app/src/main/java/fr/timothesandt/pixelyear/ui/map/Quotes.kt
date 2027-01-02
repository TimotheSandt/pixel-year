package fr.timothesandt.pixelyear.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.MapContent
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.PaintSpots
import fr.timothesandt.pixelyear.domain.PlaceGroup
import fr.timothesandt.pixelyear.domain.PlacedQuote
import fr.timothesandt.pixelyear.domain.QuoteLayout
import fr.timothesandt.pixelyear.domain.QuoteToPlace
import fr.timothesandt.pixelyear.domain.ScreenBox
import fr.timothesandt.pixelyear.domain.ScreenOffset
import fr.timothesandt.pixelyear.domain.ScreenPoint
import fr.timothesandt.pixelyear.domain.Zone
import fr.timothesandt.pixelyear.domain.ZoneEntry
import fr.timothesandt.pixelyear.domain.ZoneKind
import fr.timothesandt.pixelyear.ui.theme.Onest
import fr.timothesandt.pixelyear.ui.theme.PixelYearColors
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.hypot

// Le dessin d'une étiquette et de sa pointe : tout se règle ici.
private val QUOTE_TEXT = TextStyle(fontFamily = Onest, fontSize = 12.5.sp, lineHeight = 16.sp)
private val QUOTE_FOOT = TextStyle(fontFamily = Onest, fontSize = 11.sp, lineHeight = 14.sp)
private val QUOTE_WIDTH = 168.dp
private val QUOTE_PADDING = 8.dp
private val QUOTE_CORNER = 8.dp
private val POINTER_BASE = 13.dp
private val ANCHOR = 5.dp
private const val LINES_FAR = 2
private const val LINES_NEAR = 4
private const val NEAR_ZOOM = 10.0
private const val STAR = "★"

/** Combien d'étiquettes essayer pour en trouver quelques-unes qui tiennent. */
private const val TRIED = 12
private const val EDGE = 6.0

/** Les deux boutons de la carte, et leur marge. */
private const val BUTTONS_WIDTH = 68.0
private const val BUTTONS_HEIGHT = 126.0

/**
 * Les mots de la personne à poser sur la carte, tels quels : ce qui est mémorable d'abord, puis le plus récent. Recalculé
 * quand la carte s'arrête. La carte elle-même les dessine, pour qu'ils suivent leur endroit pendant un mouvement.
 */
@Composable
internal fun quotes(zone: Zone?, all: List<PlaceGroup>, content: MapContent, view: MapView, width: Double, height: Double, hidden: Double, today: LocalDate): Quotes {
    val density = LocalDensity.current
    val colors = PixelYearTheme.colors
    val measurer = rememberTextMeasurer(TRIED * 4)
    val lines = if (view.zoom < NEAR_ZOOM) LINES_FAR else LINES_NEAR
    val groups = remember(all) { all.flatMap { group -> group.traces.map { it.place to group } }.toMap() }
    val told = remember(zone) { zone?.entries.orEmpty().filter { it.kind != ZoneKind.MEDIA && !it.text.isNullOrBlank() }.sortedByDescending { it.memorable }.take(TRIED) }
    val feet = told.associate { it.key to foot(it, content, today) }
    // Les mêmes images tant que les mots, leur taille et les couleurs ne changent pas.
    val labels = remember(density, colors, lines, content) { HashMap<String, Drawn>() }
    val pointers = remember(density, colors) { HashMap<PlacedShape, MapImage>() }
    val before = remember { HashMap<String, ScreenOffset>() }
    return remember(told, groups, view, width, height, hidden, lines, colors, density) {
        val inside = MapRules.bounds(view, width, height, hidden)
        fun at(group: PlaceGroup) = MapRules.onScreen(view, group.place, width, height).let { (x, y) -> ScreenPoint(x, y) }
        fun radius(group: PlaceGroup) = PaintSpots.radiusAt(PaintSpots.radius(group.days.size, group.memorable), view.zoom)
        // La zone peut encore être celle d'avant : ce qui en est sorti n'a plus d'étiquette.
        val groupOf = told.mapNotNull { entry -> entry.places.firstOrNull { it in inside }?.let(groups::get)?.let { entry.key to it } }.toMap()
        val asked = told.mapNotNull { entry ->
            val group = groupOf[entry.key] ?: return@mapNotNull null
            val label = labels.getOrPut(entry.key) { drawLabel(entry.text.orEmpty().trim(), feet.getValue(entry.key), lines, measurer, density, colors) }
            QuoteToPlace(entry.key, at(group), radius(group), label.width, label.height)
        }
        val spots = all.map { group -> at(group).let { ScreenBox(it.x, it.y, it.x, it.y).grown(radius(group)) } }.filter { it.right > 0 && it.left < width && it.bottom > 0 && it.top < height }
        val bottom = height - hidden
        val buttons = ScreenBox(width - BUTTONS_WIDTH, bottom - BUTTONS_HEIGHT, width, bottom)
        val placed = QuoteLayout.place(asked, ScreenBox(EDGE, EDGE, width - EDGE, bottom - EDGE), listOf(buttons), spots, before)
        before.clear()
        // Un autre zoom en demande d'autres : celles d'avant ne resserviront sans doute pas.
        pointers.keys.retainAll(placed.map { PlacedShape(it.offset, labels.getValue(it.key).width, labels.getValue(it.key).height) }.toSet())
        Quotes(placed, placed.map { quote ->
            before[quote.key] = quote.offset
            val label = labels.getValue(quote.key)
            val shape = PlacedShape(quote.offset, label.width, label.height)
            MapQuote(
                key = quote.key,
                place = groupOf.getValue(quote.key).place,
                label = MapImage(label.image, quote.offset.right + label.width / 2, quote.offset.down + label.height / 2),
                pointer = pointers.getOrPut(shape) { drawPointer(quote, density, colors) },
            )
        })
    }
}

/** Les étiquettes dessinées, et où elles sont à l'écran. */
internal class Quotes(val placed: List<PlacedQuote> = emptyList(), val drawn: List<MapQuote> = emptyList())

/** « ★ 16 septembre », « moment, 16 septembre, 12 h 30 ». */
@Composable
private fun foot(entry: ZoneEntry, content: MapContent, today: LocalDate): String = listOfNotNull(
    if (entry.memorable) STAR else null,
    if (entry.kind == ZoneKind.MOMENT) stringResource(R.string.quote_moment) + "," else null,
    title(entry, content, today),
).joinToString(" ")

private data class PlacedShape(val offset: ScreenOffset, val width: Double, val height: Double)

/** Tailles en dp. */
private class Drawn(val image: ImageBitmap, val width: Double, val height: Double)

private fun Density.image(width: Float, height: Float, draw: DrawScope.() -> Unit): Drawn {
    val size = Size(ceil(width), ceil(height))
    val image = createBitmap(size.width.toInt(), size.height.toInt()).asImageBitmap()
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(image), size, draw)
    return Drawn(image, size.width / density.toDouble(), size.height / density.toDouble())
}

private fun drawLabel(text: String, foot: String, lines: Int, measurer: TextMeasurer, density: Density, colors: PixelYearColors): Drawn = with(density) {
    // Un texte agrandi élargit un peu l'étiquette, sans la laisser prendre tout l'écran.
    val widest = Constraints(maxWidth = (QUOTE_WIDTH * fontScale.coerceIn(1f, 1.4f)).roundToPx())
    val words = measurer.measure(text, QUOTE_TEXT.copy(color = colors.text), TextOverflow.Ellipsis, maxLines = lines, constraints = widest)
    val date = measurer.measure(foot, QUOTE_FOOT.copy(color = colors.mutedText), TextOverflow.Ellipsis, maxLines = 2, constraints = widest)
    val padding = QUOTE_PADDING.toPx()
    image(maxOf(words.size.width, date.size.width) + 2 * padding, words.size.height + date.size.height + 1.5f * padding) {
        val corner = CornerRadius(QUOTE_CORNER.toPx())
        drawRoundRect(colors.background, cornerRadius = corner)
        drawText(words, topLeft = Offset(padding, padding * 0.75f))
        drawText(date, topLeft = Offset(padding, padding * 0.75f + words.size.height))
    }
}

/** Une pointe pleine du bord de l'étiquette jusqu'à l'endroit exact, que la carte marque d'un petit point cerclé. */
private fun drawPointer(quote: PlacedQuote, density: Density, colors: PixelYearColors): MapImage = with(density) {
    val (right, down) = (quote.from.x - quote.at.x).dp.toPx() to (quote.from.y - quote.at.y).dp.toPx()
    val long = hypot(right, down).coerceAtLeast(1f)
    // La base rentre un peu sous l'étiquette, sans jamais dépasser de son coin arrondi.
    val inner = quote.box.grown(-(QUOTE_CORNER.value + POINTER_BASE.value / 2).toDouble().coerceAtMost(minOf(quote.box.right - quote.box.left, quote.box.bottom - quote.box.top) / 2))
    val base = inner.nearest(quote.at).let { Offset((it.x - quote.at.x).dp.toPx(), (it.y - quote.at.y).dp.toPx()) }
    val half = POINTER_BASE.toPx() / 2
    val across = Offset(-down / long * half, right / long * half)
    val corners = listOf(base + across, base - across, Offset.Zero)
    // De quoi tenir le point d'accroche, que la carte dessine par-dessus tout.
    val room = ANCHOR.toPx()
    val (left, top) = minOf(-room, corners.minOf { it.x }) to minOf(-room, corners.minOf { it.y })
    val (end, bottom) = maxOf(room, corners.maxOf { it.x }) to maxOf(room, corners.maxOf { it.y })
    val origin = Offset(-left, -top)
    val drawn = image(end - left, bottom - top) {
        val path = Path().apply {
            (corners[0] + origin).let { moveTo(it.x, it.y) }
            corners.drop(1).forEach { corner -> (corner + origin).let { lineTo(it.x, it.y) } }
            close()
        }
        drawPath(path, colors.background)
    }
    MapImage(drawn.image, left / density.density + drawn.width / 2, top / density.density + drawn.height / 2)
}
