package fr.timothesandt.pixelyear.ui.quick

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity

/** Ce que veut dire un geste une fois le doigt levé. */
enum class SwipeEnd { OPEN_APP, CLOSE, BACK_IN_PLACE }

private const val DISTANCE = 96f
private const val SHORTEST = 24f
private const val FAST = 900f

/**
 * [offset] en dp, négatif vers le haut ; [velocity] en dp par seconde.
 * Un geste rapide peut être plus court, mais pas s'il repart dans l'autre sens.
 */
fun swipeEnd(offset: Float, velocity: Float): SwipeEnd = when {
    offset <= -DISTANCE && velocity < FAST || offset <= -SHORTEST && velocity <= -FAST -> SwipeEnd.OPEN_APP
    offset >= DISTANCE && velocity > -FAST || offset >= SHORTEST && velocity >= FAST -> SwipeEnd.CLOSE
    else -> SwipeEnd.BACK_IN_PLACE
}

/** Fait suivre le doigt à la fenêtre, puis l'ouvre en grand, la ferme ou la remet en place. */
@Stable
class SheetSwipe(
    private val density: Float,
    private val onOpenApp: () -> Unit,
    /** Renvoie faux si une saisie serait perdue : la fenêtre revient alors en place. */
    private val onClose: () -> Boolean,
) {
    /** Déplacement en pixels, négatif vers le haut. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** Hauteurs de l'écran et de la fenêtre, en pixels : l'écart est ce qu'il faut parcourir pour le couvrir. */
    var screen = 0
    var sheet = 0
    private var leaving by mutableStateOf(false)

    fun drag(delta: Float) {
        if (!leaving) offset += delta
    }

    suspend fun release(velocity: Float) {
        if (leaving) return
        when (swipeEnd(offset / density, velocity / density)) {
            SwipeEnd.OPEN_APP -> openApp()
            SwipeEnd.CLOSE -> if (onClose()) leaving = true else moveTo(0f)
            SwipeEnd.BACK_IN_PLACE -> moveTo(0f)
        }
    }

    suspend fun openApp() {
        if (leaving) return
        leaving = true
        moveTo(minOf(offset, (sheet - screen).toFloat()))
        onOpenApp()
    }

    private suspend fun moveTo(target: Float) {
        Animatable(offset).animateTo(target, tween(durationMillis = 180)) { offset = value }
    }
}

/** Sur l'en-tête : tout glissement vertical déplace la fenêtre. */
@Composable
fun Modifier.dragsSheet(swipe: SheetSwipe): Modifier = draggable(
    state = rememberDraggableState(swipe::drag),
    orientation = Orientation.Vertical,
    onDragStopped = { swipe.release(it) },
)

/**
 * Sur le contenu qui défile : la fenêtre ne bouge que si le contenu était déjà au bout quand le doigt
 * s'est posé. Un défilement un peu long ne doit pas ouvrir l'app.
 */
fun Modifier.dragsSheetFromEdge(connection: EdgeConnection, scroll: ScrollState): Modifier =
    this
        .pointerInput(connection, scroll) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                connection.atTop = !scroll.canScrollBackward
                connection.atBottom = !scroll.canScrollForward
            }
        }
        .nestedScroll(connection)

class EdgeConnection(private val swipe: SheetSwipe) : NestedScrollConnection {
    var atTop = false
    var atBottom = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Revenir en arrière ramène d'abord la fenêtre en place, avant de faire défiler.
        val back = available.y * swipe.offset < 0
        if (source != NestedScrollSource.UserInput || !back) return Offset.Zero
        val delta = if (available.y > 0) minOf(available.y, -swipe.offset) else maxOf(available.y, -swipe.offset)
        swipe.drag(delta)
        return Offset(0f, delta)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val allowed = if (available.y < 0) atBottom else atTop
        if (source != NestedScrollSource.UserInput || available.y == 0f || !allowed) return Offset.Zero
        swipe.drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (swipe.offset == 0f) return Velocity.Zero
        swipe.release(available.y)
        return available
    }
}
