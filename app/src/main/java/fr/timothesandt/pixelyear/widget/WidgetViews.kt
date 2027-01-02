package fr.timothesandt.pixelyear.widget

import android.content.Context
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.DaySummary
import fr.timothesandt.pixelyear.data.MemorableDay
import fr.timothesandt.pixelyear.data.MemorableMoment
import fr.timothesandt.pixelyear.data.MemorablePeriod
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.domain.Extreme
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.numericDayAndMonth
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.shortDayAndMonth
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
    // Trop bas, 31 lignes ne se distingueraient plus : on garde les semaines.
    val small = size.width < SMALL_WIDTH && size.height >= 130
    // Marges et en-tête de widget_year.xml : 12 + 32 + 8 + 12 ; de widget_year_small.xml : 12 + 16 + 6 + 12.
    val grid =
        if (small) images.yearByMonth(data, size.width - 24, (size.height - 46).coerceAtLeast(60f))
        else images.year(data, size.width - 32, (size.height - 64).coerceAtLeast(20f))
    RemoteViews(context.packageName, if (small) R.layout.widget_year_small else R.layout.widget_year).apply {
        // Étroit : des nombres plus petits, pour que l'en-tête tienne sur une ligne.
        val numbers = if (small) 13f else if (size.width < 300) 20f else 28f
        setImageViewBitmap(R.id.year_number, images.number(year, numbers))
        if (small) setImageViewBitmap(R.id.days_number, images.number("J-${data.daysLeft}", numbers))
        else showDaysLeft(context, data, images, numbers)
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
        val label = context.resources.getQuantityString(R.plurals.widget_days_left, data.daysLeft)
        setLine(R.id.days_label, TextFit(context), size.width - 32, 15f, label)
        setContentDescription(
            R.id.widget_root,
            context.resources.getQuantityString(R.plurals.year_days_left, data.daysLeft, data.daysLeft),
        )
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }
}

val SummaryView = WidgetView { context, data, size, images ->
    val year = "${data.today.year}"
    val stats = data.year.stats
    if (stats != null && size.width < SMALL_WIDTH) return@WidgetView smallSummary(context, data, stats, size, images)
    val views = RemoteViews(context.packageName, R.layout.widget_summary)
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
        setContentDescription(R.id.widget_root, summaryDescription(context, data, stats))
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }
}

val MemorableView = WidgetView { context, data, size, images ->
    val memorable = data.lastMemorable
    val colored = memorable?.score != null
    // Un autre identifiant sans note, pour que l'écran d'accueil n'en garde pas les couleurs.
    val views = RemoteViews(context.packageName, if (colored) R.layout.widget_memorable else R.layout.widget_memorable_empty)
    if (memorable == null) {
        val empty = context.getString(R.string.widget_no_memorable)
        views.setTextViewText(R.id.memorable_reason, empty)
        views.setViewVisibility(R.id.memorable_star, View.GONE)
        views.setContentDescription(R.id.widget_root, empty)
        views.setOnClickPendingIntent(R.id.widget_root, Destination.Memorable.pendingIntent(context))
        return@WidgetView views
    }
    val score = memorable.score
    val label = when (memorable) {
        is MemorableDay -> dayLabel(context, memorable.day, data.today.year)
        is MemorableMoment -> momentLabel(context, memorable.record, data.today.year)
        is MemorablePeriod -> periodLabel(context, memorable.record, data.today.year)
    }
    val scoreText = score?.let(Score::format) ?: label.noScore
    // Marges et étoile retirées.
    views.setLine(R.id.memorable_date, TextFit(context), size.width - 56, 15f, *label.dates)
    views.setTextViewText(R.id.memorable_reason, label.reason ?: if (score == null) scoreText else "")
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
        context.getString(label.description, label.dates.first(), scoreText, label.reason.orEmpty()),
    )
    views.setOnClickPendingIntent(R.id.widget_root, label.open.pendingIntent(context))
    views
}

/** Ce qui change entre une journée et une période dans ce widget. [dates] : de la plus longue écriture à la plus courte. */
private class MemorableLabel(
    val dates: Array<String>,
    val reason: String?,
    val noScore: String,
    @param:StringRes val description: Int,
    val open: Destination,
)

private fun dayLabel(context: Context, day: DaySummary, currentYear: Int): MemorableLabel {
    val year = if (day.date.year == currentYear) "" else " ${day.date.year}"
    return MemorableLabel(
        dates = arrayOf(
            "${day.date.dayAndMonth()}$year",
            "${day.date.shortDayAndMonth()}$year",
            "${day.date.numericDayAndMonth()}${year.replace(' ', '/')}",
        ),
        reason = day.reason,
        noScore = context.getString(R.string.day_not_rated),
        description = R.string.widget_memorable_description,
        open = if (day.score == null) Destination.Rate(day.date) else Destination.Read(day.date),
    )
}

private fun momentLabel(context: Context, record: MomentRecord, currentYear: Int): MemorableLabel {
    val moment = record.moment
    val year = if (moment.date.year == currentYear) "" else " ${moment.date.year}"
    return MemorableLabel(
        dates = arrayOf(
            context.getString(R.string.memorable_moment_of, moment.time.label(), "${moment.date.dayAndMonth()}$year"),
            "${moment.date.shortDayAndMonth()}$year, ${moment.time.label()}",
            "${moment.date.numericDayAndMonth()} ${moment.time.label()}",
        ),
        reason = moment.reason,
        noScore = context.getString(R.string.day_not_rated),
        description = R.string.widget_memorable_description,
        open = Destination.Read(moment.date),
    )
}

private fun periodLabel(context: Context, record: PeriodRecord, currentYear: Int): MemorableLabel {
    val period = record.period
    val year = if (period.end.year == currentYear) "" else "/${period.end.year}"
    return MemorableLabel(
        dates = arrayOf(
            rangeLabel(period.start, period.end, currentYear),
            "${period.start.numericDayAndMonth()} – ${period.end.numericDayAndMonth()}$year",
        ),
        reason = period.text,
        noScore = context.getString(R.string.period_without_score),
        description = R.string.widget_memorable_period_description,
        open = Destination.Period(period.id),
    )
}

/** En dessous de cette largeur, en dp, un widget prend sa présentation en 2 × 2. */
const val SMALL_WIDTH = 220f

/** La moyenne en grand et, s'il y a la place, les deux extrêmes avec leur date courte. */
private fun smallSummary(context: Context, data: WidgetData, stats: YearStats, size: SizeF, images: WidgetImages) =
    RemoteViews(context.packageName, R.layout.widget_summary_small).apply {
        val average = stats.average.roundToInt()
        val color = MoodGradient.colorOf(average)
        val ink = MoodGradient.inkOn(color)
        val details = size.height >= 140
        val fit = TextFit(context)
        fun showDate(@IdRes id: Int, extreme: Extreme) = extreme.dates.last().let {
            val available = (size.width - 16) / 2 - 31
            if (available < 26) setTextViewText(id, "")
            else setLine(id, fit, available, 12f, it.shortDayAndMonth(), it.numericDayAndMonth(), bold = false)
        }
        val number = (size.height - (if (details) 44 else 0) - 56).coerceIn(24f, min(80f, size.width * 0.42f))
        setImageViewResource(R.id.average_fill, if (details) R.drawable.widget_fill_top else R.drawable.widget_fill)
        setInt(R.id.average_fill, "setColorFilter", color)
        val year = context.getString(R.string.widget_average, "${data.today.year}")
        setLine(R.id.average_label, fit, size.width - 28, 14f, year, context.getString(R.string.widget_average_short))
        setTextColor(R.id.average_label, ink)
        setImageViewBitmap(R.id.average_number, images.number(Score.format(average), number))
        setInt(R.id.average_number, "setColorFilter", ink)
        setViewVisibility(R.id.details, visibleIf(details))
        setImageViewBitmap(R.id.highest_tile, images.tile(stats.highest.score, 26f))
        showDate(R.id.highest_date, stats.highest)
        setImageViewBitmap(R.id.lowest_tile, images.tile(stats.lowest.score, 26f))
        showDate(R.id.lowest_date, stats.lowest)
        setContentDescription(R.id.widget_root, summaryDescription(context, data, stats))
        setOnClickPendingIntent(R.id.widget_root, Destination.Year.pendingIntent(context))
    }

private fun summaryDescription(context: Context, data: WidgetData, stats: YearStats): String = context.getString(
    R.string.widget_summary_description,
    "${data.today.year}",
    Score.format(stats.average.roundToInt()),
    Score.format(stats.highest.score),
    stats.highest.dateLabel(context),
    Score.format(stats.lowest.score),
    stats.lowest.dateLabel(context),
    context.resources.getQuantityString(R.plurals.widget_memorable_days, data.memorableCount, data.memorableCount),
)

private fun RemoteViews.showDaysLeft(context: Context, data: WidgetData, images: WidgetImages, height: Float) {
    setImageViewBitmap(R.id.days_number, images.number("${data.daysLeft}", height))
    setTextViewText(R.id.days_label, context.resources.getQuantityText(R.plurals.widget_days_left, data.daysLeft))
}

/** « 18 juillet », ou « 18 juillet, +1 » si la note a été atteinte deux fois. La date est la plus récente. */
private fun Extreme.dateLabel(context: Context): String {
    val last = dates.last().dayAndMonth()
    return if (dates.size == 1) last else context.getString(R.string.widget_more_dates, last, "${dates.size - 1}")
}

internal fun visibleIf(condition: Boolean) = if (condition) View.VISIBLE else View.GONE
