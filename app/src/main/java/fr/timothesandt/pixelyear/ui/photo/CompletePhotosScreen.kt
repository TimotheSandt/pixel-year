package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.IncompleteMedia
import fr.timothesandt.pixelyear.data.SearchReason
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.photo.MediaStoreLibrary
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.rangeLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Retrouver dans la galerie les originaux des photos ajoutées avant que l'app garde leurs informations. */
@Composable
fun CompletePhotosScreen(today: LocalDate, onPick: (file: String) -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val completer = app.photoCompleter
    val loaded by remember { completer.remaining }.collectAsStateWithLifecycle(null)
    val progress by completer.progress.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var access by remember { mutableStateOf(app.photoLibrary.access()) }
    var places by remember { mutableStateOf(app.photoLibrary.showsPlaces()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = app.photoLibrary.access()
        places = app.photoLibrary.showsPlaces()
    }
    // Ouvert une fois, il n'a plus à être proposé ailleurs.
    LaunchedEffect(Unit) { completer.markOffered() }
    // Une version précédente cherchait moins bien et ne disait pas pourquoi : on recommence une fois pour elles.
    val outdated = loaded.orEmpty().any { it.state == SearchState.NOT_FOUND && it.reason == null }
    LaunchedEffect(outdated) { if (outdated && access == PhotoAccess.FULL && places) completer.start(again = true) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = app.photoLibrary.access()
        places = app.photoLibrary.showsPlaces()
        if (access != PhotoAccess.DENIED) completer.start()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.complete_title, onBack)
        val all = loaded ?: return@Column
        val waiting = all.count { it.state == null }
        val toChoose = all.filter { it.state == SearchState.TO_CHOOSE }
        val notFound = all.filter { it.state == SearchState.NOT_FOUND }
        val ignored = all.filter { it.state == SearchState.IGNORED }
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            UndoChoice()
            val running = progress
            when {
                running != null -> {
                    Text(
                        stringResource(R.string.complete_running, "${running.done + 1}", "${running.total}"),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator({ running.done.toFloat() / running.total }, Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
                    Muted(stringResource(R.string.complete_running_detail))
                    TextButton(onClick = completer::cancel) { Text(stringResource(R.string.complete_pause)) }
                }
                waiting > 0 -> {
                    Text(pluralStringResource(R.plurals.complete_waiting, waiting, waiting), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.complete_why), style = MaterialTheme.typography.bodyMedium)
                    val ready = access == PhotoAccess.FULL && places
                    if (!ready) Muted(stringResource(R.string.complete_access))
                    BigButton(stringResource(R.string.complete_start), { if (ready) completer.start() else ask.launch(MediaStoreLibrary.PERMISSIONS) })
                }
                toChoose.isEmpty() && notFound.isEmpty() && ignored.isEmpty() -> Text(stringResource(R.string.complete_done), style = MaterialTheme.typography.bodyLarge)
            }
            if (access == PhotoAccess.PARTIAL) Muted(stringResource(R.string.complete_partial))
            toChoose.firstOrNull()?.let { media ->
                Choice(
                    media, toChoose.size, today,
                    onChoose = { address -> scope.launch { completer.choose(media.file, address) } },
                    onNone = { scope.launch { completer.reject(media) } },
                )
            }
            if (running == null) {
                if (notFound.isNotEmpty()) {
                    Text(
                        pluralStringResource(R.plurals.complete_not_found, notFound.size, notFound.size),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Muted(stringResource(R.string.complete_not_found_detail))
                    notFound.forEach { media ->
                        NotFound(media, today, { onPick(media.file) }) {
                            TextButton(onClick = { scope.launch { completer.ignore(media.file) } }, contentPadding = FLUSH) { Text(stringResource(R.string.complete_leave)) }
                        }
                    }
                    if (access != PhotoAccess.DENIED) {
                        BigButton(
                            stringResource(R.string.complete_again),
                            { completer.start(again = true) },
                            colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
                        )
                    }
                    if (notFound.size > 1) {
                        TextButton(onClick = { scope.launch { completer.ignoreNotFound() } }) { Text(stringResource(R.string.complete_leave_all)) }
                    }
                }
                if (ignored.isNotEmpty()) {
                    Text(stringResource(R.string.complete_left), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    ignored.forEach { media -> NotFound(media, today, { onPick(media.file) }) }
                }
            }
        }
    }
}

/** Une photo dont l'original manque : laquelle, pourquoi, et quoi faire. */
@Composable
private fun NotFound(media: IncompleteMedia, today: LocalDate, onPick: () -> Unit, other: @Composable () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val days = media.days(today)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Photo(
            rememberImage(media.file, THUMBNAIL_SIDE) { app.photos.load(media.file, it) },
            ContentScale.Crop,
            Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.surface),
        )
        Column(Modifier.weight(1f)) {
            Text(days, style = MaterialTheme.typography.bodyLarge)
            if (media.state == SearchState.NOT_FOUND) media.reason?.let { Muted(stringResource(it.text)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                val choose = stringResource(R.string.complete_pick)
                TextButton(onClick = onPick, Modifier.semantics { contentDescription = "$choose, $days" }, contentPadding = FLUSH) { Text(choose) }
                other()
            }
        }
    }
}

private val SearchReason.text: Int
    get() = when (this) {
        SearchReason.NO_PHOTO -> R.string.complete_reason_none
        SearchReason.NO_SAME_SHAPE -> R.string.complete_reason_shape
        SearchReason.NO_LOOKALIKE -> R.string.complete_reason_lookalike
        SearchReason.PARTIAL_ACCESS -> R.string.complete_reason_partial
        SearchReason.UNREADABLE -> R.string.complete_reason_unreadable
        SearchReason.REJECTED -> R.string.complete_reason_rejected
    }

/** La journée ou la période de la photo. */
@Composable
internal fun IncompleteMedia.days(today: LocalDate): String =
    if (first == last) "${first.dayAndMonth()} ${first.year}" else rangeLabel(first, last, today.year)

/** Juste après un choix, pour y revenir. [only] : seulement s'il concerne cette photo. */
@Composable
internal fun UndoChoice(only: String? = null, modifier: Modifier = Modifier, color: Color = PixelYearTheme.colors.text) {
    val completer = (LocalContext.current.applicationContext as PixelYearApplication).photoCompleter
    val choice by completer.lastChoice.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val last = choice?.takeIf { only == null || it.to == only } ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.complete_chosen),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = color,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { scope.launch { completer.undo(last) } }, colors = ButtonDefaults.textButtonColors(contentColor = color)) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
internal fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

/** La copie gardée par l'app à côté des photos qui lui ressemblent. */
@Composable
private fun Choice(media: IncompleteMedia, left: Int, today: LocalDate, onChoose: (String) -> Unit, onNone: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val days = media.days(today)
    Text(pluralStringResource(R.plurals.complete_choose, left, left), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.complete_choose_detail), style = MaterialTheme.typography.bodyMedium)
    Side(media.file, stringResource(R.string.complete_copy, days)) { app.photos.load(media.file, it) }
    media.candidates.orEmpty().lines().filter { it.isNotEmpty() }.withIndex().chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { (index, address) ->
                Column(Modifier.weight(1f)) {
                    Side(address, stringResource(R.string.complete_candidate, index + 1)) { app.photos.loadOriginal(address, it) }
                    TextButton(onClick = { onChoose(address) }) { Text(stringResource(R.string.complete_this_one)) }
                }
            }
            if (row.size == 1) Column(Modifier.weight(1f)) {}
        }
    }
    TextButton(onClick = onNone) { Text(stringResource(R.string.complete_none)) }
}

@Composable
internal fun Side(key: String, label: String, load: suspend (Int) -> Bitmap?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Muted(label)
        Photo(
            rememberImage(key, SIDE, load),
            ContentScale.Fit,
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.surface)
                .semantics { contentDescription = label },
        )
    }
}

private const val SIDE = 900

/** Le texte du bouton s'aligne avec celui au-dessus. */
private val FLUSH = PaddingValues(horizontal = 0.dp, vertical = 8.dp)
private const val THUMBNAIL_SIDE = 300
