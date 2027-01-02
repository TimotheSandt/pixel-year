package fr.timothesandt.pixelyear.ui.story

import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * L'heure d'une story, en secondes depuis son début. Ses animations et son avancement la lisent toutes les deux : l'arrêter met
 * tout en pause d'un coup. [still] : pas d'animation, tout est déjà en place.
 */
@Stable
class StoryClock(started: Float, private val still: Boolean) {
    var elapsed by mutableFloatStateOf(started)

    /** De 0 à 1, entre [delay] et [delay] + [length]. Ralentit en arrivant. */
    fun progress(delay: Float, length: Float = 0.7f): Float {
        if (still) return 1f
        val left = 1 - ((elapsed - delay) / length).coerceIn(0f, 1f)
        return 1 - left * left * left
    }

    /** Combien d'éléments sont arrivés, un toutes les [step] secondes. */
    fun count(delay: Float, step: Float): Int = if (still) Int.MAX_VALUE else ((elapsed - delay) / step).toInt().coerceAtLeast(0)

    val isSettled: Boolean get() = still || elapsed >= SETTLED

    /** Tout en place, sans attendre. */
    fun settle() {
        elapsed = maxOf(elapsed, SETTLED)
    }

    companion object {
        /** Toutes les animations sont finies. */
        const val SETTLED = 3.5f
    }
}

/** Monte en apparaissant. Ne lit l'heure qu'au dessin : rien n'est recomposé. */
internal fun Modifier.rises(clock: StoryClock, delay: Float) = graphicsLayer {
    val shown = clock.progress(delay)
    alpha = shown
    translationY = (1 - shown) * 28.dp.toPx()
}

internal fun Modifier.pops(clock: StoryClock, delay: Float) = graphicsLayer {
    val shown = clock.progress(delay, 0.5f)
    alpha = shown
    scaleX = 0.6f + 0.4f * shown
    scaleY = scaleX
}

/** Une colonne qui pousse depuis le bas, ou une barre depuis la gauche. */
internal fun Modifier.grows(clock: StoryClock, delay: Float, upward: Boolean) = graphicsLayer {
    val shown = clock.progress(delay, 0.8f)
    if (upward) scaleY = shown else scaleX = shown
    transformOrigin = if (upward) TransformOrigin(0.5f, 1f) else TransformOrigin(0f, 0.5f)
}

/** Une photo posée sur la pile. */
internal fun Modifier.falls(clock: StoryClock, delay: Float, angle: Float) = graphicsLayer {
    val shown = clock.progress(delay)
    alpha = shown
    translationY = (shown - 1) * 60.dp.toPx()
    rotationZ = angle + (1 - shown) * 9
}

/** [still] : les animations du téléphone sont coupées. [spoken] : un lecteur d'écran suit le doigt. Dans les deux cas, rien n'avance seul. */
internal data class StoryComfort(val still: Boolean, val spoken: Boolean)

@Composable
internal fun rememberComfort(): StoryComfort {
    val context = LocalContext.current
    var comfort by remember { mutableStateOf(comfortOf(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { comfort = comfortOf(context) }
    DisposableEffect(context) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { comfort = comfortOf(context) }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return comfort
}

private fun comfortOf(context: Context) = StoryComfort(
    still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f,
    spoken = context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled,
)
