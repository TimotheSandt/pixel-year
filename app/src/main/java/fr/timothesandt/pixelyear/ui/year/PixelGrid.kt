package fr.timothesandt.pixelyear.ui.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearData
import fr.timothesandt.pixelyear.domain.DaySelection
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.PixelBox
import fr.timothesandt.pixelyear.domain.PixelSide
import fr.timothesandt.pixelyear.domain.YearCalendar
import fr.timothesandt.pixelyear.domain.border
import fr.timothesandt.pixelyear.domain.glue
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.rangeLabel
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
    selection: DaySelection?,
    /** Vrai tant que seuls les boutons ou le retour peuvent abandonner la sélection. */
    keepSelection: Boolean,
    /** Jours à entourer sans pouvoir les déplacer, quand rien n'est en cours de sélection. */
    highlight: DaySelection?,
    /** Jours à laisser seuls en couleur, ou nul pour tous. */
    focus: Set<LocalDate>?,
    /** Ce qui remplace le geste pour un lecteur d'écran, pendant une sélection. */
    selectionActions: List<CustomAccessibilityAction>,
    /** Nouvelle sélection, ou nul pour l'annuler. */
    onSelection: (DaySelection?) -> Unit,
    /** Le doigt vient de lâcher la sélection. */
    onSelectionEnd: () -> Unit,
    /** Pour un lecteur d'écran, qui ne peut pas faire le geste. */
    onRateSeveral: () -> Unit,
    modifier: Modifier = Modifier,
    /** Choisir un jour et l'ouvrir, rien d'autre : aucune sélection de plusieurs jours. */
    readOnly: Boolean = false,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val layout = remember(data.year, mode, width, density.density) {
            PixelLayout(data.year, mode, width, density.density)
        }
        val days = remember(data.year) { YearCalendar.wholeYear(data.year).days }
        val joints = remember(layout, data) { glue(days, layout.grid, data::periodsOf, layout::boxOf) }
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
        val rateSeveral = stringResource(R.string.year_rate_several)
        // Où est le doigt pendant une sélection : les dates s'affichent au-dessus de lui.
        var finger by remember { mutableStateOf<Offset?>(null) }
        val currentSelection by rememberUpdatedState(selection)
        val changeSelection by rememberUpdatedState(onSelection)
        val endSelection by rememberUpdatedState(onSelectionEnd)
        val keep by rememberUpdatedState(keepSelection)
        val gestures = remember(layout, lastDay, readOnly) {
            object : GridGestures {
                /** La sélection tenue par le doigt : l'écran peut avoir un temps de retard sur lui. */
                private var held: DaySelection? = null

                override fun canScroll() = canScroll()

                override fun pick(at: Offset) {
                    val active = currentSelection
                    if (active != null) {
                        // Un toucher de trop ne doit pas perdre une période commencée dans une autre année.
                        if (keep || active.leaves(layout.year)) return
                        changeSelection(null)
                    }
                    select(layout.dayAt(at.x, at.y))
                }

                override fun hold(at: Offset): Boolean {
                    held = currentSelection?.let { layout.handleAt(it, at, HANDLE_REACH.toPx(density)) }
                    return held != null
                }

                override fun startSelection(at: Offset): Boolean {
                    val day = layout.dayAt(at.x, at.y)?.takeIf { it <= lastDay && !readOnly } ?: return false
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val active = currentSelection
                    val next = if (active != null && (keep || active.leaves(layout.year))) {
                        active.holdingNearest(day).moveTo(day, lastDay)
                    } else {
                        DaySelection(day, day)
                    }
                    held = next
                    changeSelection(next)
                    finger = at
                    return true
                }

                override fun moveSelection(at: Offset) {
                    finger = at
                    val next = held?.moveTo(layout.nearestDay(at.x, at.y), lastDay)
                    if (next == held) return
                    held = next
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    changeSelection(next)
                }

                override fun endSelection() {
                    finger = null
                    endSelection()
                }
            }
        }

        val selectionText = selection?.let { selectionLabel(it, data.year) }.orEmpty()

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
                        customActions = if (selection != null) selectionActions else listOfNotNull(
                            CustomAccessibilityAction(previousWeek) { moveTo(index - 7) },
                            CustomAccessibilityAction(nextWeek) { moveTo(index + 7) },
                            CustomAccessibilityAction(open) { onOpen(); true },
                            CustomAccessibilityAction(rateSeveral) { onRateSeveral(); true }.takeIf { !readOnly },
                        )
                    }
                }
                .pointerInput(gestures) { gridGestures(gestures) },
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
            days.filter { data.isMarked(it) }.forEach { date ->
                val box = layout.boxOf(date)
                val ink = data.scoreOf(date)?.let { Color(MoodGradient.inkOn(MoodGradient.colorOf(it))) } ?: colors.mutedText
                val side = 6.dp.toPx()
                drawRect(
                    ink,
                    Offset(box.left + (box.width - side) / 2, box.top + (box.height - side) / 2),
                    Size(side, side),
                )
            }
            val shown = selection ?: highlight
            // D'un seul tenant, espaces compris, pour couvrir aussi les raccords.
            fun fade(alpha: Float, keep: (LocalDate) -> Boolean) {
                val reach = layout.spacing / 2
                val others = Path()
                days.filterNot(keep).map(layout::boxOf).forEach {
                    others.addRect(Rect(it.left - reach, it.top - reach, it.right + reach, it.bottom + reach))
                }
                drawPath(others, colors.background.copy(alpha = alpha))
            }
            if (shown == null) {
                // Plus effacés qu'autour d'une sélection : les jours cherchés sont souvent isolés.
                focus?.let { kept -> fade(alpha = 0.82f) { it in kept } }
                selected?.takeIf { it.year == data.year }?.let {
                    outline(layout.boxOf(it), colors.text, inset = -2.dp.toPx(), width = 2.dp.toPx())
                }
            } else {
                // Les autres jours s'effacent un peu : les couleurs choisies restent intactes.
                fade(alpha = 0.55f) { it in shown }
                selectionBorder(layout, border(shown, days, layout.grid), colors.text)
            }
            if (selection != null) {
                layout.handles(selection).toList().filterNotNull().forEach { handle ->
                    drawCircle(colors.background, 10.dp.toPx(), handle)
                    drawCircle(colors.text, 7.5.dp.toPx(), handle)
                }
                finger?.let { at ->
                    val label = measurer.measure(selectionText, labelStyle.copy(color = colors.background, fontSize = 15.dp.toSp()))
                    val padding = 12.dp.toPx()
                    val bubble = Size(label.size.width + 2 * padding, label.size.height + padding)
                    // Au-dessus du doigt, qui cacherait le reste, sans sortir de la largeur.
                    val left = (at.x - bubble.width / 2).coerceIn(0f, (size.width - bubble.width).coerceAtLeast(0f))
                    val top = at.y - 64.dp.toPx() - bubble.height
                    drawRoundRect(colors.text, Offset(left, top), bubble, CornerRadius(10.dp.toPx()))
                    drawText(label, topLeft = Offset(left + padding, top + padding / 2))
                }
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

/** Un trait continu autour des jours choisis, au milieu de l'espace entre les pixels. */
private fun DrawScope.selectionBorder(layout: PixelLayout, sides: List<Pair<LocalDate, PixelSide>>, color: Color) {
    val reach = layout.spacing / 2
    sides.forEach { (day, side) ->
        val box = layout.boxOf(day)
        val left = box.left - reach
        val right = box.right + reach
        val top = box.top - reach
        val bottom = box.bottom + reach
        val (from, to) = when (side) {
            PixelSide.TOP -> Offset(left, top) to Offset(right, top)
            PixelSide.BOTTOM -> Offset(left, bottom) to Offset(right, bottom)
            PixelSide.LEFT -> Offset(left, top) to Offset(left, bottom)
            PixelSide.RIGHT -> Offset(right, top) to Offset(right, bottom)
        }
        drawLine(color, from, to, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Square)
    }
}

/** « 3 au 9 mars, 7 jours ». */
@Composable
internal fun selectionLabel(selection: DaySelection, year: Int): String {
    val range = if (selection.days == 1) selection.start.dayAndMonth() else rangeLabel(selection.start, selection.end, year)
    return "$range, ${pluralStringResource(R.plurals.period_days, selection.days, selection.days)}"
}

/** Distance à laquelle une poignée s'attrape : bien plus que sa taille, car les pixels sont petits. */
private val HANDLE_REACH = 28.dp

private fun Dp.toPx(density: Density): Float = with(density) { this@toPx.toPx() }

/** Les poignées, comme pour du texte : en haut du premier jour, en bas du dernier. Nulles hors de l'année montrée. */
private fun PixelLayout.handles(selection: DaySelection): Pair<Offset?, Offset?> {
    val first = selection.start.takeIf { it.year == year }?.let(::boxOf)
    val last = selection.end.takeIf { it.year == year }?.let(::boxOf)
    return first?.let { Offset(it.left, it.top) } to last?.let { Offset(it.right, it.bottom) }
}

/** [selection] tenue par l'extrémité proche de [at], ou nul s'il n'y en a pas. */
private fun PixelLayout.handleAt(selection: DaySelection, at: Offset, reach: Float): DaySelection? {
    fun Offset?.distance() = this?.let { (at - it).getDistance() } ?: Float.MAX_VALUE
    val (first, last) = handles(selection)
    return when {
        minOf(first.distance(), last.distance()) > reach -> null
        first.distance() < last.distance() -> selection.holdingStart()
        else -> selection.holdingEnd()
    }
}

/** Ce que les gestes sur les pixels déclenchent. */
private interface GridGestures {
    fun canScroll(): Boolean

    /** Choisir un seul jour. */
    fun pick(at: Offset)

    /** Le doigt se pose : tient-il une poignée ? */
    fun hold(at: Offset): Boolean

    /** Appui long : commence une sélection, ou y amène une extrémité, si c'est sur un jour possible. */
    fun startSelection(at: Offset): Boolean
    fun moveSelection(at: Offset)
    fun endSelection()
}

/**
 * Un toucher choisit un jour, et glisser à l'horizontale les parcourt. Un appui long, puis glisser, en choisit
 * plusieurs ; reprendre une poignée corrige. Glisser à la verticale laisse défiler la page si elle dépasse de l'écran.
 */
private suspend fun PointerInputScope.gridGestures(on: GridGestures) = awaitEachGesture {
    val down = awaitFirstDown()
    if (on.hold(down.position)) {
        down.consume()
        selectUntilUp(down.id, down.position, on)
        return@awaitEachGesture
    }
    var picking = false
    val longPressAt = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
    while (true) {
        val event = if (picking) {
            awaitPointerEvent()
        } else {
            withTimeoutOrNull((longPressAt - currentEvent.changes[0].uptimeMillis).coerceAtLeast(1)) { awaitPointerEvent() }
        }
        if (event == null) {
            if (on.startSelection(down.position)) selectUntilUp(down.id, down.position, on)
            return@awaitEachGesture
        }
        val change = event.changes.find { it.id == down.id } ?: return@awaitEachGesture
        if (change.changedToUp()) {
            if (!picking) on.pick(change.position)
            change.consume()
            return@awaitEachGesture
        }
        if (!picking) {
            // La page a commencé à défiler.
            if (change.isConsumed) return@awaitEachGesture
            val moved = change.position - down.position
            if (moved.getDistance() > viewConfiguration.touchSlop) {
                if (on.canScroll() && abs(moved.y) > abs(moved.x)) return@awaitEachGesture
                picking = true
            }
        }
        if (picking) {
            on.pick(change.position)
            change.consume()
        }
    }
}

/**
 * Suit le doigt jusqu'à ce qu'il se lève. Tout est consommé : la page ne défile pas.
 * Rien ne bouge avant un vrai déplacement : poser le doigt à côté d'une poignée ne la décale pas.
 */
private suspend fun AwaitPointerEventScope.selectUntilUp(id: PointerId, from: Offset, on: GridGestures) {
    var moving = false
    while (true) {
        val change = awaitPointerEvent().changes.find { it.id == id }
        if (change == null || change.changedToUp()) {
            change?.consume()
            on.endSelection()
            return
        }
        change.consume()
        moving = moving || (change.position - from).getDistance() > viewConfiguration.touchSlop
        if (moving) on.moveSelection(change.position)
    }
}
