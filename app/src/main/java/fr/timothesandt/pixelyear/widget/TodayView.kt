package fr.timothesandt.pixelyear.widget

import android.content.Context
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.label
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.quick.QuickEntryActivity
import fr.timothesandt.pixelyear.ui.shortDayAndMonth
import kotlin.math.min

/** Ce que le widget « Aujourd'hui » peut montrer dans une taille donnée. */
data class TodayPresentation(
    /** Présentation en 2 × 2. */
    val small: Boolean,
    /** En 2 × 2 seulement : trop bas pour une ligne de date, la note monte à côté de l'étoile. */
    val low: Boolean,
    /** Sous la note. « À noter » se montre toujours, à la place de la note. */
    val showState: Boolean,
    val showCategories: Boolean,
    val reasonLines: Int,
    /** Notes des cases à toucher. Cinq en petit : onze seraient trop étroites. */
    val scores: List<Int>,
) {
    companion object {
        private const val BAR = 48f
        private const val HEADER = 48f

        /** [fontScale] : taille du texte réglée sur le téléphone. */
        fun of(width: Float, height: Float, fontScale: Float): TodayPresentation {
            val small = width < SMALL_WIDTH
            val line = 18f * fontScale
            val free = height - BAR - HEADER
            if (small) {
                val low = free < 40
                return TodayPresentation(
                    small = true,
                    low = low,
                    // Sous la note, qui garde au moins 34 dp.
                    showState = !low && free >= 34 + 12 + line,
                    showCategories = false,
                    reasonLines = 0,
                    scores = listOf(10, 30, 50, 70, 90),
                )
            }
            val categoryRow = maxOf(26f, line)
            return TodayPresentation(
                small = false,
                low = false,
                showState = height - BAR >= 24 + 30 + line,
                showCategories = free >= categoryRow,
                reasonLines = ((free - categoryRow - 12) / line).toInt().coerceIn(0, 4),
                scores = (Score.MIN..Score.MAX step 10).toList(),
            )
        }
    }
}

private val CELLS = listOf(
    R.id.rate_0, R.id.rate_1, R.id.rate_2, R.id.rate_3, R.id.rate_4, R.id.rate_5,
    R.id.rate_6, R.id.rate_7, R.id.rate_8, R.id.rate_9, R.id.rate_10,
)

/** Part de la largeur prise par la note dans widget_today.xml. */
private const val WIDE_LEFT = 0.36f

/** Pastille d'une catégorie et marges autour de son nom, en dp. */
private const val CATEGORY = 42f

/** Place gardée pour « +3 ». */
private const val MORE = 24f

private const val NBSP = '\u00A0'

val TodayView = WidgetView { context, data, size, images ->
    val notes = data.todayNotes
    val shape = TodayPresentation.of(size.width, size.height, context.resources.configuration.fontScale)
    val rated = notes.score != null
    val fit = TextFit(context)
    val layout = when {
        // Un autre identifiant sans note, pour que l'écran d'accueil n'en garde pas les couleurs.
        shape.small -> if (rated) R.layout.widget_today_small else R.layout.widget_today_small_empty
        else -> if (rated) R.layout.widget_today else R.layout.widget_today_empty
    }
    RemoteViews(context.packageName, layout).apply {
        val state = stateText(context, notes)
        showState(context, notes, state, shape, size, fit)
        showScore(notes, shape, size, images)
        showHeader(context, data, shape, size, fit)
        if (!shape.small) showNotes(context, notes, shape, size, fit, images)
        showBar(context, data, shape, size, images)
        setContentDescription(R.id.widget_root, description(context, data, state))
        setOnClickPendingIntent(R.id.widget_root, QuickEntryActivity.pendingIntent(context, data.today))
    }
}

private fun stateText(context: Context, notes: TodayNotes): String {
    val word = notes.score?.let { context.getString(MoodLevel.of(it).label) }
        ?: return context.getString(R.string.widget_today_empty)
    return when {
        notes.fromPeriod -> context.getString(R.string.period_word, word.lowercase())
        notes.estimated -> context.getString(R.string.estimated_word, word.lowercase())
        else -> word
    }
}

private fun RemoteViews.showState(
    context: Context,
    notes: TodayNotes,
    state: String,
    shape: TodayPresentation,
    size: SizeF,
    fit: TextFit,
) {
    val rated = notes.score != null
    setViewVisibility(R.id.today_state, visibleIf(if (rated) shape.showState else !shape.low))
    // Sans la place de dire le mot, « Estimée » suffit : c'est ce qui distingue cette note d'une vraie.
    val short = when {
        notes.fromPeriod -> context.getString(R.string.period_short)
        notes.estimated -> context.getString(R.string.widget_estimated)
        else -> state
    }
    if (shape.small || !rated) {
        setLine(R.id.today_state, fit, if (shape.small) size.width - 26 else size.width * WIDE_LEFT - 24, 14f, state, short)
        return
    }
    // Deux lignes en large : seuls les mots doivent tenir.
    val available = size.width * WIDE_LEFT - 24
    val text = if (fit.wordSize(state, available, 14f) < 14f) short else state
    setTextViewText(R.id.today_state, text)
    setTextViewTextSize(R.id.today_state, TypedValue.COMPLEX_UNIT_SP, fit.wordSize(text, available, 14f))
}

private fun RemoteViews.showScore(notes: TodayNotes, shape: TodayPresentation, size: SizeF, images: WidgetImages) {
    val score = notes.score ?: return
    val color = MoodGradient.colorOf(score)
    val ink = MoodGradient.inkOn(color)
    setViewVisibility(R.id.today_fill, View.VISIBLE)
    setInt(R.id.today_fill, "setColorFilter", color)
    setTextColor(R.id.today_state, ink)
    val number = images.number(Score.format(score), if (shape.small) min(72f, size.width * 0.36f) else min(72f, size.width * 0.18f))
    val target = if (shape.low) R.id.today_number_inline else R.id.today_number
    setImageViewBitmap(target, number)
    setInt(target, "setColorFilter", ink)
    if (shape.small) {
        setTextColor(R.id.today_date, ink)
        setTextColor(R.id.today_undo_text, ink)
        setInt(R.id.today_undo_icon, "setColorFilter", ink)
        setInt(R.id.today_star, "setColorFilter", ink)
    }
}

/** La date et l'étoile. Après une note rapide, « Annuler » prend la place de la date. */
private fun RemoteViews.showHeader(
    context: Context,
    data: WidgetData,
    shape: TodayPresentation,
    size: SizeF,
    fit: TextFit,
) {
    val notes = data.todayNotes
    // Marges et étoile retirées.
    val available = if (shape.small) size.width - 64 else size.width * (1 - WIDE_LEFT) - 66
    val short = data.today.shortDayAndMonth()
    when {
        shape.low -> setLine(R.id.today_date, fit, available, 15f, context.getString(R.string.widget_today_empty))
        shape.small -> setLine(R.id.today_date, fit, available, 15f, short)
        else -> setLine(R.id.today_date, fit, available, 15f, data.today.dayAndMonth(), short)
    }
    val undo = context.getString(R.string.widget_undo)
    setLine(R.id.today_undo_text, fit, available - 24, 15f, undo)
    // Trop étroit même en réduisant : l'icône reste, avec sa description.
    setViewVisibility(R.id.today_undo_text, visibleIf(available - 24 >= 44))
    setViewVisibility(R.id.today_undo, visibleIf(notes.canUndo))
    setOnClickPendingIntent(R.id.today_undo, TodayWidget.undoIntent(context, data.today))
    if (shape.small) {
        setViewVisibility(R.id.today_number_inline, visibleIf(shape.low && notes.score != null && !notes.canUndo))
        setViewVisibility(R.id.today_number, visibleIf(!shape.low))
    }
    setViewVisibility(R.id.today_date, visibleIf(!notes.canUndo && !(shape.low && notes.score != null)))
    // Les étoiles blanches prennent l'encre de la note ; les autres suivent le thème.
    val tinted = shape.small && notes.score != null
    setImageViewResource(
        R.id.today_star,
        when {
            tinted && notes.memorable -> R.drawable.ic_memorable_filled
            tinted -> R.drawable.ic_memorable
            notes.memorable -> R.drawable.ic_widget_star_filled
            else -> R.drawable.ic_widget_star
        },
    )
    setContentDescription(
        R.id.today_star,
        context.getString(if (notes.memorable) R.string.widget_today_unmark else R.string.widget_today_mark),
    )
    setOnClickPendingIntent(R.id.today_star, TodayWidget.toggleIntent(context, data.today))
}

/** Une seule catégorie si les deux premières ne tiennent pas côte à côte. */
private fun fittingCategories(all: List<Pair<String, Int>>, available: Float, fit: TextFit): List<Pair<String, Int>> {
    val two = all.take(2)
    val needed = two.sumOf { (CATEGORY + fit.width(it.first, 13f)).toDouble() } + if (all.size > 2) MORE else 0f
    return if (needed <= available) two else all.take(1)
}

/** Deux catégories au plus, puis « +3 », et le commentaire s'il reste de la place. */
private fun RemoteViews.showNotes(
    context: Context,
    notes: TodayNotes,
    shape: TodayPresentation,
    size: SizeF,
    fit: TextFit,
    images: WidgetImages,
) {
    val available = size.width * (1 - WIDE_LEFT) - 22
    val shown = if (shape.showCategories) fittingCategories(notes.categories, available, fit) else emptyList()
    val slots = listOf(R.id.category_1_tile to R.id.category_1_name, R.id.category_2_tile to R.id.category_2_name)
    setViewVisibility(R.id.today_categories, visibleIf(shown.isNotEmpty()))
    slots.forEachIndexed { index, (tile, name) ->
        val category = shown.getOrNull(index)
        setViewVisibility(tile, visibleIf(category != null))
        setViewVisibility(name, visibleIf(category != null))
        if (category != null) {
            setImageViewBitmap(tile, images.tile(category.second, 26f))
            setTextViewText(name, fit.ellipsize(category.first, available - CATEGORY - MORE, 13f))
        }
    }
    val more = notes.categories.size - shown.size
    setViewVisibility(R.id.category_more, visibleIf(more > 0))
    setTextViewText(R.id.category_more, context.getString(R.string.widget_more_categories, "$more"))
    setTextViewText(R.id.today_reason, notes.reason ?: context.getString(R.string.widget_today_no_reason))
    setViewVisibility(R.id.today_reason, visibleIf(shape.reasonLines > 0))
    setInt(R.id.today_reason, "setMaxLines", maxOf(1, shape.reasonLines))
}

private fun RemoteViews.showBar(
    context: Context,
    data: WidgetData,
    shape: TodayPresentation,
    size: SizeF,
    images: WidgetImages,
) {
    val notes = data.todayNotes
    val bar = images.rateBar(shape.scores, notes.score, notes.estimated || notes.fromPeriod, size.width - 20)
    setImageViewBitmap(R.id.rate_colors, bar.colors)
    setImageViewBitmap(R.id.rate_mask, bar.mask)
    CELLS.forEachIndexed { index, cell ->
        val score = shape.scores.getOrNull(index)
        setViewVisibility(cell, visibleIf(score != null))
        if (score != null) {
            setContentDescription(cell, context.getString(R.string.widget_rate, "${score / 10}"))
            setOnClickPendingIntent(cell, TodayWidget.rateIntent(context, data.today, score))
        }
    }
}

/** Tout est dit ici, même ce que la taille ne permet pas de montrer. */
private fun description(context: Context, data: WidgetData, state: String): String {
    val notes = data.todayNotes
    val categories = notes.categories.joinToString(", ") { (name, score) -> "$name$NBSP${Score.format(score)}" }
        .ifEmpty { context.getString(R.string.widget_today_no_category) }
    return context.getString(
        R.string.widget_today_description,
        data.today.fullLabel(),
        listOfNotNull(notes.score?.let(Score::format), state).joinToString(", "),
        categories,
        notes.reason.orEmpty(),
    )
}
