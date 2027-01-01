package fr.timothesandt.pixelyear.ui.photo

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.IncompleteMedia
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.PhotoMatch
import fr.timothesandt.pixelyear.photo.MediaStoreLibrary
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Montrer soi-même l'original de la copie [file], dans toute la galerie ouverte sur son jour. Avec [several], passe
 * ensuite à la suivante des introuvables.
 */
@Composable
fun PickOriginalScreen(file: String, several: Boolean, today: LocalDate, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val completer = app.photoCompleter
    val scope = rememberCoroutineScope()
    val loaded by remember { completer.remaining }.collectAsStateWithLifecycle(null)
    var current by rememberSaveable { mutableStateOf(file) }
    var candidate by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val all = loaded ?: return
    val media = all.find { it.file == current }
    // Complétée sans autre à montrer, ou retirée ailleurs. Jugé à l'affichage et non plus tard, dans l'effet : la base
    // peut répondre un instant avant que [current] passe à la suivante, et l'écran se fermerait à tort.
    val finished = media == null && !saving
    LaunchedEffect(finished) { if (finished) onBack() }
    if (media == null) return

    fun choose(address: String, withImage: Boolean) {
        val next = all.filter { several && it.state == SearchState.NOT_FOUND && it.file != media.file }
        saving = true
        failed = false
        scope.launch {
            try {
                completer.choose(media.file, address, withImage)
                candidate = null
                next.firstOrNull()?.let { current = it.file }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }

    val shown = candidate
    // Une par photo : la suivante s'ouvre sur son propre jour. La grille reste derrière la comparaison, à sa place.
    key(media.file) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val library = rememberGallery(app)
            val grid = rememberLazyGridState()
            if (shown == null) {
                BackHeader(R.string.complete_pick, onBack)
                Gallery(media, library, grid, today) { candidate = it }
            } else {
                BackHandler { candidate = null }
                BackHeader(R.string.complete_compare, { candidate = null })
                Comparison(media, shown, today, saving, failed, { choose(shown, it) }) { candidate = null }
            }
        }
    }
}

/** Toutes les photos qu'on peut voir, par jour, de la plus récente à la plus ancienne. */
private class Gallery(val access: PhotoAccess, val days: List<Pair<LocalDate, List<LibraryPhoto>>>?)

@Composable
private fun rememberGallery(app: PixelYearApplication): Gallery {
    var visits by remember { mutableIntStateOf(0) }
    // L'accès se change aussi dans les réglages d'Android.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visits++ }
    val gallery by produceState(Gallery(app.photoLibrary.access(), null), visits) {
        val access = app.photoLibrary.access()
        val photos = app.photoLibrary.between(Instant.EPOCH, Instant.ofEpochSecond(FAR)).filter { it.duration == null }
        val zone = ZoneId.systemDefault()
        value = Gallery(access, photos.sortedByDescending { it.moment }.groupBy { it.moment.atZone(zone).toLocalDate() }.toList())
    }
    return gallery
}

@Composable
private fun Gallery(
    media: IncompleteMedia,
    gallery: Gallery,
    grid: LazyGridState,
    today: LocalDate,
    onChoose: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let { uri -> onChoose(uri.toString()) } }
    val days = gallery.days
    var placed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(days != null) {
        if (days.isNullOrEmpty() || placed) return@LaunchedEffect
        grid.scrollToItem(positionOf(days, media.last))
        placed = true
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        UndoChoice()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Photo(
                rememberImage(media.file, COPY_SIDE) { app.photos.load(media.file, it) },
                ContentScale.Fit,
                Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.surface),
            )
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.complete_copy, media.days(today)), style = MaterialTheme.typography.titleMedium)
                Muted(stringResource(R.string.complete_pick_detail))
            }
        }
        if (gallery.access != PhotoAccess.FULL) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Muted(stringResource(if (gallery.access == PhotoAccess.DENIED) R.string.complete_pick_denied else R.string.photos_partial))
                }
                TextButton(onClick = { ask.launch(MediaStoreLibrary.PERMISSIONS) }) { Text(stringResource(R.string.complete_allow)) }
            }
            TextButton(onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.complete_picker)) }
        }
        if (days == null) Muted(stringResource(R.string.photos_searching))
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.fillMaxSize(),
            state = grid,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            days.orEmpty().forEach { (day, photos) ->
                item(key = day.toString(), span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "${day.dayAndMonth()} ${day.year}",
                        Modifier.padding(start = 4.dp, top = 10.dp).semantics { heading() },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (day in media.first..media.last) FontWeight.Bold else null,
                    )
                }
                items(photos, key = { it.address }) { photo -> Original(photo, app, onChoose) }
            }
        }
    }
}

/** La place du titre de [day], ou du jour d'avant le plus proche, parmi les titres et les photos. */
internal fun positionOf(days: List<Pair<LocalDate, List<LibraryPhoto>>>, day: LocalDate): Int {
    var position = 0
    for ((date, photos) in days) {
        if (date <= day) return position
        position += 1 + photos.size
    }
    return (position - 1).coerceAtLeast(0)
}

@Composable
private fun Original(photo: LibraryPhoto, app: PixelYearApplication, onChoose: (String) -> Unit) {
    val moment = photo.moment.atZone(ZoneId.systemDefault())
    val label = stringResource(R.string.photo_from, moment.toLocalDate().dayAndMonth(), moment.toLocalTime().label())
    BoxWithConstraints(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.surface)
            .clickable(role = Role.Button) { onChoose(photo.address) }
            .semantics { contentDescription = label },
    ) {
        Photo(rememberImage(photo.address, constraints.maxWidth) { app.photoLibrary.thumbnail(photo.address, it) }, ContentScale.Crop, Modifier.fillMaxSize())
    }
}

/** Les deux images l'une sous l'autre. Si elles diffèrent, l'app prévient mais laisse faire. */
@Composable
private fun Comparison(
    media: IncompleteMedia,
    address: String,
    today: LocalDate,
    saving: Boolean,
    failed: Boolean,
    onChoose: (withImage: Boolean) -> Unit,
    onOther: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    var withImage by rememberSaveable(address) { mutableStateOf(false) }
    val verdict by produceState<PhotoMatch.Verdict?>(null, address) { value = app.photoCompleter.compare(media.file, address) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Side(media.file, stringResource(R.string.complete_copy, media.days(today))) { app.photos.load(media.file, it) }
        Side(address, stringResource(R.string.complete_original)) { app.photos.loadOriginal(address, it) }
        if (verdict == PhotoMatch.Verdict.OTHER) {
            Text(
                stringResource(R.string.complete_different),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        // Le sélecteur d'Android efface toujours le lieu de ce qu'il donne.
        if (!app.photoLibrary.showsPlaces() || app.photoLibrary.access() == PhotoAccess.DENIED) Muted(stringResource(R.string.complete_no_place))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(withImage, role = Role.Checkbox) { withImage = it },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(withImage, null)
            Text(stringResource(R.string.complete_with_image), style = MaterialTheme.typography.bodyMedium)
        }
        if (failed) Text(stringResource(R.string.complete_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        BigButton(stringResource(if (saving) R.string.photos_adding else R.string.complete_confirm), { onChoose(withImage) }, enabled = !saving)
        BigButton(
            stringResource(R.string.complete_other),
            onOther,
            enabled = !saving,
            colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
        )
    }
}

/** 1er janvier 2100. */
private const val FAR = 4_102_444_800L
private const val COPY_SIDE = 320
