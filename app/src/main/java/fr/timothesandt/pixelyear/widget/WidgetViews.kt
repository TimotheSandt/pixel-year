package fr.timothesandt.pixelyear.widget

import android.content.Context
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.components.label
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.quick.QuickEntryActivity
import kotlin.math.min
import kotlin.math.roundToInt

/** Dessine un widget pour une taille donnée, en dp. */
fun interface WidgetView {
    fun build(context: Context, data: WidgetData, size: SizeF, images: WidgetImages): RemoteViews
}

val YearView = WidgetView { context, data, size, images ->
    val year = "${data.today.year}"
    val left = context.resources.getQuantityString(R.plurals.year_days_left, data.daysLeft, data.daysLeft)
    val rated = context.resources.getQuantityString(R.plurals.year_rated, data.year.ratedCount, data.year.ratedCount)
    // Marges et en-tête de widget_year.xml : 12 + 32 + 8 + 12.
    val grid = images.year(data, size.width - 32, (size.height - 64).coerceAtLeast(20f))
    RemoteViews(context.packageName, R.layout.widget_year).apply {
        // Étroit : des nombres plus petits, pour que l'en-tête tienne sur une ligne.
        val numbers = if (size.width < 300) 20f else 28f
        setImageViewBitmap(R.id.year_number, images.number(year, numbers))
        showDaysLeft(context, data, images, numbers)
        setImageViewBitmap(R.id.grid_colors, grid.colors)
        setImageViewBitmap(R.id.grid_mask, grid.mask)
        setContentDescription(R.id.widget_root, context.getString(R.string.widget_year_description, year, left, rated))
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }
}

val DaysLeftView = WidgetView { context, data, size, images ->
    val months = images.months(data, size.width - 32)
    RemoteViews(context.packageName, R.layout.widget_days_left).apply {
        setImageViewBitmap(R.id.months_colors, months.colors)
        setImageViewBitmap(R.id.months_mask, months.mask)
        showDaysLeft(context, data, images, (size.height - 80).coerceIn(28f, 90f))
        if (size.width < 140) setTextViewTextSize(R.id.days_label, TypedValue.COMPLEX_UNIT_SP, 12f)
        setContentDescription(
            R.id.widget_root,
            context.resources.getQuantityString(R.plurals.year_days_left, data.daysLeft, data.daysLeft),
        )
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }
}

val SummaryView = WidgetView { context, data, size, images ->
    val views = RemoteViews(context.packageName, R.layout.widget_summary)
    val year = "${data.today.year}"
    val stats = data.year.stats
    views.setViewVisibility(R.id.average_block, visibleIf(stats != null))
    views.setViewVisibility(R.id.details, visibleIf(stats != null))
    views.setViewVisibility(R.id.empty, visibleIf(stats == null))
    if (stats == null) {
        val empty = context.getString(R.string.widget_no_rating, year)
        views.setTextViewText(R.id.empty, empty)
        views.setContentDescription(R.id.widget_root, empty)
        views.setOnClickPendingIntent(R.id.widget_root, Destination.Today.pendingIntent(context))
        return@WidgetView views
    }
    val average = stats.average.roundToInt()
    val color = MoodGradient.colorOf(average)
    val ink = MoodGradient.inkOn(color)
    val count = context.resources.getQuantityString(R.plurals.widget_memorable_days, data.memorableCount, data.memorableCount)
    val highest = stats.highest.dateLabel(context)
    val lowest = stats.lowest.dateLabel(context)
    views.apply {
        setInt(R.id.average_fill, "setColorFilter", color)
        setTextViewText(R.id.average_label, context.getString(R.string.widget_average, year))
        setTextColor(R.id.average_label, ink)
        setImageViewBitmap(R.id.average_number, images.number(Score.format(average), min(72f, size.width * 0.2f)))
        setInt(R.id.average_number, "setColorFilter", ink)
        setImageViewBitmap(R.id.highest_tile, images.tile(stats.highest.score, 40f))
        setTextViewText(R.id.highest_label, context.getString(R.string.widget_highest))
        setTextViewText(R.id.highest_date, highest)
        setImageViewBitmap(R.id.lowest_tile, images.tile(stats.lowest.score, 40f))
        setTextViewText(R.id.lowest_label, context.getString(R.string.widget_lowest))
        setTextViewText(R.id.lowest_date, lowest)
        setTextViewText(R.id.memorable_count, count)
        setViewVisibility(R.id.memorable_row, visibleIf(size.height >= 130))
        setContentDescription(
            R.id.widget_root,
            context.getString(
                R.string.widget_summary_description,
                year,
                Score.format(average),
                Score.format(stats.highest.score),
                highest,
                Score.format(stats.lowest.score),
                lowest,
                count,
            ),
        )
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }
}

val MemorableView = WidgetView { context, data, size, images ->
    val views = RemoteViews(context.packageName, R.layout.widget_memorable)
    val memorable = data.lastMemorable
    if (memorable == null) {
        val empty = context.getString(R.string.widget_no_memorable)
        views.setTextViewText(R.id.memorable_reason, empty)
        views.setViewVisibility(R.id.memorable_star, View.GONE)
        views.setContentDescription(R.id.widget_root, empty)
        views.setOnClickPendingIntent(R.id.widget_root, Destination.Memorable.pendingIntent(context))
        return@WidgetView views
    }
    val day = memorable.day
    val score = day.score
    val date = if (day.date.year == data.today.year) day.date.dayAndMonth() else "${day.date.dayAndMonth()} ${day.date.year}"
    val scoreText = score?.let(Score::format) ?: context.getString(R.string.day_not_rated)
    views.setTextViewText(R.id.memorable_date, date)
    views.setTextViewText(R.id.memorable_reason, day.reason ?: if (score == null) scoreText else "")
    if (score != null) {
        val color = MoodGradient.colorOf(score)
        val ink = MoodGradient.inkOn(color)
        views.setViewVisibility(R.id.memorable_fill, View.VISIBLE)
        // Trop bas pour tout montrer : la note passe avant la raison.
        views.setViewVisibility(R.id.memorable_reason, visibleIf(size.height >= 140))
        views.setInt(R.id.memorable_fill, "setColorFilter", color)
        views.setImageViewBitmap(R.id.memorable_number, images.number(scoreText, (size.height - if (size.height >= 140) 100 else 70).coerceIn(28f, 80f)))
        views.setInt(R.id.memorable_number, "setColorFilter", ink)
        views.setTextColor(R.id.memorable_date, ink)
        views.setTextColor(R.id.memorable_reason, ink)
        views.setInt(R.id.memorable_star, "setColorFilter", ink)
    } else {
        // Sans note, le fond suit le thème : l'étoile aussi doit rester visible dans les deux.
        views.setImageViewResource(R.id.memorable_star, R.drawable.ic_widget_star)
    }
    views.setContentDescription(
        R.id.widget_root,
        context.getString(R.string.widget_memorable_description, date, scoreText, day.reason.orEmpty()),
    )
    val open = if (score == null) Destination.Rate(day.date) else Destination.Read(day.date)
    views.setOnClickPendingIntent(R.id.widget_root, open.pendingIntent(context))
    views
}

val TodayView = WidgetView { context, data, size, images ->
    val notes = data.todayNotes
    val date = data.today.fullLabel()
    val word = notes.score?.let { context.getString(MoodLevel.of(it).label) }
    val state = when {
        word == null -> context.getString(R.string.widget_today_empty)
        notes.estimated -> context.getString(R.string.estimated_word, word.lowercase())
        else -> word
    }
    val categories = notes.categories.joinToString(" · ") { (name, score) ->
        // Espaces insécables : une note ne doit pas passer à la ligne sans sa catégorie.
        "${name.replace(' ', NBSP)}$NBSP${Score.format(score)}"
    }
        .ifEmpty { context.getString(R.string.widget_today_no_category) }
    RemoteViews(context.packageName, R.layout.widget_today).apply {
        setTextViewText(R.id.today_state, state)
        // Le jour de la semaine ne tient que dans un widget large.
        setTextViewText(R.id.today_date, if (size.width >= 400) date else data.today.dayAndMonth())
        setTextViewText(R.id.today_categories, categories)
        setTextViewText(R.id.today_reason, notes.reason ?: context.getString(R.string.widget_today_no_reason))
        // Trop bas pour tout montrer : les catégories passent avant le commentaire.
        setViewVisibility(R.id.today_reason, visibleIf(size.height >= 116))
        val lines = if (size.height >= 150) 3 else 2
        setInt(R.id.today_categories, "setMaxLines", if (size.height >= 116) lines else 1)
        setInt(R.id.today_reason, "setMaxLines", lines - 1)
        if (notes.score != null) {
            val color = MoodGradient.colorOf(notes.score)
            val ink = MoodGradient.inkOn(color)
            setViewVisibility(R.id.today_fill, View.VISIBLE)
            setInt(R.id.today_fill, "setColorFilter", color)
            setTextColor(R.id.today_state, ink)
            setImageViewBitmap(
                R.id.today_number,
                images.number(Score.format(notes.score), min(72f, size.width * 0.2f)),
            )
            setInt(R.id.today_number, "setColorFilter", ink)
        }
        setImageViewResource(
            R.id.today_star,
            if (notes.memorable) R.drawable.ic_widget_star_filled else R.drawable.ic_widget_star,
        )
        setContentDescription(
            R.id.today_star,
            context.getString(if (notes.memorable) R.string.widget_today_unmark else R.string.widget_today_mark),
        )
        setOnClickPendingIntent(R.id.today_star, TodayWidget.toggleIntent(context, data.today))
        setContentDescription(
            R.id.widget_root,
            context.getString(
                R.string.widget_today_description,
                date,
                listOfNotNull(notes.score?.let(Score::format), state).joinToString(", "),
                categories,
                notes.reason.orEmpty(),
            ),
        )
        setOnClickPendingIntent(R.id.widget_root, QuickEntryActivity.pendingIntent(context, data.today))
    }
}

private const val NBSP = '\u00A0'

private fun RemoteViews.showDaysLeft(context: Context, data: WidgetData, images: WidgetImages, height: Float) {
    setImageViewBitmap(R.id.days_number, images.number("${data.daysLeft}", height))
    setTextViewText(R.id.days_label, context.resources.getQuantityText(R.plurals.widget_days_left, data.daysLeft))
}

/** « 18 juillet », ou « 18 juillet, +1 » si la note a été atteinte deux fois. La date est la plus récente. */
private fun Extreme.dateLabel(context: Context): String {
    val last = dates.last().dayAndMonth()
    return if (dates.size == 1) last else context.getString(R.string.widget_more_dates, last, "${dates.size - 1}")
}

private fun visibleIf(condition: Boolean) = if (condition) View.VISIBLE else View.GONE
