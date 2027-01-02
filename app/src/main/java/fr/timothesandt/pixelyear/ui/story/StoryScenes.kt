package fr.timothesandt.pixelyear.ui.story

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.YearCalendar
import fr.timothesandt.pixelyear.story.Fact
import fr.timothesandt.pixelyear.story.Scene
import fr.timothesandt.pixelyear.story.label
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.Thumbnail
import fr.timothesandt.pixelyear.ui.recap.isLargeText
import fr.timothesandt.pixelyear.ui.recap.monthName
import fr.timothesandt.pixelyear.ui.recap.scoreColor
import fr.timothesandt.pixelyear.ui.recap.spoken
import fr.timothesandt.pixelyear.ui.shortDayAndMonth
import fr.timothesandt.pixelyear.ui.theme.Jersey10
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.YearMonth
import kotlin.math.ceil

/** Le fond d'une story et ce qui s'écrit dessus. */
internal data class StoryColors(val background: Color, val ink: Color, val muted: Color, val line: Color)

@Composable
internal fun neutralColors() = PixelYearTheme.colors.let { StoryColors(it.background, it.text, it.mutedText, it.line) }

/** Sur la couleur d'une note, une seule encre se lit : pas de gris. */
@Composable
internal fun moodColors(score: Int) = scoreColors(score).let { StoryColors(it.background, it.ink, it.ink, it.ink.copy(alpha = 0.4f)) }

/** En gros pixels. Comme une note, sa taille ne suit pas celle du texte : déjà grande, elle serait coupée. */
@Composable
internal fun PixelText(text: String, size: Dp, color: Color, modifier: Modifier = Modifier) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(text, modifier, color = color, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = Jersey10, fontSize = fontSize, lineHeight = fontSize * 0.8f))
}

/** Ce que l'app dessine, animé une fois. */
@Composable
internal fun SceneView(scene: Scene, recap: YearRecap, clock: StoryClock, colors: StoryColors) = when (scene) {
    is Scene.Pixels -> scene.month?.let { MonthPixels(scene.average, it, recap, clock, colors) } ?: Pixels(scene, recap, clock, colors)
    is Scene.Years -> Years(scene, clock, colors)
    is Scene.Months -> Months(scene, clock, colors)
    is Scene.Big -> Big(scene.value, scene.label, clock, colors)
    is Scene.Run -> Run(scene, clock, colors)
    is Scene.Versus -> Versus(scene, clock, colors)
    is Scene.Tiles -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { scene.rows.forEachIndexed { i, row -> TileRow(row, Modifier.rises(clock, 0.2f + i * 0.2f), colors) } }
    is Scene.Bars -> Bars(scene, clock, colors)
    is Scene.Photos -> Pile(scene, clock)
    is Scene.Words -> Words(scene, clock, colors)
}

private const val PIXEL_COLUMNS = 23

@Composable
private fun Pixels(scene: Scene.Pixels, recap: YearRecap, clock: StoryClock, colors: StoryColors) {
    val data = recap.data
    val empty = PixelYearTheme.colors.futureDay
    val days = remember(recap) { YearCalendar.wholeYear(recap.year).days.map { date -> data?.scoreOf(date)?.takeIf { date <= recap.lastDay }?.let(::scoreColor) ?: empty } }
    val rows = ceil(days.size / PIXEL_COLUMNS.toFloat()).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val description = stringResource(R.string.story_pixels, recap.year)
        Canvas(Modifier.fillMaxWidth().aspectRatio(PIXEL_COLUMNS / rows.toFloat()).semantics { contentDescription = description }) {
            val cell = size.width / PIXEL_COLUMNS
            val side = cell - 3.dp.toPx()
            days.forEachIndexed { i, color ->
                val shown = clock.progress(0.1f + i * 0.005f, 0.35f)
                if (shown <= 0f) return@forEachIndexed
                val inset = side * (1 - shown) / 2
                drawRoundRect(color, Offset(i % PIXEL_COLUMNS * cell + inset, i / PIXEL_COLUMNS * cell + inset), Size(side * shown, side * shown), CornerRadius(3.dp.toPx()), alpha = shown)
            }
        }
        Average(scene.average, clock, colors)
    }
}

@Composable
private fun Average(average: Int, clock: StoryClock, colors: StoryColors) = Row(Modifier.rises(clock, 1.6f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    PixelText(Score.format(average), 76.dp, colors.ink)
    Text(stringResource(R.string.story_average), Modifier.padding(bottom = 6.dp), color = colors.muted, style = MaterialTheme.typography.bodyLarge)
}

/** Le mois en semaines, du lundi au dimanche, comme un calendrier. */
@Composable
private fun MonthPixels(average: Int, month: YearMonth, recap: YearRecap, clock: StoryClock, colors: StoryColors) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val empty = PixelYearTheme.colors.futureDay
    val days = remember(recap, month) { (1..month.lengthOfMonth()).map { recap.data?.scoreOf(month.atDay(it))?.let(::scoreColor) ?: empty } }
    val offset = month.atDay(1).dayOfWeek.value - 1
    val rows = ceil((offset + days.size) / 7f).toInt()
    val description = RecapScope.Month(month).title
    Canvas(Modifier.fillMaxWidth().aspectRatio(7 / rows.toFloat()).semantics { contentDescription = description }) {
        val cell = size.width / 7
        val side = cell - 6.dp.toPx()
        days.forEachIndexed { i, color ->
            val shown = clock.progress(0.1f + i * 0.04f, 0.35f)
            if (shown <= 0f) return@forEachIndexed
            val inset = side * (1 - shown) / 2
            drawRoundRect(color, Offset((i + offset) % 7 * cell + inset, (i + offset) / 7 * cell + inset), Size(side * shown, side * shown), CornerRadius(6.dp.toPx()), alpha = shown)
        }
    }
    Average(average, clock, colors)
}

/** Une bande par année, de haut en bas, et dans chacune les jours colonne par colonne. Plus il y a d'années, plus la bande est basse. */
@Composable
private fun Years(scene: Scene.Years, clock: StoryClock, colors: StoryColors) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val empty = PixelYearTheme.colors.futureDay
    val lines = if (scene.rows.size <= 4) 10 else if (scene.rows.size <= 12) 5 else 3
    val columns = ceil(366f / lines).toInt()
    val tints = remember(scene) { scene.rows.map { row -> row.days.map { it?.let(::scoreColor) ?: empty } } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        scene.rows.forEachIndexed { i, row ->
            Row(Modifier.spoken("${row.year}, ${row.days.count { it != null }}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelText("${row.year}", 24.dp, colors.ink, Modifier.width(42.dp).rises(clock, 0.1f + i * 0.12f))
                Canvas(Modifier.weight(1f).aspectRatio(columns / lines.toFloat())) {
                    val shown = clock.progress(0.2f + i * 0.12f, 0.5f)
                    if (shown <= 0f) return@Canvas
                    val cell = size.width / columns
                    val side = cell * 0.8f
                    tints[i].forEachIndexed { day, color -> drawRect(color, Offset(day / lines * cell, day % lines * cell), Size(side, side), alpha = shown) }
                }
            }
        }
    }
    Average(scene.average, clock, colors)
}

/** Des colonnes depuis zéro : un petit écart reste petit. */
@Composable
private fun Months(scene: Scene.Months, clock: StoryClock, colors: StoryColors) = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val most = scene.months.maxOf { it.average }.coerceAtLeast(1)
    val spoken = scene.months.joinToString { "${monthName(it.month)} ${Score.format(it.average)}" }
    Row(Modifier.fillMaxWidth().spoken(spoken), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        (1..12).forEach { month ->
            val average = scene.months.find { it.month == month }?.average
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (average != null) PixelText(Score.format(average), 21.dp, colors.ink, Modifier.rises(clock, 0.5f + month * 0.08f))
                Spacer(
                    Modifier.fillMaxWidth().height(if (average == null) 2.dp else (190.dp * (average / most.toFloat())).coerceAtLeast(4.dp)).grows(clock, 0.2f + month * 0.08f, upward = true)
                        .background(average?.let(::scoreColor) ?: colors.line, PixelShape),
                )
                FixedText(monthName(month).take(1).uppercase(), 13.dp, colors.muted)
            }
        }
    }
    if (scene.seasons.isNotEmpty()) {
        scene.seasons.chunked(if (isLargeText) 2 else 4).forEachIndexed { line, seasons ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                seasons.forEachIndexed { i, season -> ScoreBox(season.average, label(season.key), Modifier.weight(1f).pops(clock, 1.4f + (line * 2 + i) * 0.12f)) }
            }
        }
    }
}

/** Un texte sous un dessin étroit, qui ne grossit pas au point d'être coupé. */
@Composable
private fun FixedText(text: String, size: Dp, color: Color) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(text, color = color, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall.copy(fontSize = fontSize, lineHeight = fontSize * 1.3f))
}

@Composable
private fun ScoreBox(score: Int, name: String, modifier: Modifier, spoken: String = name) {
    val colors = scoreColors(score)
    Column(modifier.background(colors.background, RoundedCornerShape(8.dp)).padding(vertical = 9.dp, horizontal = 2.dp).clearAndSetSemantics { contentDescription = "$spoken, ${Score.format(score)}" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PixelText(Score.format(score), 34.dp, colors.ink)
        Text(name, color = colors.ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun Big(value: String, label: String, clock: StoryClock, colors: StoryColors) {
    val (word, line) = value to label.replace('\n', ' ')
    Column(Modifier.spoken("$word $line")) {
        BoxWithConstraints {
            // « 11,5 » est plus large que « 7 ».
            PixelText(word, min(150.dp, maxWidth / (word.length.coerceAtLeast(2) * 0.42f)), colors.ink, Modifier.rises(clock, 0.3f))
        }
        Text(line, Modifier.rises(clock, 0.6f).padding(top = 8.dp), color = colors.ink, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Run(scene: Scene.Run, clock: StoryClock, colors: StoryColors) = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val count = scene.days.size + scene.more
    Row(Modifier.rises(clock, 0.1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PixelText("$count", 130.dp, colors.ink)
        Text(stringResource(R.string.story_run), Modifier.weight(1f).padding(bottom = 8.dp), color = colors.ink, style = MaterialTheme.typography.titleLarge)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Une longue série se serre, pour tenir sans défiler.
        val columns = if (scene.days.size > 9 && !isLargeText) 4 else 3
        scene.days.chunked(columns).forEachIndexed { line, days ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                days.forEachIndexed { i, day -> ScoreBox(day.score, if (columns == 3) day.date.dayAndMonth() else day.date.shortDayAndMonth(), Modifier.weight(1f).pops(clock, 0.5f + (line * columns + i) * 0.12f), day.date.dayAndMonth()) }
                repeat(columns - days.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (scene.more > 0) Text(stringResource(R.string.story_run_more, "${scene.more}"), Modifier.rises(clock, 2f), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Versus(scene: Scene.Versus, clock: StoryClock, colors: StoryColors) {
    val most = maxOf(scene.first.score, scene.second.score, 1)
    val sides = listOf(scene.first, scene.second)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            sides.forEachIndexed { i, side ->
                val tint = scoreColors(side.score)
                val tall = (230.dp * (side.score / most.toFloat())).coerceAtLeast(56.dp)
                BoxWithConstraints(Modifier.weight(1f).spoken("${side.label} : ${Score.format(side.score)}"), contentAlignment = Alignment.Center) {
                    Spacer(Modifier.fillMaxWidth().height(tall).grows(clock, 0.3f + i * 0.35f, upward = true).background(tint.background, RoundedCornerShape(10.dp)))
                    PixelText(Score.format(side.score), min(tall * 0.8f, maxWidth * 0.66f), tint.ink, Modifier.rises(clock, 0.8f + i * 0.35f))
                }
            }
        }
        // À part : sur deux lignes d'un seul côté, ils décaleraient le pied des colonnes. Déjà lus avec elles.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            sides.forEachIndexed { i, side -> Text(side.label, Modifier.weight(1f).rises(clock, 0.9f + i * 0.35f), color = colors.ink, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
internal fun TileRow(row: Scene.Tile, modifier: Modifier, colors: StoryColors) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    ScoreTile(row.score, 60.dp, 38.dp)
    Column(Modifier.weight(1f).heightIn(min = 60.dp), verticalArrangement = Arrangement.Center) {
        Text(row.title, color = colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(row.detail, color = colors.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Bars(scene: Scene.Bars, clock: StoryClock, colors: StoryColors) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    // Une semaine tient en grand ; dix années, non.
    val (tall, size) = if (scene.rows.size > 7) 30.dp to 24.dp else 46.dp to 32.dp
    scene.rows.forEachIndexed { i, row ->
        val tint = if (row.score == null) PixelYearTheme.colors.let { it.mutedText to it.background } else scoreColors(row.score).let { it.background to it.ink }
        val bar = @Composable { modifier: Modifier ->
            Box(modifier, contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth(row.share.coerceIn(0.2f, 1f)), contentAlignment = Alignment.CenterEnd) {
                    Spacer(Modifier.fillMaxWidth().height(tall).grows(clock, 0.2f + i * 0.12f, upward = false).background(tint.first, RoundedCornerShape(8.dp)))
                    PixelText(row.value, size, tint.second, Modifier.padding(end = 12.dp).rises(clock, 0.6f + i * 0.12f))
                }
            }
        }
        val name = @Composable { modifier: Modifier -> Text(row.name, modifier, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
        if (isLargeText) {
            Column(Modifier.spoken("${row.name}, ${row.value}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                name(Modifier)
                bar(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.spoken("${row.name}, ${row.value}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                name(Modifier.width(96.dp))
                bar(Modifier.weight(1f))
            }
        }
    }
}

/** Trois photos posées l'une après l'autre. */
@Composable
private fun Pile(scene: Scene.Photos, clock: StoryClock) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val side = min(maxWidth * 0.47f, 200.dp)
    val places = listOf(Triple(maxWidth - side - 20.dp, 0.dp, 5f), Triple(16.dp, side * 0.55f, -5f), Triple(maxWidth - side - 32.dp, side * 1.15f, 3f))
    val shown = scene.photos.take(places.size)
    Box(Modifier.fillMaxWidth().height(side * (1f + 0.6f * (shown.size - 1)) + 24.dp)) {
        shown.forEachIndexed { i, (photo, date) ->
            val (x, y, angle) = places[i]
            val description = stringResource(if (photo.duration != null) R.string.recap_video else R.string.recap_photo, date.dayAndMonth())
            Box(Modifier.offset(x, y + 8.dp).falls(clock, 0.2f + i * 0.5f, angle).background(Color.White, RoundedCornerShape(12.dp)).border(1.dp, PixelYearTheme.colors.line, RoundedCornerShape(12.dp)).padding(6.dp)) {
                Thumbnail(ShownPhoto(photo), side - 12.dp, Modifier.semantics { contentDescription = description })
            }
        }
    }
}

/** Les mots de la personne, un par un, à leur place dès le départ : le texte ne saute pas. */
@Composable
private fun Words(scene: Scene.Words, clock: StoryClock, colors: StoryColors) {
    val words = remember(scene.text) { "« ${scene.text} »".split(' ') }
    val step = (2.2f / words.size).coerceAtMost(0.16f)
    val shown by remember(clock, words) { derivedStateOf { clock.count(0.2f, step).coerceAtMost(words.size) } }
    val size = if (scene.text.length > 130) 24.sp else 32.sp
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            buildAnnotatedString {
                append(words.take(shown).joinToString(" "))
                withStyle(SpanStyle(color = Color.Transparent)) { append(words.drop(shown).joinToString(" ", if (shown in 1..<words.size) " " else "")) }
            },
            Modifier.semantics { contentDescription = "« ${scene.text} »" },
            color = colors.ink, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = size, lineHeight = size * 1.3f),
        )
        Text(scene.from + scene.score?.let { " · ${Score.format(it)}" }.orEmpty(), Modifier.rises(clock, 1.2f), color = colors.ink, style = MaterialTheme.typography.titleMedium)
    }
}

/** Les faits secondaires : un chiffre, ce qu'il compte, et un trait entre deux. */
@Composable
internal fun Facts(facts: List<Fact>, clock: StoryClock, colors: StoryColors, from: Float = 1.2f) = Column {
    facts.forEachIndexed { i, fact ->
        Column(Modifier.rises(clock, from + i * 0.2f).spoken("${fact.value} ${fact.label}")) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            val (number, label) = @Composable { PixelText(fact.value, 34.dp, colors.ink) } to @Composable { modifier: Modifier -> Text(fact.label, modifier, color = colors.ink, style = MaterialTheme.typography.bodyLarge) }
            // Une valeur longue, comme « septembre », laisserait trop peu de place à côté.
            if (isLargeText || fact.value.length > 7) {
                Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    number()
                    label(Modifier)
                }
            } else {
                Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.widthIn(min = 62.dp)) { number() }
                    label(Modifier.weight(1f))
                }
            }
        }
    }
}
