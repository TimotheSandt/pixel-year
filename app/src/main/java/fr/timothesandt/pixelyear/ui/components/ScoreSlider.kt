@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlin.math.roundToInt

private val Gradient = Brush.horizontalGradient(MoodGradient.stops.map(::Color))

/** Position du curseur tant qu'aucune note n'est choisie. */
private const val REST = 50

/** Le geste en cours a-t-il déjà choisi une note ? [ScoreSlider] peut l'apprendre avant de se redessiner. */
private class Gesture(var moved: Boolean = false)

/**
 * Curseur de 0 à 10 au dixième.
 * [value] nul : rien n'est noté, le curseur attend au milieu, pâle.
 * [following] : le curseur suit la note du jour, pâle et sans gradient.
 * [compact] : version fine des critères.
 */
@Composable
fun ScoreSlider(
    label: String,
    value: Int?,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    following: Boolean = false,
    compact: Boolean = false,
) {
    val colors = PixelYearTheme.colors
    val state = when {
        value == null -> stringResource(R.string.score_state_none)
        following -> stringResource(R.string.score_state_following, Score.format(value))
        else -> stringResource(R.string.score_state, Score.format(value), moodWord(value))
    }
    val sliderState = remember { SliderState(trackRange = Score.MIN.toFloat()..Score.MAX.toFloat()) }
    sliderState.value = (value ?: REST).toFloat()
    val gesture = remember { Gesture() }
    val trackHeight = if (compact) 6.dp else 28.dp
    val track = Modifier.fillMaxWidth().height(trackHeight).clip(CircleShape)
    Box(modifier.height(48.dp), contentAlignment = Alignment.Center) {
        Spacer(if (following) track.background(colors.line) else track.background(Gradient))
        Slider(
            state = sliderState,
            onValueChange = {
                gesture.moved = true
                onChange(it.roundToInt().coerceIn(Score.MIN, Score.MAX))
            },
            // Toucher le curseur là où il attend compte aussi comme un choix.
            onValueChangeFinished = {
                if (value == null && !gesture.moved) onChange(REST)
                gesture.moved = false
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = state
            },
            thumb = {
                val shape = RoundedCornerShape(8.dp)
                Spacer(
                    Modifier
                        .size(if (compact) 18.dp else 26.dp, if (compact) 30.dp else 44.dp)
                        .alpha(if (value == null || following) 0.45f else 1f)
                        .background(colors.text, shape)
                        .border(if (compact) 3.dp else 4.dp, colors.background, shape),
                )
            },
            track = { Spacer(Modifier.fillMaxWidth().height(trackHeight)) },
        )
    }
}
