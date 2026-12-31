package fr.timothesandt.pixelyear.ui.photo

import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import fr.timothesandt.pixelyear.ui.fullLabel

/** Les photos d'une journée en grand, à partir de [first]. Glisser passe à la suivante. */
@Composable
fun PhotoScreen(model: PhotoViewModel, first: Long, onBack: () -> Unit) {
    val loaded by model.photos.collectAsStateWithLifecycle()
    val photos = loaded ?: return
    // La dernière vient d'être retirée, ici ou ailleurs.
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onBack() }
    if (photos.isEmpty()) return
    var removing by rememberSaveable { mutableStateOf(false) }
    val pager = rememberPagerState(photos.indexOfFirst { it.id == first }.coerceAtLeast(0)) { photos.size }
    val index = pager.currentPage.coerceAtMost(photos.lastIndex)

    StatusBarIcons(darkIcons = false)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Column(Modifier.weight(1f)) {
                    Text(model.date.fullLabel(), style = MaterialTheme.typography.bodyMedium)
                    if (photos.size > 1) {
                        Text(stringResource(R.string.photo_position, "${index + 1}", "${photos.size}"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                IconButton(onClick = { removing = true }) {
                    Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.photo_remove), Modifier.size(22.dp))
                }
            }
            HorizontalPager(pager, Modifier.weight(1f), key = { photos[it].id }) { page ->
                Large(photos[page], model, stringResource(R.string.photo_position, "${page + 1}", "${photos.size}"))
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.photo_remove_question)) },
            text = { Text(stringResource(R.string.photo_remove_detail)) },
            confirmButton = {
                TextButton(onClick = { model.remove(photos[index]) { removing = false } }) {
                    Text(stringResource(R.string.photo_remove))
                }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Large(photo: PhotoEntity, model: PhotoViewModel, label: String) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Photo(
            rememberImage(photo.file, maxOf(constraints.maxWidth, constraints.maxHeight)) { model.load(photo, it) },
            ContentScale.Fit,
            Modifier.fillMaxSize().semantics { contentDescription = label },
        )
    }
}
