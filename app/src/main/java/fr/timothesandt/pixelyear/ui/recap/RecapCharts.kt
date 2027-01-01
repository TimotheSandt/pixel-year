package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Au-delà, un nom, une barre et un chiffre ne tiennent plus sur une ligne. */
internal val isLargeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

internal fun scoreColor(score: Int) = Color(MoodGradient.colorOf(score))
internal fun monthName(month: Int, style: TextStyle = TextStyle.FULL): String = Month.of(month).getDisplayName(style, Locale.FRENCH)

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

/** Une partie de page : plus petite que son titre, plus grande que ses lignes. */
@Composable
internal fun Section(title: String, note: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (note != null) Muted(note)
        content()
    }
}

/** Toute une ligne se touche, et se lit d'une seule phrase. */
@Composable
private fun Modifier.opens(description: String, label: Int, onOpen: () -> Unit): Modifier {
    val action = stringResource(label)
    return fillMaxWidth().clip(PixelShape).clickable(onClick = onOpen).heightIn(min = 52.dp).clearAndSetSemantics {
        contentDescription = description
        role = Role.Button
        onClick(action) { onOpen(); true }
    }
}

/** Un nom, un dessin et un chiffre. Le dessin passe dessous quand le texte est grand. */
@Composable
private fun ChartRow(name: String, value: String, days: String, modifier: Modifier, chart: @Composable () -> Unit) {
    @Composable
    fun Figures(modifier: Modifier) = Column(modifier) {
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(days, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
    if (isLargeText) {
        Column(modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Figures(Modifier.weight(1f))
            }
            chart()
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Un seul mot, comme « Exceptionnelle », rapetisse un peu plutôt que de se couper.
            Text(
                name, Modifier.weight(0.31f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                autoSize = TextAutoSize.StepBased(11.sp, MaterialTheme.typography.bodyMedium.fontSize, 0.5.sp),
            )
            Box(Modifier.weight(0.45f)) { chart() }
            Figures(Modifier.weight(0.24f))
        }
    }
}

/** Une barre depuis la gauche. [share] de 0 à 1. */
@Composable
internal fun BarRow(name: String, value: String, days: String, share: Float, color: Color, description: String, onOpen: () -> Unit) =
    ChartRow(name, value, days, Modifier.opens(description, R.string.recap_see_days, onOpen)) {
        Box(Modifier.fillMaxWidth().height(20.dp).background(PixelYearTheme.colors.surface, PixelShape)) {
            // Un zéro garde un trait visible.
            Spacer(Modifier.fillMaxWidth(share.coerceIn(0.03f, 1f)).fillMaxHeight().background(color, PixelShape))
        }
    }

/** Une barre depuis la moyenne, au milieu : des écarts de quelques dixièmes se voient. [reach] : l'écart qui atteint le bord. */
@Composable
internal fun AroundRow(name: String, value: String, days: String, score: Int, average: Int, reach: Int, description: String, onOpen: () -> Unit) =
    ChartRow(name, value, days, Modifier.opens(description, R.string.recap_see_days, onOpen)) {
        val axis = PixelYearTheme.colors.mutedText
        val track = PixelYearTheme.colors.surface
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            val corner = CornerRadius(3.dp.toPx())
            val middle = size.width / 2
            val length = (middle * abs(score - average) / reach).coerceIn(2.dp.toPx(), middle)
            drawRoundRect(track, cornerRadius = corner)
            drawRoundRect(scoreColor(score), Offset(if (score < average) middle - length else middle, 0f), Size(length, size.height), corner)
            drawLine(axis, Offset(middle, -4.dp.toPx()), Offset(middle, size.height + 4.dp.toPx()), 1.5.dp.toPx())
        }
    }

/** Deux points sur une règle de 0 à 10 : sans le tag, puis avec. */
@Composable
internal fun GapRow(name: String, points: String, detail: String, gap: TagGap, onOpen: (() -> Unit)?) {
    val description = "$name, $points. $detail"
    val modifier = if (onOpen != null) Modifier.opens(description, R.string.recap_see_tag, onOpen) else Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }
    val colors = PixelYearTheme.colors
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(points, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val radius = 8.dp.toPx()
            val y = size.height / 2
            fun at(score: Int) = Offset(radius + (size.width - 2 * radius) * score / 100f, y)
            drawLine(colors.line, at(0), at(100), 2.dp.toPx(), StrokeCap.Round)
            drawLine(scoreColor(gap.with), at(gap.without), at(gap.with), 5.dp.toPx())
            drawCircle(colors.background, 6.dp.toPx(), at(gap.without))
            drawCircle(colors.mutedText, 5.dp.toPx(), at(gap.without), style = Stroke(2.dp.toPx()))
            drawCircle(colors.background, radius + 2.dp.toPx(), at(gap.with))
            drawCircle(scoreColor(gap.with), radius, at(gap.with))
        }
        Muted(detail)
    }
}

/** Ce que veulent dire les deux points de [GapRow]. */
@Composable
internal fun GapLegend(score: Int) {
    val colors = PixelYearTheme.colors
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(14.dp).background(scoreColor(score), CircleShape))
        Muted(stringResource(R.string.recap_tags_with))
        Canvas(Modifier.padding(start = 8.dp).size(12.dp)) { drawCircle(colors.mutedText, 5.dp.toPx(), style = Stroke(2.dp.toPx())) }
        Muted(stringResource(R.string.recap_tags_without))
    }
}

/** Douze colonnes, de janvier à décembre. Couleur neutre : c'est un nombre de jours, pas une note. */
@Composable
internal fun MonthColumns(months: List<Int>, most: Int, height: Int, modifier: Modifier = Modifier) {
    val (ink, base) = PixelYearTheme.colors.mutedText to PixelYearTheme.colors.line
    Canvas(modifier.fillMaxWidth().height(height.dp)) {
        val gap = 4.dp.toPx()
        val width = (size.width - 11 * gap) / 12
        val floor = 2.dp.toPx()
        months.forEachIndexed { i, days ->
            val x = i * (width + gap)
            drawRect(base, Offset(x, size.height - floor), Size(width, floor))
            val tall = (size.height - floor) * days / most.coerceAtLeast(1)
            if (days > 0) drawRoundRect(ink, Offset(x, size.height - floor - tall), Size(width, tall), CornerRadius(2.dp.toPx()))
        }
    }
}

/** Les initiales des mois, sous douze colonnes ou douze carrés. Muettes : chaque dessin dit déjà ses mois. */
@Composable
internal fun MonthLetters() = Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    (1..12).forEach {
        Text(
            monthName(it).take(1).uppercase(), Modifier.weight(1f), color = PixelYearTheme.colors.mutedText,
            textAlign = TextAlign.Center, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** Un dessin remplacé par une phrase pour TalkBack. */
internal fun Modifier.spoken(text: String): Modifier = clearAndSetSemantics { contentDescription = text }

/** Un tag, ses jours, et ses douze mois. */
@Composable
internal fun TagRow(name: String, days: String, months: List<Int>, most: Int, description: String, onOpen: () -> Unit) =
    Column(Modifier.opens(description, R.string.recap_see_tag, onOpen).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(days, style = MaterialTheme.typography.bodyMedium)
        }
        MonthColumns(months, most, 26)
    }

/** Une ligne dont le début est libre : une note, le plus souvent. */
@Composable
internal fun FactRow(title: String, detail: String, onOpen: () -> Unit, label: Int = R.string.recap_see_days, lead: @Composable () -> Unit = {}) = Row(
    Modifier.opens("$title, $detail", label, onOpen).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    lead()
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Muted(detail)
    }
    Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(18.dp), tint = PixelYearTheme.colors.mutedText)
}

/** Un petit bloc qui se touche : pour ce qui n'a ni échelle ni ordre. */
@Composable
internal fun Pill(title: String, detail: String, onOpen: () -> Unit) {
    val action = stringResource(R.string.recap_see_days)
    Column(
        Modifier.clip(ButtonShape).background(PixelYearTheme.colors.surface).clickable(onClickLabel = action, role = Role.Button, onClick = onOpen)
            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(detail, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
}
