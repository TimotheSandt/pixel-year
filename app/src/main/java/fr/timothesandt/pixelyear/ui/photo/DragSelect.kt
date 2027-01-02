package fr.timothesandt.pixelyear.ui.photo

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import fr.timothesandt.pixelyear.domain.RangeSelection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Comme pour les jours de l'année : maintenir un élément puis glisser les choisit tous jusqu'au doigt. Près d'un
 * bord, la liste défile. Un toucher simple et un défilement normal ne changent pas.
 * Les éléments sont ceux de [grid] dont la clé est un texte, rangés comme [order].
 */
@Composable
internal fun Modifier.dragSelect(
    grid: LazyGridState,
    order: List<String>,
    chosen: List<String>,
    enabled: Boolean,
    onChange: (List<String>) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val items by rememberUpdatedState(order)
    val current by rememberUpdatedState(chosen)
    val change by rememberUpdatedState(onChange)
    if (!enabled) return this
    return pointerInput(grid) {
        val edge = EDGE.toPx()
        awaitEachGesture {
            // Avant les vignettes : une fois le geste commencé, elles ne doivent pas le prendre pour un toucher.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val first = grid.keyAt(down.position, nearest = false) ?: return@awaitEachGesture
            if (!held(down)) return@awaitEachGesture
            val selection = RangeSelection.start(current, items, first) ?: return@awaitEachGesture
            var finger = down.position
            var last: String? = null
            fun update() {
                val key = grid.keyAt(finger, nearest = true) ?: return
                if (key == last) return
                haptics.performHapticFeedback(if (last == null) HapticFeedbackType.LongPress else HapticFeedbackType.SegmentFrequentTick)
                last = key
                selection.to(key)?.let(change)
            }
            /** De combien le doigt est entré dans le bord : négatif en haut, positif en bas, nul ailleurs. */
            fun beyond() = when {
                finger.y < edge -> finger.y - edge
                finger.y > size.height - edge -> finger.y - (size.height - edge)
                else -> 0f
            }
            update()
            var scrolling: Job? = null
            try {
                while (true) {
                    val moved = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
                    moved.consume()
                    finger = moved.position
                    if (!moved.pressed) break
                    update()
                    if (beyond() != 0f && scrolling?.isActive != true) {
                        scrolling = scope.launch {
                            do {
                                withFrameNanos { }
                                // Plus le doigt est près du bord, plus la liste va vite. Au bout, elle s'arrête.
                                val scrolled = grid.scrollBy(beyond().coerceIn(-edge, edge) / 4)
                                if (scrolled != 0f) update()
                            } while (scrolled != 0f)
                        }
                    }
                }
            } finally {
                scrolling?.cancel()
            }
        }
    }
}

/** Le doigt reste-t-il en place assez longtemps ? Sinon, c'est un toucher ou un défilement. */
private suspend fun AwaitPointerEventScope.held(down: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
            if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        }
    } == null

/** L'élément sous [at], ou le plus proche si le doigt est entre deux ou hors de la liste. */
private fun LazyGridState.keyAt(at: Offset, nearest: Boolean): String? {
    val items = layoutInfo.visibleItemsInfo.filter { it.key is String }
    fun distance(from: Float, size: Float, value: Float) = maxOf(from - value, value - from - size, 0f)
    return items.minByOrNull {
        val size = it.size.toSize()
        val x = distance(it.offset.x.toFloat(), size.width, at.x)
        val y = distance(it.offset.y.toFloat(), size.height, at.y)
        // La ligne d'abord : au bout d'une ligne incomplète, on reste sur elle.
        y * y * ROW_FIRST + x * x
    }?.takeIf {
        nearest || (at.x >= it.offset.x && at.x <= it.offset.x + it.size.width && at.y >= it.offset.y && at.y <= it.offset.y + it.size.height)
    }?.key as String?
}

private val EDGE = 64.dp
private const val ROW_FIRST = 1_000f
