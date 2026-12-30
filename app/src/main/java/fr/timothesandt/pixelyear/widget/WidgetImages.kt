package fr.timothesandt.pixelyear.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearCalendar
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Une image en deux couches. [colors] porte les couleurs des notes, identiques en clair et en sombre.
 * [mask] est blanche : la mise en page la teinte selon le thème, sans attendre une mise à jour.
 */
class LayeredImage(val colors: Bitmap, val mask: Bitmap)

/**
 * Images des widgets. L'écran d'accueil ne sait pas afficher la police en pixels
 * ni 365 cases : on les dessine. [maxPixels] borne chaque image, car Android refuse
 * un widget trop lourd.
 */
class WidgetImages(context: Context, private val maxPixels: Int) {
    private val density = context.resources.displayMetrics.density
    private val jersey = ResourcesCompat.getFont(context, R.font.jersey10)
    private val onest = ResourcesCompat.getFont(context, R.font.onest)

    /** Un nombre en gros pixels, blanc, recadré au plus près, de [height] dp de haut. */
    fun number(text: String, height: Float): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = jersey
            color = Color.WHITE
            textSize = 100f
        }
        val bounds = Rect()
        // Hauteur des chiffres seuls : la virgule descend plus bas et changerait la taille.
        paint.getTextBounds("0", 0, 1, bounds)
        paint.textSize = 100f * height * density / bounds.height()
        paint.getTextBounds(text, 0, text.length, bounds)
        return createBitmap(max(1, bounds.width()), max(1, bounds.height())).also {
            Canvas(it).drawText(text, -bounds.left.toFloat(), -bounds.top.toFloat(), paint)
        }
    }

    /** Carré de la couleur de [score], avec la note dedans. */
    fun tile(score: Int, side: Float): Bitmap {
        val size = (side * density).roundToInt()
        val background = MoodGradient.colorOf(score)
        val number = number(Score.format(score), side * 0.42f)
        return createBitmap(size, size).also {
            val canvas = Canvas(it)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background }
            val radius = 6 * density
            canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius, radius, paint)
            val ink = Paint().apply {
                colorFilter = PorterDuffColorFilter(
                    MoodGradient.inkOn(background), PorterDuff.Mode.SRC_IN,
                )
            }
            canvas.drawBitmap(number, (size - number.width) / 2f, (size - number.height) / 2f, ink)
        }
    }

    /**
     * Toute l'année, une colonne par semaine, lundi en haut. [width] et [height] en dp.
     * Sur une seule bande, ou sur trois de quatre mois si le widget est assez haut.
     */
    fun year(data: WidgetData, width: Float, height: Float): LayeredImage {
        val year = data.today.year
        val tall = height >= 170
        val blocks = if (tall) YearCalendar.weekBlocks(year) else listOf(YearCalendar.wholeYear(year))
        val columns = blocks.maxOf { it.weeks }
        val blockHeight = height / blocks.size
        // Trop bas pour les repères de mois : la grille garde toute la place.
        val labels = if (blockHeight >= 56) 18f else 0f
        val gap = if (tall) 2f else 1f
        val cellWidth = (width - gap * (columns - 1)) / columns
        val cellHeight = min((blockHeight - labels - gap * 6) / 7, cellWidth * if (tall) 1f else 2.4f)
        val step = cellHeight * 7 + gap * 6 + labels
        // Au-dessus de chaque bande s'il y en a plusieurs, sinon dessous.
        val gridTop = if (tall) labels else 0f
        val labelled = if (tall) (1..12).toList() else listOf(1, 4, 7, 10, 12)
        return layers(width, step * blocks.size) { colors, mask ->
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = onest
                color = Color.WHITE
                textSize = 12f
            }
            blocks.forEachIndexed { index, block ->
                for (date in block.days) {
                    val left = block.weekOf(date) * (cellWidth + gap)
                    val top = index * step + gridTop + (date.dayOfWeek.value - 1) * (cellHeight + gap)
                    val score = data.year.scoreOf(date)
                    when {
                        score != null -> colors.cell(left, top, cellWidth, cellHeight, MoodGradient.colorOf(score))
                        date > data.today -> mask.cell(left, top, cellWidth, cellHeight, FUTURE)
                        else -> mask.outline(left, top, cellWidth, cellHeight)
                    }
                    if (labels > 0 && date.dayOfMonth == 1 && date.monthValue in labelled) {
                        val name = MONTHS[date.monthValue - 1]
                        // À la première semaine qui commence dans le mois.
                        val start = left + if (date.dayOfWeek.value > 1) cellWidth + gap else 0f
                        val baseline = index * step + if (tall) 13f else step - 4f
                        mask.drawText(name, min(start, width - text.measureText(name)), baseline, text)
                    }
                }
            }
        }
    }

    /** Une case par mois : couleur de sa moyenne, ou éteinte. */
    fun months(data: WidgetData, width: Float): LayeredImage = layers(width, 10f) { colors, mask ->
        val gap = 2f
        val cell = (width - gap * 11) / 12
        data.monthAverages.forEachIndexed { index, average ->
            val left = index * (cell + gap)
            when {
                average != null -> colors.cell(left, 0f, cell, 10f, MoodGradient.colorOf(average), 2f)
                YearMonth.of(data.today.year, index + 1) > YearMonth.from(data.today) ->
                    mask.cell(left, 0f, cell, 10f, FUTURE, 2f)
                else -> mask.outline(left, 0f, cell, 10f)
            }
        }
    }

    private fun layers(width: Float, height: Float, draw: (Canvas, Canvas) -> Unit): LayeredImage {
        val scale = min(density, sqrt(maxPixels / (width * height)))
        fun layer() = createBitmap(max(1, (width * scale).toInt()), max(1, (height * scale).toInt()))
        val image = LayeredImage(layer(), layer())
        val canvases = listOf(image.colors, image.mask).map { Canvas(it).apply { scale(scale, scale) } }
        draw(canvases[0], canvases[1])
        return image
    }

    private fun Canvas.cell(left: Float, top: Float, width: Float, height: Float, color: Int, radius: Float = 1f) =
        drawRoundRect(left, top, left + width, top + height, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })

    private fun Canvas.outline(left: Float, top: Float, width: Float, height: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        drawRoundRect(left + 0.5f, top + 0.5f, left + width - 0.5f, top + height - 0.5f, 1f, 1f, paint)
    }

    private companion object {
        /** Blanc à 24 % : teinté, il redonne la couleur « trait » de la charte dans les deux thèmes. */
        const val FUTURE = 0x3DFFFFFF
        val MONTHS = listOf(
            "janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.",
        )
    }
}
