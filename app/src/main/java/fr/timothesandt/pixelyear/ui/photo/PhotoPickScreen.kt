package fr.timothesandt.pixelyear.ui.photo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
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
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.PhotoSuggestions
import fr.timothesandt.pixelyear.photo.MediaStoreLibrary
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.ZoneId

/** Choisir des photos : d'abord celles du jour ou de la période, puis celles des jours suivants. */
@Composable
fun PhotoPickScreen(model: PhotoViewModel, title: String, onBack: () -> Unit) {
    var asked by rememberSaveable { mutableStateOf(false) }
    // L'accès se change aussi dans les réglages d'Android.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        model.refresh()
    }
    // Le sélecteur d'Android ne donne que les photos choisies, sans aucun accès aux autres.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { picked ->
        model.add(picked.map { it.toString() }, onBack)
    }
    val quiet = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.photos_add_title, onBack)
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.weight(1f).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            wide { Text(title, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium) }
            when (model.access) {
                PhotoAccess.DENIED -> wide {
                    Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Muted(if (model.source.isPeriod) R.string.photos_why_period else R.string.photos_why)
                        if (asked) Muted(R.string.photos_denied)
                        BigButton(stringResource(R.string.photos_allow), { ask.launch(MediaStoreLibrary.PERMISSIONS) })
                    }
                }
                PhotoAccess.PARTIAL -> wide {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Muted(R.string.photos_partial, Modifier.weight(1f))
                        TextButton(onClick = { ask.launch(MediaStoreLibrary.PERMISSIONS) }) {
                            Text(stringResource(R.string.photos_partial_change))
                        }
                    }
                }
                PhotoAccess.FULL -> Unit
            }
            if (model.access != PhotoAccess.DENIED) suggestions(model)
        }
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.failed > 0) {
                Text(
                    pluralStringResource(R.plurals.photos_failed, model.failed, model.failed),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            BigButton(
                stringResource(R.string.photos_other),
                onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                enabled = !model.adding,
                colors = quiet,
            )
            val count = model.chosen.size
            if (count > 0 || model.adding) {
                BigButton(
                    if (model.adding) stringResource(R.string.photos_adding) else pluralStringResource(R.plurals.photos_add_count, count, count),
                    onClick = { model.add(model.chosen, onBack) },
                    enabled = !model.adding,
                )
            }
        }
    }
}

private fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.suggestions(model: PhotoViewModel) {
    val found = model.suggestions ?: PhotoSuggestions()
    val period = model.source.isPeriod
    heading(if (period) R.string.photos_during else R.string.photos_same_day)
    found.during.forEach { (day, photos) ->
        // Une période les range par jour.
        if (period) wide { Muted(day.fullLabel(), Modifier.padding(start = 4.dp, top = 6.dp)) }
        photos(photos, model, dated = false)
    }
    if (found.during.isEmpty() && !model.searching) {
        wide { Muted(if (period) R.string.photos_none_during else R.string.photos_none_same_day, Modifier.padding(horizontal = 4.dp)) }
    }
    if (model.searching) {
        wide { Muted(R.string.photos_searching, Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) }
        return
    }
    heading(R.string.photos_next_days)
    photos(found.nextDays, model, dated = true)
    if (found.nextDays.isEmpty()) wide { Muted(R.string.photos_none_next_days, Modifier.padding(horizontal = 4.dp)) }
}

private fun LazyGridScope.heading(@StringRes title: Int) = wide {
    Text(
        stringResource(title),
        Modifier.padding(start = 4.dp, top = 14.dp).semantics { heading() },
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Bold,
    )
}

private fun LazyGridScope.photos(photos: List<LibraryPhoto>, model: PhotoViewModel, dated: Boolean) =
    items(photos, key = { it.address }) { photo ->
        Suggestion(photo, photo.address in model.chosen, dated, model) { model.toggle(photo.address) }
    }

@Composable
private fun Muted(@StringRes text: Int, modifier: Modifier = Modifier) = Muted(stringResource(text), modifier)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    color = PixelYearTheme.colors.mutedText,
    style = MaterialTheme.typography.bodyMedium,
)

@Composable
private fun Suggestion(photo: LibraryPhoto, chosen: Boolean, dated: Boolean, model: PhotoViewModel, onToggle: () -> Unit) {
    val colors = PixelYearTheme.colors
    val moment = photo.moment.atZone(ZoneId.systemDefault())
    val label = stringResource(R.string.photo_from, moment.toLocalDate().dayAndMonth(), moment.toLocalTime().label()) +
        if (photo.favorite) ", " + stringResource(R.string.photo_favorite) else ""
    val shape = RoundedCornerShape(10.dp)
    BoxWithConstraints(
        Modifier.aspectRatio(1f)
            .clip(shape)
            .background(colors.surface)
            .toggleable(chosen, role = Role.Checkbox) { onToggle() }
            .semantics { contentDescription = label },
    ) {
        Photo(
            rememberImage(photo.address, constraints.maxWidth) { model.thumbnail(photo.address, it) },
            ContentScale.Crop,
            Modifier.fillMaxSize(),
        )
        if (dated) {
            Text(
                moment.toLocalDate().dayAndMonth(),
                Modifier.align(Alignment.BottomStart).padding(4.dp)
                    .background(colors.background.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = colors.text,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (photo.favorite) {
            // Blanc sur un rond sombre : lisible sur toutes les photos.
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_favorite), null, Modifier.size(15.dp), tint = Color.White) }
        }
        if (chosen) {
            Box(Modifier.fillMaxSize().border(4.dp, colors.text, shape))
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).background(colors.text, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Spacer(Modifier.size(10.dp).background(colors.background, CircleShape)) }
        }
    }
}
