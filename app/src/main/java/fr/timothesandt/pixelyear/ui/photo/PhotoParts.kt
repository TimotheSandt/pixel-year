package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.domain.MoodGradient
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.label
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
fun Photo(loaded: LoadedImage, scale: ContentScale, modifier: Modifier = Modifier, isVideo: Boolean = false) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            loaded.image != null -> Image(loaded.image, null, Modifier.fillMaxSize(), contentScale = scale)
            // Une vidéo sans image fixe peut se lire quand même : sa durée suffit.
            loaded.failed && !isVideo -> Icon(
                painterResource(R.drawable.ic_clear), null, Modifier.size(22.dp), tint = PixelYearTheme.colors.mutedText,
            )
        }
    }
}

/** Les photos en petit, et le bouton pour en ajouter. [onOpen] reçoit la place de celle à montrer en grand. */
@Composable
fun PhotoSection(model: PhotoViewModel, onAdd: () -> Unit, onOpen: (Int) -> Unit, onAll: (select: Int?) -> Unit) {
    val loaded by model.photos.collectAsStateWithLifecycle()
    val photos = loaded ?: return
    Column {
        // En grand texte, les boutons passent dessous : le titre tient toujours sur une ligne.
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.media),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            FlowRow {
                if (photos.size > 1) {
                    TextButton(onClick = { onAll(null) }) { Text(stringResource(R.string.media_all), style = MaterialTheme.typography.bodyMedium) }
                }
                TextButton(onClick = onAdd) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.photos_add), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        CopyProgress()
        if (photos.isNotEmpty()) PhotoStrip(photos, onSelect = onAll, onOpen)
    }
}

/** Une rangée de photos à faire défiler. Seules celles qui se voient sont lues. [onSelect] : en maintenir une. */
@Composable
fun PhotoStrip(photos: List<ShownPhoto>, onSelect: ((Int) -> Unit)? = null, onOpen: (Int) -> Unit) {
    val select = stringResource(R.string.media_select)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(photos, key = { _, photo -> photo.key }) { index, photo ->
            val label = positionLabel(photo, index, photos.size)
            Thumbnail(photo, THUMBNAIL, Modifier.combinedClickable(
                onLongClickLabel = select.takeIf { onSelect != null },
                onLongClick = onSelect?.let { { it(index) } },
            ) { onOpen(index) }.semantics { contentDescription = label })
        }
    }
}

/** Les premières photos d'une période ou d'un moment, pour le reconnaître, et combien il en reste. À la ligne si la place manque. */
@Composable
fun PhotoPreview(photos: List<StoredPhoto>, modifier: Modifier = Modifier) {
    val videos = photos.count { it.duration != null }
    val description = mediaCount(photos.size - videos, videos)
    FlowRow(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        photos.sortedBy { it.id }.take(PREVIEW).forEach { Thumbnail(ShownPhoto(it), 52.dp, showLength = false) }
        if (photos.size > PREVIEW) {
            Text("+${photos.size - PREVIEW}", color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun Thumbnail(photo: ShownPhoto, size: Dp, modifier: Modifier = Modifier, showLength: Boolean = true) {
    val store = (LocalContext.current.applicationContext as PixelYearApplication).photos
    BoxWithConstraints(Modifier.size(size)) {
        Photo(
            rememberImage(photo.key, constraints.maxWidth) { store.load(photo, it) },
            ContentScale.Crop,
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.surface).then(modifier),
            isVideo = photo.isVideo,
        )
        if (photo.isVideo) VideoMark(photo.stored?.duration?.takeIf { showLength }, Modifier.align(Alignment.BottomEnd))
        photo.moment?.let { MomentMark(it, Modifier.align(Alignment.TopEnd)) }
    }
}

private const val PREVIEW = 4
private val THUMBNAIL = 104.dp

/** Dit qu'une vignette est une vidéo, et sa durée si on la connaît. Lisible sur toutes les images. */
@Composable
internal fun VideoMark(duration: Long?, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(4.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_play), null, Modifier.size(12.dp), tint = Color.White)
        duration?.let { Text(it.clock(), color = Color.White, style = MaterialTheme.typography.labelSmall) }
    }
}

/** L'heure du moment où la photo est rangée, et la couleur de sa note. [positionLabel] la dit déjà au lecteur d'écran. */
@Composable
private fun MomentMark(moment: MomentRecord, modifier: Modifier = Modifier) = Row(
    modifier.padding(4.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 2.dp).clearAndSetSemantics {},
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    moment.value?.let { Spacer(Modifier.size(9.dp).background(Color(MoodGradient.colorOf(it)), RoundedCornerShape(2.dp))) }
    Text(moment.moment.time.label(), color = Color.White, style = MaterialTheme.typography.labelSmall)
}

@Composable
internal fun positionLabel(photo: ShownPhoto, index: Int, count: Int): String =
    stringResource(if (photo.isVideo) R.string.video_of else R.string.photo_position, "${index + 1}", "$count") +
        photo.moment?.let { record ->
            stringResource(R.string.photo_of_moment, record.moment.time.label()) + record.value?.let {
                stringResource(if (record.moment.globalScore == null) R.string.photo_of_moment_estimate else R.string.photo_of_moment_score, Score.format(it))
            }.orEmpty()
        }.orEmpty()

/** Ranger des photos dans un moment, ou dans la journée seulement. [current] : là où elles sont, si c'est le même endroit. */
@Composable
internal fun MomentChoice(moments: List<MomentRecord>, current: Long?, onDismiss: () -> Unit, onChoose: (Long?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.photo_move)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (listOf(null) + moments.map { it.moment }).forEach { moment ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(moment?.id == current, role = Role.RadioButton) { onChoose(moment?.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(moment?.id == current, null)
                        Text(
                            if (moment == null) {
                                stringResource(R.string.photo_move_day)
                            } else {
                                moment.time.label() + moment.reason?.let { " · $it" }.orEmpty()
                            },
                            Modifier.padding(start = 12.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** « 2 photos », « 1 vidéo » ou « 2 photos et 1 vidéo ». */
@Composable
fun mediaCount(photos: Int, videos: Int): String {
    val first = pluralStringResource(R.plurals.period_photo_count, photos, photos)
    val second = pluralStringResource(R.plurals.video_count, videos, videos)
    return when {
        videos == 0 -> first
        photos == 0 -> second
        else -> stringResource(R.string.media_both, first, second)
    }
}

@Composable
internal fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** La copie en cours, s'il y en a une, avec de quoi l'arrêter. */
@Composable
fun CopyProgress(modifier: Modifier = Modifier) {
    val store = (LocalContext.current.applicationContext as PixelYearApplication).photos
    val copying by store.copying.collectAsStateWithLifecycle()
    val now = copying ?: return
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.media_copying, "${now.percent}", fileSize(now.total)),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = store::cancelCopy) { Text(stringResource(R.string.cancel)) }
        }
        LinearProgressIndicator({ now.percent / 100f }, Modifier.fillMaxWidth().padding(bottom = 10.dp))
    }
}
