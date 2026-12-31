package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Une image chargée hors du fil de l'interface. [failed] : elle ne peut pas être montrée. */
data class LoadedImage(val image: ImageBitmap? = null, val failed: Boolean = false)

@Composable
fun rememberImage(key: Any, side: Int, load: suspend (Int) -> Bitmap?): LoadedImage {
    val loaded by produceState(LoadedImage(), key, side) {
        val bitmap = load(side)
        value = LoadedImage(bitmap?.asImageBitmap(), failed = bitmap == null)
    }
    return loaded
}

/** Une photo dans un cadre : grise en attendant, avec une croix si elle ne se lit plus. */
@Composable
fun Photo(loaded: LoadedImage, scale: ContentScale, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            loaded.image != null -> Image(loaded.image, null, Modifier.fillMaxSize(), contentScale = scale)
            loaded.failed -> Icon(
                painterResource(R.drawable.ic_clear), null, Modifier.size(22.dp), tint = PixelYearTheme.colors.mutedText,
            )
        }
    }
}

/** Les photos de la journée, en petit, et le bouton pour en ajouter. */
@Composable
fun DayPhotos(model: PhotoViewModel, onAdd: () -> Unit, onOpen: (PhotoEntity) -> Unit) {
    val loaded by model.photos.collectAsStateWithLifecycle()
    val photos = loaded ?: return
    Column {
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.photos),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onAdd) {
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.photos_add), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (photos.isEmpty()) return@Column
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            photos.forEachIndexed { index, photo ->
                val label = stringResource(R.string.photo_position, "${index + 1}", "${photos.size}")
                BoxWithConstraints(Modifier.size(THUMBNAIL)) {
                    Photo(
                        rememberImage(photo.file, constraints.maxWidth) { model.load(photo, it) },
                        ContentScale.Crop,
                        Modifier.fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(PixelYearTheme.colors.surface)
                            .clickable { onOpen(photo) }
                            .semantics { contentDescription = label },
                    )
                }
            }
        }
    }
}

private val THUMBNAIL = 104.dp
