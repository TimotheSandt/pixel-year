@file:OptIn(ExperimentalMaterial3Api::class)

package fr.timothesandt.pixelyear.ui.photo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.photo.MediaDescription
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.place.AddressButton
import fr.timothesandt.pixelyear.ui.place.rememberPlaceLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.text.NumberFormat
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Ce que l'original de [photo] disait de lui : l'essentiel, puis tout sur demande. Glisser vers le bas ferme. */
@Composable
fun MediaInfoSheet(model: PhotoViewModel, photo: ShownPhoto, onClose: () -> Unit) {
    val loaded by produceState<MediaDescription?>(null, photo.key) { value = model.describe(photo) }
    var all by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = PixelYearTheme.colors.background,
        contentColor = PixelYearTheme.colors.text,
    ) {
        val description = loaded ?: return@ModalBottomSheet
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(if (all) R.string.info_all else R.string.info_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                if (all) Everything(description.info) else Essentials(description, photo)
                TextButton(onClick = { all = !all }, Modifier.padding(bottom = 8.dp)) {
                    Text(stringResource(if (all) R.string.info_essential else R.string.info_all))
                }
            }
        }
    }
}

@Composable
private fun Essentials(description: MediaDescription, photo: ShownPhoto) {
    val info = description.info
    val isVideo = photo.isVideo
    info.shownDate(ZoneId.systemDefault())?.let { (date, offset) ->
        Line(R.string.info_date, "${date.toLocalDate().fullLabel()} ${date.year}, ${date.toLocalTime().label()}" + offset?.let { " (${zone(it)})" }.orEmpty())
    }
    val original = info.dimensions?.let { size(it) }
    when {
        original != null -> Line(if (isVideo) R.string.info_size else R.string.info_original_size, original)
        !description.complete -> Line(R.string.info_original_size, stringResource(R.string.info_lost))
    }
    description.copy?.let { Line(R.string.info_copy_size, size(it)) }
    info.camera?.let { Line(R.string.info_camera, it) }
    info.lens?.let { Line(R.string.info_lens, it) }
    info.exposure?.let { Line(R.string.info_exposure, it) }
    info.duration?.takeIf { isVideo }?.let { Line(R.string.info_duration, it.clock()) }
    info.videoFormat?.let { Line(R.string.info_video, it) }
    info.fields[MediaInfo.Key.AUDIO_CODEC]?.let { Line(R.string.info_audio, it) }
    info.place?.let { place ->
        val altitude = place.altitude?.let { ", " + stringResource(R.string.info_altitude, it.toInt()) }.orEmpty()
        val label = rememberPlaceLabel(place, null)
        label.title?.let { Line(R.string.info_where, it + label.address?.let { address -> "\n$address" }.orEmpty()) }
        Line(R.string.info_place, place.format() + altitude)
        if (!label.hasAddress) AddressButton(place)
    }
    info.name?.let { Line(R.string.info_file, it + info.size?.let { size -> " (${fileSize(size)})" }.orEmpty()) }
    if (!description.complete) {
        Text(
            stringResource(if (isVideo) R.string.info_before_video else R.string.info_before),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Tous les champs, sous leur nom français quand il est connu. */
@Composable
private fun Everything(info: MediaInfo) {
    val lines = stringArrayResource(R.array.media_field_names)
    val names = remember(lines) { lines.associate { it.substringBefore('|') to it.substringAfter('|') } }
    if (info.fields.isEmpty()) Text(stringResource(R.string.info_nothing), style = MaterialTheme.typography.bodyMedium)
    info.fields.entries.sortedBy { (key) -> (names[key] ?: key).lowercase() }.forEach { (key, value) ->
        Column {
            Line(names[key]?.let { "$it ($key)" } ?: key, value)
            HorizontalDivider(Modifier.padding(top = 8.dp), color = PixelYearTheme.colors.line)
        }
    }
}

@Composable
private fun Line(name: Int, value: String) = Line(stringResource(name), value)

@Composable
private fun Line(name: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(name, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** « 4 000 × 3 000 (12 Mpx) ». */
private fun size(dimensions: Pair<Int, Int>): String {
    val (width, height) = dimensions
    val format = NumberFormat.getIntegerInstance(Locale.FRENCH)
    val megapixels = "%.1f".format(Locale.FRENCH, width.toLong() * height / 1_000_000.0).removeSuffix(",0")
    return "${format.format(width)} × ${format.format(height)} ($megapixels Mpx)"
}

private fun zone(offset: ZoneOffset): String = if (offset == ZoneOffset.UTC) "UTC" else "UTC$offset"
