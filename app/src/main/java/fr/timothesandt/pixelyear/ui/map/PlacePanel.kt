package fr.timothesandt.pixelyear.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.MapContent
import fr.timothesandt.pixelyear.data.MapMedia
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.DayHere
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceGroup
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.photo.mediaCount
import fr.timothesandt.pixelyear.ui.place.PlaceActions
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** Ce qu'on peut changer d'un endroit entier. [others] : avec quoi le réunir ; [onMerge] reçoit le lieu où tout va. */
class PlaceEdit(val onCorrect: () -> Unit, val others: @Composable () -> List<PlaceGroup>, val onMerge: (Place) -> Unit)

/** Les notes données ici. Les photos n'en sont pas : elles restent où elles ont été prises. */
internal val PlaceGroup.notes: List<PlaceTarget>
    get() = traces.filter { it.file == null }.mapNotNull { trace -> trace.date?.let { PlaceTarget(it, trace.momentId) } }.distinct()

/** Tout ce qui s'est passé à un endroit. */
@Composable
fun PlacePanel(
    group: PlaceGroup,
    content: MapContent,
    today: LocalDate,
    edit: PlaceEdit,
    onClose: () -> Unit,
    onOpenDay: (date: LocalDate, rated: Boolean) -> Unit,
    onOpenMedia: (MapMedia) -> Unit,
    modifier: Modifier = Modifier,
) {
    val media = remember(group, content) {
        group.files.mapNotNull { content.media[it] }.sortedWith(compareByDescending<MapMedia> { it.date }.thenBy { it.index })
    }
    Column(modifier) {
        PanelTitle(group, onClose)
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 12.dp, bottom = 16.dp)) {
            item { PanelSummary(group, edit) }
            if (media.isNotEmpty()) {
                item {
                    Column(Modifier.padding(vertical = 8.dp)) { PhotoStrip(media.map { ShownPhoto(it.photo) }) { onOpenMedia(media[it]) } }
                }
            }
            items(group.days, key = { "${it.date}" }) { day ->
                DayHereRow(day, content, today) { onOpenDay(day.date, content.values[day.date] != null) }
            }
            item { Column(Modifier.navigationBarsPadding()) {} }
        }
    }
}

/** Ne défile pas : de quoi fermer reste toujours sous la main. */
@Composable
private fun PanelTitle(group: PlaceGroup, onClose: () -> Unit) {
    val label = groupLabel(group)
    Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(label.title ?: group.place.format(), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            label.address?.let { Muted(it) }
            around(group)?.let { Muted(it) }
        }
        IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.map_close), Modifier.size(20.dp)) }
    }
}

@Composable
private fun PanelSummary(group: PlaceGroup, edit: PlaceEdit) {
    Column {
        Row(
            Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScoreTile(group.average, 52.dp, 34.dp)
            Column {
                val rated = group.days.count { it.score != null }
                Text(
                    group.average?.let { pluralStringResource(R.plurals.map_average, rated, Score.format(it), rated) } ?: stringResource(R.string.map_no_score),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Muted(counts(group))
            }
        }
        if (group.days.size > 1) ScorePixels(group.days)
        // Un nom ne vaut que tout près : pour un rond plus large, il faut zoomer d'abord.
        if (group.spread <= PlaceRules.NAME_RADIUS) {
            PlaceActions(group.place, group.accuracy) { if (group.notes.isNotEmpty()) EditButtons(group, edit) }
        } else {
            Muted(stringResource(R.string.map_zoom_to_edit))
        }
    }
}

/** Les notes d'ici, une par jour, comme dans l'année : de la plus ancienne à la plus récente, autant que la largeur en montre. */
@Composable
private fun ScorePixels(days: List<DayHere>) {
    val none = stringResource(R.string.day_not_rated)
    val description = stringResource(R.string.map_pixels, days.take(SPOKEN).reversed().joinToString(" ; ") { it.score?.let(Score::format) ?: none })
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).clearAndSetSemantics { contentDescription = description }) {
        val count = ((maxWidth + PIXEL_GAP) / (PIXEL + PIXEL_GAP)).toInt()
        Row(horizontalArrangement = Arrangement.spacedBy(PIXEL_GAP)) {
            days.take(count).reversed().forEach { day ->
                Box(Modifier.size(PIXEL).background(day.score?.let { scoreColors(it).background } ?: PixelYearTheme.colors.futureDay, PixelShape))
            }
        }
    }
}

private val PIXEL = 12.dp
private val PIXEL_GAP = 2.dp

/** Au lecteur d'écran, les dernières seulement : la liste des journées suit. */
private const val SPOKEN = 10

@Composable
private fun EditButtons(group: PlaceGroup, edit: PlaceEdit) {
    var merging by rememberSaveable(group.key) { mutableStateOf(false) }
    TextButton(onClick = edit.onCorrect) { Text(stringResource(R.string.place_correct)) }
    TextButton(onClick = { merging = true }) { Text(stringResource(R.string.place_merge)) }
    if (!merging) return
    val others = edit.others()
    AlertDialog(
        onDismissRequest = { merging = false },
        title = { Text(stringResource(R.string.place_merge_title)) },
        text = {
            LazyColumn {
                item { Muted(stringResource(if (others.isEmpty()) R.string.place_merge_none else if (group.files.isEmpty()) R.string.place_merge_detail else R.string.place_merge_detail_photos)) }
                items(others, key = { it.key }) { other ->
                    val far = PlaceRules.distance(other.place, group.place)
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            merging = false
                            edit.onMerge(other.place)
                        }.heightIn(min = 48.dp).padding(vertical = 8.dp),
                    ) {
                        val label = groupLabel(other)
                        Text(label.title ?: other.place.format(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Muted(listOfNotNull(stringResource(R.string.place_merge_far, distanceText(far)), counts(other)).joinToString(" · "))
                    }
                    HorizontalDivider(color = PixelYearTheme.colors.line)
                }
            }
        },
        confirmButton = { TextButton(onClick = { merging = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun distanceText(metres: Double): String = when {
    metres < 1000 -> "${(metres / 10).roundToInt() * 10} m"
    metres < 10_000 -> "%.1f km".format(Locale.FRENCH, metres / 1000)
    else -> "%,d km".format(Locale.FRENCH, (metres / 1000).roundToInt())
}

/** Un lieu montré d'un appui long : ce que c'est, et ce qu'on peut en faire. */
@Composable
fun HeldPanel(place: Place, onApply: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val label = rememberPlaceLabel(place, null, keep = false)
    Column(modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 12.dp).navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(label.title ?: stringResource(R.string.pick_place_nowhere), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Muted(place.format())
            }
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.map_close), Modifier.size(20.dp)) }
        }
        PlaceActions(place, null, keep = false) { TextButton(onClick = onApply) { Text(stringResource(R.string.apply_place)) } }
    }
}

/** Au-delà de quelques rues, seule la ville dit encore vrai. */
@Composable
private fun groupLabel(group: PlaceGroup) = rememberPlaceLabel(group.place, group.accuracy, cityOnly = group.spread > SAME_SPOT)

private const val SAME_SPOT = 500.0

/** « 12 jours · 3 photos ». */
@Composable
private fun counts(group: PlaceGroup): String {
    val days = group.days.size
    val videos = group.files.count(BackupArchive::isVideoName)
    return listOfNotNull(
        if (days == 0) stringResource(R.string.map_no_day) else pluralStringResource(R.plurals.map_days, days, days),
        if (group.files.isEmpty()) null else mediaCount(group.files.size - videos, videos),
    ).joinToString(" · ")
}

/** Dit qu'un rond couvre plus qu'un point : son nom n'est alors que celui de son lieu principal. */
@Composable
private fun around(group: PlaceGroup): String? = when {
    group.spread <= PlaceRules.NAME_RADIUS -> null
    group.spread < 1000 -> stringResource(R.string.map_around_metres, (group.spread / 50).roundToInt() * 50)
    group.spread < 10_000 -> stringResource(R.string.map_around, "%.1f".format(Locale.FRENCH, group.spread / 1000))
    else -> stringResource(R.string.map_around, "${(group.spread / 1000).roundToInt()}")
}

/** Un endroit dans la liste. */
@Composable
fun PlaceRow(group: PlaceGroup, today: LocalDate, onOpen: () -> Unit) {
    val label = groupLabel(group)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(group.average, 48.dp, 30.dp)
        Column(Modifier.weight(1f)) {
            Text(label.title ?: group.place.format(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            label.address?.let { Muted(it) }
            Muted(counts(group))
            group.days.firstOrNull()?.let { Muted(stringResource(R.string.map_last, it.date.label(today))) }
        }
    }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}

@Composable
private fun DayHereRow(day: DayHere, content: MapContent, today: LocalDate, onOpen: () -> Unit) {
    val record = content.records[day.date]
    val moments = record?.moments.orEmpty().filter { it.moment.id in day.moments }.sortedWith(compareBy({ it.moment.afterMidnight }, { it.moment.time }))
    val texts = moments.mapNotNull { it.moment.reason } + listOfNotNull(record?.day?.reason)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.map_open_day), onClick = onOpen).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(day.score, 48.dp, 30.dp)
        Column(Modifier.weight(1f)) {
            Muted(day.date.label(today))
            Text(
                texts.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { day.score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (day.fromMoments) Muted(pluralStringResource(R.plurals.map_from_moments, day.moments.size))
        }
    }
}

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)

private fun LocalDate.label(today: LocalDate): String = if (year == today.year) dayAndMonth() else "${dayAndMonth()} $year"
