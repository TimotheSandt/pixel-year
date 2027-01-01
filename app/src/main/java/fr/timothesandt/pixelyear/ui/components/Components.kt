package fr.timothesandt.pixelyear.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.Jersey10
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Fond et texte d'une note, ou les couleurs neutres si rien n'est noté. */
data class ScoreColors(val background: Color, val ink: Color)

@Composable
fun scoreColors(score: Int?): ScoreColors {
    if (score == null) return ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)
    val background = MoodGradient.colorOf(score)
    return ScoreColors(Color(background), Color(MoodGradient.inkOn(background)))
}

@Composable
fun moodWord(score: Int): String = stringResource(MoodLevel.of(score).label)

@get:StringRes
val MoodLevel.label: Int
    get() = when (this) {
        MoodLevel.BLACK -> R.string.mood_black
        MoodLevel.HARD -> R.string.mood_hard
        MoodLevel.MIXED -> R.string.mood_mixed
        MoodLevel.FAIR -> R.string.mood_fair
        MoodLevel.GOOD -> R.string.mood_good
        MoodLevel.VERY_GOOD -> R.string.mood_very_good
        MoodLevel.EXCEPTIONAL -> R.string.mood_exceptional
    }

/**
 * Une note en gros pixels. Sa taille est en dp : déjà très grande, elle ne grossit pas
 * avec le réglage de texte du téléphone, ce qui la couperait.
 */
@Composable
fun BigScore(score: Int?, size: Dp, color: Color, modifier: Modifier = Modifier) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(
        text = score?.let(Score::format) ?: stringResource(R.string.score_none),
        modifier = modifier,
        color = color,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(fontFamily = Jersey10, fontSize = fontSize, lineHeight = fontSize * 0.8f),
    )
}

/** Carré de la couleur d'une note, avec la note dedans. */
@Composable
fun ScoreTile(score: Int?, size: Dp, fontSize: Dp, modifier: Modifier = Modifier) {
    val colors = scoreColors(score)
    Box(
        modifier.size(size).background(colors.background, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) { BigScore(score, fontSize, colors.ink) }
}

@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    // Éteint, il se voit éteint.
    colors: ScoreColors = PixelYearTheme.colors.let { if (enabled) ScoreColors(it.text, it.background) else ScoreColors(it.surface, it.mutedText) },
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        enabled = enabled,
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.background,
            contentColor = colors.ink,
            disabledContainerColor = colors.background,
            disabledContentColor = colors.ink,
        ),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun ReasonField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes hint: Int,
    modifier: Modifier = Modifier,
    background: Color = PixelYearTheme.colors.surface,
) {
    val colors = PixelYearTheme.colors
    val description = stringResource(hint)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = description },
        placeholder = { Text(description) },
        textStyle = MaterialTheme.typography.bodyMedium,
        minLines = 2,
        shape = ButtonShape,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = background,
            unfocusedContainerColor = background,
            focusedBorderColor = colors.text,
            unfocusedBorderColor = colors.line,
        ),
    )
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
    }
}

/** Barre de titre d'un écran ouvert depuis un autre. */
@Composable
fun BackHeader(@StringRes title: Int, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack)
        Text(
            stringResource(title),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        actions()
    }
}

/** Un choix parmi plusieurs. */
@Composable
fun Chip(text: String, selected: Boolean, onSelect: () -> Unit) {
    val colors = PixelYearTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        shape = shape,
        color = if (selected) colors.text else colors.surface,
        contentColor = if (selected) colors.background else colors.text,
        border = BorderStroke(1.dp, if (selected) colors.text else colors.line),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
