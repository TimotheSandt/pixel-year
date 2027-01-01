package fr.timothesandt.pixelyear.ui.photo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/**
 * Toutes les photos et vidéos d'une journée ou d'une période, pour en retirer plusieurs d'un coup. Maintenir puis
 * glisser les choisit, comme à l'ajout. Un toucher simple ouvre l'image tant que rien n'est choisi.
 * [first] : celle qu'on vient de maintenir dans la rangée, déjà choisie.
 */
@Composable
fun PhotoGridScreen(model: PhotoViewModel, title: String, first: Int?, onOpen: (Int) -> Unit, onBack: () -> Unit) {
    val loaded by model.photos.collectAsStateWithLifecycle()
    // Nul tant que [first] n'a pas été choisie.
    var kept by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    val moments by model.moments.collectAsStateWithLifecycle()
    val photos = loaded ?: return
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onBack() }
    LaunchedEffect(Unit) { if (kept == null) kept = listOfNotNull(first?.let(photos::getOrNull)?.key) }
    // Retirée ailleurs, une image ne doit pas rester choisie en secret.
    val chosen = kept.orEmpty().filter { key -> photos.any { it.key == key } }
    val selecting = chosen.isNotEmpty()
    val picked = photos.filter { it.key in chosen }
    val grid = rememberLazyGridState()
    BackHandler(enabled = selecting) { kept = emptyList() }

    fun remove() = model.remove(picked) {
        removing = false
        kept = emptyList()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                IconButton(onClick = { kept = emptyList() }) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.media_unselect)) }
            } else {
                BackButton(onBack)
            }
            val videos = picked.count { it.isVideo }
            Text(
                if (selecting) mediaCount(picked.size - videos, videos) else title,
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (selecting && chosen.size < photos.size) {
                TextButton(onClick = { kept = photos.map { it.key } }) { Text(stringResource(R.string.media_select_all)) }
            }
        }
        if (!selecting) {
            Text(
                stringResource(R.string.media_drag_hint),
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.weight(1f).padding(horizontal = 16.dp).dragSelect(grid, photos.map { it.key }, chosen, enabled = true) { kept = it },
            state = grid,
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(photos, key = { _, photo -> photo.key }) { index, photo ->
                val toggle = { kept = if (photo.key in chosen) chosen - photo.key else chosen + photo.key }
                Cell(photo, positionLabel(photo, index, photos.size), photo.key in chosen, selecting, toggle) { onOpen(index) }
            }
        }
        if (selecting) {
            val size by produceState<Long?>(null, chosen) { value = model.sizeOf(picked) }
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Pas encore copiées, elles ne prennent pas de place.
                val freed = size?.takeIf { it > 0 }?.let { stringResource(R.string.media_freed, fileSize(it)) }
                Text(freed.orEmpty(), Modifier.weight(1f), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
                if (moments.isNotEmpty()) TextButton(onClick = { moving = true }) { Text(stringResource(R.string.photo_move_action)) }
                TextButton(onClick = { if (picked.any { it.stored != null }) removing = true else remove() }) {
                    Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.media_remove))
                }
            }
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
    if (moving) {
        // -1 n'est l'identifiant d'aucun moment : elles viennent d'endroits différents, rien n'est coché.
        val current = picked.map { (it.stored as? PhotoEntity)?.momentId }.distinct().let { if (it.size == 1) it.single() else -1 }
        MomentChoice(moments, current, { moving = false }) {
            model.putIn(picked, it)
            moving = false
            kept = emptyList()
        }
    }
    if (removing) {
        val videos = picked.count { it.isVideo }
        val vanishes by produceState(false, picked.size) { value = picked.size == photos.size && model.source.hasOnlyPhotos() }
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.media_remove_question, mediaCount(picked.size - videos, videos))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (model.source is MomentPhotoSource) R.string.photo_remove_moment_detail else R.string.media_remove_detail))
                    if (vanishes) Text(stringResource(if (model.source.isPeriod) R.string.media_remove_period_vanishes else R.string.media_remove_day_vanishes))
                }
            },
            confirmButton = { TextButton(onClick = ::remove) { Text(stringResource(R.string.media_remove)) } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Cell(photo: ShownPhoto, label: String, chosen: Boolean, selecting: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    val colors = PixelYearTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val select = stringResource(R.string.media_select)
    // Le maintien est lu par la grille ; ici, c'est pour un lecteur d'écran.
    val touch = if (selecting) {
        Modifier.toggleable(chosen, role = Role.Checkbox) { onToggle() }
    } else {
        Modifier.clickable(onClick = onOpen).semantics {
            onLongClick(select) {
                onToggle()
                true
            }
        }
    }
    BoxWithConstraints(Modifier.aspectRatio(1f).then(touch).semantics { contentDescription = label }) {
        Thumbnail(photo, maxWidth)
        if (chosen) {
            Box(Modifier.fillMaxSize().border(4.dp, colors.text, shape))
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).background(colors.text, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Spacer(Modifier.size(10.dp).background(colors.background, CircleShape)) }
        }
    }
}
