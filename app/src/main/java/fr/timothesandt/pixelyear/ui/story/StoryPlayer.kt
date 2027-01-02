package fr.timothesandt.pixelyear.ui.story

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.story.Scene
import fr.timothesandt.pixelyear.story.StoryCheck
import fr.timothesandt.pixelyear.story.Telling
import fr.timothesandt.pixelyear.story.YearStory
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Le temps de lire : 2,5 s, et 0,3 s par mot, entre 6 et 15 s. */
internal fun YearStory.seconds(): Float = (2.5f + 0.3f * words()).coerceIn(6f, 15f)

private fun YearStory.words(): Int = when (this) {
    is YearStory.Classic -> listOfNotNull(topic.title, phrase, topic.note, (topic.scene as? Scene.Words)?.text) + topic.facts.map { it.label } +
        (topic.scene as? Scene.Tiles)?.rows.orEmpty().flatMap { listOf(it.title, it.detail) }
    is YearStory.Written -> listOfNotNull(title, text) + facts.map { it.label }
    is YearStory.Closing -> emptyList()
}.sumOf { text -> text.split(' ').count { it.isNotBlank() } }

internal val YearStory.title: String? get() = when (this) {
    is YearStory.Classic -> topic.title
    is YearStory.Written -> title
    is YearStory.Closing -> null
}

/** Ce que l'écran garde d'une story à l'autre, et d'une rotation à l'autre. */
internal interface StoryControls {
    val index: Int

    /** Arrêtée par la personne, ou par un passage ailleurs. */
    val paused: Boolean
    val clock: StoryClock

    /** À travers les stories, sans dépasser la première ni la dernière. */
    fun move(by: Int)
    fun pause(stop: Boolean)
}

/**
 * Les stories plein écran. Toucher à droite avance, à gauche revient, maintenir arrête le temps et les animations. Les liens et
 * les boutons passent avant ces zones.
 */
@Composable
internal fun StoryPlayer(telling: Telling, correctedFrom: LocalDate?, recap: YearRecap, about: RecapScope, controls: StoryControls, comfort: StoryComfort, more: StoryMore, onDetail: () -> Unit, onPage: (() -> Unit)?, onClose: () -> Unit) {
    val stories = telling.stories
    val story = stories[controls.index]
    val last = controls.index == stories.lastIndex
    val clock = controls.clock
    val colors = colorsOf(story)
    val scroll = key(story.key) { rememberScrollState() }
    var held by remember { mutableStateOf(false) }
    val seconds = remember(story) { story.seconds() }
    val still = comfort.still || comfort.spoken
    // Une story plus haute que l'écran se fait défiler : elle attend qu'on ait fini.
    val waits = last || scroll.maxValue > 0
    // Elle n'a pas de bouton pour reprendre : arrêtée en plein milieu, elle resterait à moitié vide.
    if (waits && controls.paused) LaunchedEffect(clock) { clock.settle() }
    val settled by remember(clock) { derivedStateOf { clock.isSettled } }
    if (!still && !controls.paused && !held) {
        LaunchedEffect(story.key, waits, clock) {
            var before = withFrameNanos { it }
            while (if (waits) clock.elapsed < StoryClock.SETTLED else clock.elapsed < seconds) {
                val now = withFrameNanos { it }
                clock.elapsed += (now - before) / 1e9f
                before = now
            }
            if (!waits) controls.move(1)
        }
    }
    // Le geste est installé une fois pour toutes : il doit partir de la story à l'écran, pas de la première.
    val move by rememberUpdatedState(controls::move)
    DarkIcons(colors.ink.luminance() < 0.5f)

    val position = stringResource(R.string.story_position, "${controls.index + 1}", "${stories.size}")
    val (previous, next) = stringResource(R.string.story_previous) to stringResource(R.string.story_next)
    Column(
        Modifier.fillMaxSize().background(colors.background).testTag(STORY)
            .semantics {
                paneTitle = listOfNotNull(position, story.title).joinToString(". ")
                this[StorySettled] = settled
            }
            .taps({ held = it }) { move(it) }
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        Segments(stories.size, controls.index, colors) { if (still || waits) 1f else (clock.elapsed / seconds).coerceIn(0f, 1f) }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (about is RecapScope.Year) stringResource(R.string.story_year, about.title) else about.title,
                Modifier.weight(1f).semantics {
                    contentDescription = position
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(next) { controls.move(1); true }.takeIf { !last },
                        CustomAccessibilityAction(previous) { controls.move(-1); true }.takeIf { controls.index > 0 },
                    )
                },
                color = colors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
            )
            if (!still && !waits) {
                IconButton(onClick = { controls.pause(!controls.paused) }) {
                    Icon(painterResource(if (controls.paused) R.drawable.ic_play else R.drawable.ic_pause), stringResource(if (controls.paused) R.string.story_play else R.string.story_pause), Modifier.size(22.dp), tint = colors.ink)
                }
            }
            if (onPage != null) IconButton(onClick = onPage) { Icon(painterResource(R.drawable.ic_page), stringResource(R.string.story_page), Modifier.size(22.dp), tint = colors.ink) }
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.story_close), Modifier.size(24.dp), tint = colors.ink) }
        }
        if (more.notice != null && controls.index == 0) Notice(more.notice, colors, Modifier.padding(horizontal = 20.dp))
        key(story.key) {
            Tall(scroll, Modifier.weight(1f)) {
                when (story) {
                    is YearStory.Classic -> ClassicStory(story, correctedFrom, recap, clock, colors, onDetail)
                    is YearStory.Written -> WrittenStory(story, correctedFrom, about, controls.index == 0, clock, colors, onDetail)
                    is YearStory.Closing -> ClosingStory(story, telling, recap.ongoing, about, clock, colors, more, onPage) { controls.move(-controls.index) }
                }
            }
        }
        // Toucher un bord de l'écran ne veut rien dire pour un lecteur d'écran.
        if (comfort.spoken) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { controls.move(-1) }, enabled = controls.index > 0) { Text(previous, color = colors.ink) }
                TextButton(onClick = { controls.move(1) }, enabled = !last) { Text(next, color = colors.ink) }
            }
        }
    }
}

/** Pourquoi ces stories ne sont pas celles qu'on attendait, et quoi faire. */
internal class StoryNotice(val text: String, val action: Int? = null, val onAction: () -> Unit = {})

/** Ce que l'écran ajoute aux stories. [actions] et [told] : à la fin seulement. */
internal class StoryMore(val notice: StoryNotice? = null, val actions: List<Pair<Int, () -> Unit>> = emptyList(), val told: List<String> = emptyList())

@Composable
private fun Notice(notice: StoryNotice, colors: StoryColors, modifier: Modifier) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(notice.text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = colors.ink, style = MaterialTheme.typography.bodySmall)
    if (notice.action != null) TextButton(onClick = notice.onAction) { Text(stringResource(notice.action), color = colors.ink, textDecoration = TextDecoration.Underline) }
}

internal const val STORY = "story"

/** Toutes ses animations sont finies. Pour les tests : un dessin encore transparent a déjà son texte. */
internal val StorySettled = SemanticsPropertyKey<Boolean>("StorySettled")

@Composable
private fun colorsOf(story: YearStory): StoryColors = when (story) {
    is YearStory.Written -> moodColors(story.mood)
    // Une citation a la couleur de sa journée : ce sont les mots qui comptent, il n'y a pas d'autre dessin.
    is YearStory.Classic -> (story.topic.scene as? Scene.Words)?.score?.let { moodColors(it) } ?: neutralColors()
    is YearStory.Closing -> neutralColors()
}

/** Le tiers gauche revient, le reste avance. Un appui long ne fait que retenir, et un glissement laisse défiler. */
private fun Modifier.taps(onHold: (Boolean) -> Unit, onMove: (Int) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        // Un bouton ou un lien a déjà pris ce toucher.
        val down = awaitFirstDown(requireUnconsumed = true)
        onHold(true)
        val up = try {
            waitForUpOrCancellation()
        } finally {
            onHold(false)
        }
        if (up != null && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onMove(if (down.position.x < size.width * BACK_SHARE) -1 else 1)
    }
}

private const val BACK_SHARE = 0.3f

/** Les icônes de la barre d'état, de la même encre que la story. */
@Composable
private fun DarkIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, dark) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val (status, navigation) = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = dark
        bars.isAppearanceLightNavigationBars = dark
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
        }
    }
}

@Composable
private fun Segments(count: Int, index: Int, colors: StoryColors, progress: () -> Float) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp).clearAndSetSemantics {},
    horizontalArrangement = Arrangement.spacedBy(if (count > 12) 3.dp else 4.dp),
) {
    repeat(count) { i ->
        Box(
            Modifier.weight(1f).height(4.dp).drawBehind {
                val corner = CornerRadius(size.height / 2)
                drawRoundRect(colors.ink, cornerRadius = corner, alpha = 0.28f)
                val done = if (i < index) 1f else if (i > index) 0f else progress()
                if (done > 0) drawRoundRect(colors.ink, Offset.Zero, Size(size.width * done, size.height), corner)
            },
        )
    }
}

/** Au moins la hauteur de l'écran, et défile si c'est plus. */
@Composable
private fun Tall(scroll: ScrollState, modifier: Modifier, content: @Composable () -> Unit) = BoxWithConstraints(modifier) {
    Column(Modifier.verticalScroll(scroll).heightIn(min = maxHeight).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.SpaceBetween) { content() }
}

@Composable
private fun Title(text: String, clock: StoryClock, colors: StoryColors, size: Int = 32) =
    Text(text, Modifier.rises(clock, 0f).semantics { heading() }, color = colors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineLarge.copy(fontSize = size.sp, lineHeight = (size * 1.15f).sp))

@Composable
private fun ClassicStory(story: YearStory.Classic, correctedFrom: LocalDate?, recap: YearRecap, clock: StoryClock, colors: StoryColors, onDetail: () -> Unit) {
    val topic = story.topic
    val quote = topic.scene is Scene.Words
    Column(Modifier.padding(top = if (quote) 110.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // Une citation se suffit : d'où elle vient est écrit dessous.
        if (!quote) Title(topic.title, clock, colors)
        SceneView(topic.scene, recap, clock, colors)
        // Une phrase longue, celle de l'IA du téléphone, redit déjà ces chiffres : les deux ne tiendraient pas.
        val long = story.phrase != null && story.phrase.length > StoryCheck.LONGEST_PHRASE
        if (topic.facts.isNotEmpty() && !long) Facts(topic.facts, clock, colors)
        topic.note?.let { Text(it, Modifier.rises(clock, 1.8f), color = colors.muted, style = MaterialTheme.typography.bodyMedium) }
    }
    Column(Modifier.padding(top = 20.dp).rises(clock, 2f)) {
        story.phrase?.let { AiPhrase(it, colors.ink, MaterialTheme.typography.titleMedium.fontSize.value) }
        if (story.phrase != null && correctedFrom != null) Corrected(correctedFrom, colors.muted, Modifier.padding(top = 4.dp))
        if (topic.dates.isNotEmpty()) StoryLink(stringResource(R.string.story_detail), colors, onDetail)
    }
}

@Composable
private fun WrittenStory(story: YearStory.Written, correctedFrom: LocalDate?, about: RecapScope, first: Boolean, clock: StoryClock, colors: StoryColors, onDetail: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // La première ouvre l'année, sauf si elle a son propre chiffre.
        val figure = story.figure?.fact
        if (first && figure == null) Opening(about, 130, colors, Modifier.padding(top = 24.dp).rises(clock, 0.1f))
        story.title?.let { Title(it, clock, colors, 36) }
        figure?.let { Big(it.value, it.label, clock, colors) }
        Text(emphasized(story.text), Modifier.rises(clock, 0.8f), color = colors.ink, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 29.sp))
        if (story.facts.isNotEmpty()) Facts(story.facts, clock, colors)
    }
    Column(Modifier.padding(top = 20.dp).rises(clock, 1.8f)) {
        Text(stringResource(R.string.story_by_ai), color = colors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        if (correctedFrom != null) Corrected(correctedFrom, colors.ink, Modifier.padding(top = 4.dp))
        StoryLink(sourceOf(story), colors, onDetail)
    }
}

/** Un texte corrigé à la main ne suit plus les journées : sa date dit de quand sont ses chiffres. */
@Composable
internal fun Corrected(from: LocalDate, color: Color, modifier: Modifier = Modifier) =
    Text(stringResource(R.string.story_corrected, "${from.dayAndMonth()} ${from.year}"), modifier, color = color, style = MaterialTheme.typography.bodySmall)

/** « D'après 37 jours avec « Sport » ». */
@Composable
internal fun sourceOf(story: YearStory.Written): String {
    val (words, figures) = story.support.partition { it.words != null }
    val texts = pluralStringResource(R.plurals.story_source_texts, words.size, words.size)
    if (figures.isEmpty()) return stringResource(R.string.story_source_only, words.singleOrNull()?.let { stringResource(R.string.story_source_one, it.words?.head.orEmpty().replaceFirstChar(Char::lowercase).let { head -> if (head.startsWith("du ")) head else "du $head" }) } ?: texts)
    val count = figures.flatMap { it.dates }.distinct().size
    val about = figures.singleOrNull()?.about
    val days = pluralStringResource(R.plurals.story_source, count, count) + about?.let { " $it" }.orEmpty()
    return if (words.isEmpty()) days else stringResource(R.string.story_source_both, days, texts)
}

/** Le nom de la période, en grand. Une année tient en chiffres de pixels, pas « Depuis le début ». */
@Composable
private fun Opening(about: RecapScope, size: Int, colors: StoryColors, modifier: Modifier) {
    if (about is RecapScope.Year) PixelText(about.title, size.dp, colors.ink, modifier) else Text(about.title, modifier, color = colors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.displaySmall)
}

private fun endOf(about: RecapScope, ongoing: Boolean): Int = when {
    about is RecapScope.All -> R.string.story_end_all
    about is RecapScope.Month -> if (ongoing) R.string.story_end_month_ongoing else R.string.story_end_month
    ongoing -> R.string.story_end_ongoing
    else -> R.string.story_end
}

@Composable
private fun ClosingStory(story: YearStory.Closing, telling: Telling, ongoing: Boolean, about: RecapScope, clock: StoryClock, colors: StoryColors, more: StoryMore, onPage: (() -> Unit)?, onAgain: () -> Unit) {
    Column(Modifier.padding(top = 96.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Opening(about, 96, colors, Modifier.rises(clock, 0f))
        Title(story.question ?: stringResource(endOf(about, ongoing)), clock, colors, 34)
        if (telling.unusable != null) Text(stringResource(R.string.story_unusable), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
    }
    Column(Modifier.padding(top = 32.dp).rises(clock, 0.5f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onPage != null) BigButton(stringResource(R.string.story_page), onPage)
        BigButton(stringResource(R.string.story_again), onAgain, colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text))
        more.notice?.let { Notice(it, colors, Modifier) }
        if (more.actions.isNotEmpty()) FlowRow { more.actions.forEach { (label, act) -> TextButton(onClick = act) { Text(stringResource(label), color = colors.ink) } } }
        more.told.forEach { Text(it, color = colors.muted, style = MaterialTheme.typography.bodySmall) }
        Text(stringResource(if (story.byAi) R.string.story_warning else R.string.story_no_ai), Modifier.padding(top = 6.dp), color = colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StoryLink(text: String, colors: StoryColors, onClick: () -> Unit) = Box(Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
    Text(text, color = colors.ink, textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodyMedium)
}

/** Une phrase écrite par une IA : toujours avec son étiquette, pour qu'on sache qui parle. */
@Composable
internal fun AiPhrase(text: String, ink: Color, size: Float, modifier: Modifier = Modifier) {
    val spoken = stringResource(R.string.story_ai_phrase, text.replace("**", ""))
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.story_ai), Modifier.padding(top = 3.dp).border(1.5.dp, ink, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp),
            color = ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
        )
        Text(emphasized(text), Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleMedium.copy(fontSize = size.sp))
    }
}

/** Les mots entre ** en gras. */
internal fun emphasized(text: String): AnnotatedString = buildAnnotatedString {
    text.split("**").forEachIndexed { i, part -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part) }
}
