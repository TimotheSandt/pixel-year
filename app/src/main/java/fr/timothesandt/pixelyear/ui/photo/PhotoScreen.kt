package fr.timothesandt.pixelyear.ui.photo

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.day.StatusBarIcons
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.tag.MediaTagRow

/** Les photos en grand, à partir de la [first]e. Glisser passe à la suivante. */
@Composable
fun PhotoScreen(model: PhotoViewModel, title: String, first: Int, onPickOriginal: (file: String) -> Unit, onBack: () -> Unit) {
    val loaded by model.photos.collectAsStateWithLifecycle()
    val photos = loaded ?: return
    // La dernière vient d'être retirée, ici ou ailleurs.
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onBack() }
    if (photos.isEmpty()) return
    var removing by rememberSaveable { mutableStateOf(false) }
    var describing by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    val moments by model.moments.collectAsStateWithLifecycle()
    val pager = rememberPagerState(first.coerceIn(photos.indices)) { photos.size }
    val index = pager.currentPage.coerceAtMost(photos.lastIndex)

    StatusBarIcons(darkIcons = false)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    if (photos.size > 1) {
                        Text(positionLabel(photos[index], index, photos.size), style = MaterialTheme.typography.bodySmall)
                    }
                }
                IconButton(onClick = { describing = true }) { Icon(painterResource(R.drawable.ic_info), stringResource(R.string.info_open), Modifier.size(22.dp)) }
                IconButton(onClick = { removing = true }) {
                    Icon(painterResource(R.drawable.ic_delete), stringResource(if (photos[index].isVideo) R.string.video_remove else R.string.photo_remove), Modifier.size(22.dp))
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).swipesUp { describing = true }, key = { photos[it].key }) { page ->
                val photo = photos[page]
                val label = positionLabel(photo, page, photos.size)
                // Une seule vidéo à la fois : celle qu'on regarde. Les autres montrent leur image fixe.
                if (photo.isVideo && page == pager.settledPage) {
                    VideoPlayer(model.addressOf(photo), label, Modifier.fillMaxSize())
                } else {
                    Large(photo, model, label)
                }
            }
            val stored = photos[index].stored
            if (moments.isNotEmpty() && stored is PhotoEntity) {
                val moment = moments.find { it.moment.id == stored.momentId }?.moment
                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (moment == null) stringResource(R.string.photo_in_day) else stringResource(R.string.photo_in_moment, moment.time.label()),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { moving = true }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.photo_move_action)) }
                }
            }
            if (stored != null) MediaTagRow(stored.file, Color.White, Modifier.padding(start = 20.dp, end = 8.dp))
            if (stored?.toComplete == true && stored.duration == null) {
                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.complete_mark), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onPickOriginal(stored.file) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Text(stringResource(R.string.complete_pick))
                    }
                }
            }
            if (stored != null) UndoChoice(Modifier.padding(start = 20.dp, end = 8.dp), stored.file, Color.White)
        }
    }
    if (moving) {
        MomentChoice(moments, (photos[index].stored as? PhotoEntity)?.momentId, { moving = false }) {
            model.putIn(listOf(photos[index]), it)
            moving = false
        }
    }
    if (describing) MediaInfoSheet(model, photos[index]) { describing = false }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(if (photos[index].isVideo) R.string.video_remove_question else R.string.photo_remove_question)) },
            text = {
                Text(
                    stringResource(
                        when {
                            model.source.isPeriod -> R.string.photo_remove_period_detail
                            model.source is MomentPhotoSource -> R.string.photo_remove_moment_detail
                            else -> R.string.photo_remove_detail
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { model.remove(listOf(photos[index])) { removing = false } }) {
                    Text(stringResource(if (photos[index].isVideo) R.string.video_remove else R.string.photo_remove))
                }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Glisser vers le haut, sans gêner le passage d'une image à l'autre, qui se fait de côté. */
@Composable
private fun Modifier.swipesUp(onUp: () -> Unit): Modifier {
    val up by rememberUpdatedState(onUp)
    return pointerInput(Unit) {
        var moved = 0f
        detectVerticalDragGestures(onDragStart = { moved = 0f }, onDragEnd = { if (moved < -SWIPE.toPx()) up() }) { _, by -> moved += by }
    }
}

private val SWIPE = 48.dp

@Composable
private fun Large(photo: ShownPhoto, model: PhotoViewModel, label: String) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Photo(
            rememberImage(photo.key, maxOf(constraints.maxWidth, constraints.maxHeight)) { model.load(photo, it) },
            ContentScale.Fit,
            Modifier.fillMaxSize().semantics { contentDescription = label },
        )
    }
}
