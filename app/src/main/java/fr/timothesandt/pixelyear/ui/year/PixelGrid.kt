package fr.timothesandt.pixelyear.ui.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.PixelBox
import fr.timothesandt.pixelyear.domain.YearCalendar
import fr.timothesandt.pixelyear.domain.glue
import fr.timothesandt.pixelyear.ui.theme.Onest
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * L'année en pixels. Toucher ou glisser le doigt choisit un jour, jusqu'à [lastDay].
 * Au lecteur d'écran, c'est un seul élément réglable : balayer change de jour.
 */
@Composable
fun PixelGrid(
    data: YearData,
    mode: YearMode,
    selected: LocalDate?,
    lastDay: LocalDate,
    description: String,
    selectedDescription: String,
    canScroll: () -> Boolean,
    onSelect: (LocalDate) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val layout = remember(data.year, mode, width, density.density) {
            PixelLayout(data.year, mode, width, density.density)
        }
        val days = remember(data.year) { YearCalendar.wholeYear(data.year).days }
        val joints = remember(layout, data) { glue(days, layout.grid, data::periodOf, layout::boxOf) }
        val haptics = LocalHapticFeedback.current
        val current by rememberUpdatedState(selected)
        val select by rememberUpdatedState { date: LocalDate? ->
            if (date != null && date <= lastDay && date != current) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                onSelect(date)
            }
        }
        val colors = PixelYearTheme.colors
        val measurer = rememberTextMeasurer()
        // Repères en dp : agrandis, ils se chevaucheraient. Le lecteur d'écran donne la date entière.
        val labelStyle = with(density) { TextStyle(colors.mutedText, 12.dp.toSp(), fontFamily = Onest) }
        val smallStyle = with(density) { labelStyle.copy(fontSize = (if (mode == YearMode.WEEKS) 11.dp else 10.dp).toSp()) }
        val previousWeek = stringResource(R.string.year_previous_week)
        val nextWeek = stringResource(R.string.year_next_week)
        val open = stringResource(R.string.year_open_day)

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(with(density) { layout.height.toDp() })
                .semantics {
                    contentDescription = description
                    stateDescription = selectedDescription
                    val last = lastDay.dayOfYear - 1
                    if (last > 0) {
                        val index = (selected?.dayOfYear ?: 1) - 1
                        fun moveTo(target: Int): Boolean {
                            if (target !in 0..last) return false
                            select(LocalDate.ofYearDay(data.year, target + 1))
                            return true
                        }
                        progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat(), (last - 1).coerceAtLeast(0))
                        setProgress { moveTo(it.roundToInt()) }
                        customActions = listOf(
                            CustomAccessibilityAction(previousWeek) { moveTo(index - 7) },
                            CustomAccessibilityAction(nextWeek) { moveTo(index + 7) },
                            CustomAccessibilityAction(open) { onOpen(); true },
                        )
                    }
                }
                .pointerInput(layout) { pickDays(canScroll) { select(layout.dayAt(it.x, it.y)) } },
        ) {
            layout.monthLabels.forEach { drawText(measurer, it.text, Offset(it.left, it.top), labelStyle, softWrap = false) }
            layout.dayLabels.forEach { drawText(measurer, it.text, Offset(it.left, it.top), smallStyle, softWrap = false) }
            for (date in days) {
                val box = layout.boxOf(date)
                val score = data.scoreOf(date)
                when {
                    score != null -> pixel(box, Color(MoodGradient.colorOf(score)))
                    date > lastDay -> pixel(box, colors.futureDay)
                    else -> outline(box, colors.mutedText, inset = 0.75.dp.toPx(), width = 1.5.dp.toPx())
                }
            }
            joints.forEach { (date, joint) ->
                val color = Color(MoodGradient.colorOf(checkNotNull(data.scoreOf(date))))
                drawRect(color, Offset(joint.left, joint.top), Size(joint.width, joint.height))
            }
            // Après les raccords, qui les couvriraient.
            days.filter { data.memorable(it).isNotEmpty() }.forEach { date ->
                val box = layout.boxOf(date)
                val ink = data.scoreOf(date)?.let { Color(MoodGradient.inkOn(MoodGradient.colorOf(it))) } ?: colors.mutedText
                val side = 6.dp.toPx()
                drawRect(
                    ink,
                    Offset(box.left + (box.width - side) / 2, box.top + (box.height - side) / 2),
                    Size(side, side),
                )
            }
            selected?.takeIf { it.year == data.year }?.let {
                outline(layout.boxOf(it), colors.text, inset = -2.dp.toPx(), width = 2.dp.toPx())
            }
        }
    }
}

private fun DrawScope.pixel(box: PixelBox, color: Color) =
    drawRoundRect(color, Offset(box.left, box.top), Size(box.width, box.height), CornerRadius(3.dp.toPx()))

private fun DrawScope.outline(box: PixelBox, color: Color, inset: Float, width: Float) = drawRoundRect(
    color,
    Offset(box.left + inset, box.top + inset),
    Size(box.width - 2 * inset, box.height - 2 * inset),
    CornerRadius(3.dp.toPx()),
    Stroke(width),
)

/**
 * Un toucher choisit un jour. Glisser à l'horizontale, ou après un appui long, parcourt les jours
 * dans tous les sens ; glisser à la verticale laisse défiler la page si elle dépasse de l'écran.
 */
private suspend fun PointerInputScope.pickDays(canScroll: () -> Boolean, onPick: (Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    var picking = false
    val longPressAt = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
    while (true) {
        val event = if (picking) {
            awaitPointerEvent()
        } else {
            withTimeoutOrNull((longPressAt - currentEvent.changes[0].uptimeMillis).coerceAtLeast(1)) { awaitPointerEvent() }
        }
        if (event == null) {
            picking = true
            onPick(down.position)
            continue
        }
        val change = event.changes.find { it.id == down.id } ?: return@awaitEachGesture
        if (change.changedToUp()) {
            if (!picking) onPick(change.position)
            change.consume()
            return@awaitEachGesture
        }
        if (!picking) {
            // La page a commencé à défiler.
            if (change.isConsumed) return@awaitEachGesture
            val moved = change.position - down.position
            if (moved.getDistance() > viewConfiguration.touchSlop) {
                if (canScroll() && abs(moved.y) > abs(moved.x)) return@awaitEachGesture
                picking = true
            }
        }
        if (picking) {
            onPick(change.position)
            change.consume()
        }
    }
}
