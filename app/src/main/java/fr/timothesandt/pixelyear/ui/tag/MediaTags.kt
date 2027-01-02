package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.TagTarget
import fr.timothesandt.pixelyear.data.names

/** Sous une photo en grand : ses tags sur une ligne, et de quoi les changer. */
@Composable
fun MediaTagRow(file: String, color: Color, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model = placedTagsViewModel(TagTarget.Media(file))
    val stored by model.stored.collectAsStateWithLifecycle()
    val known by remember { app.database.tagDao().observeAll() }.collectAsStateWithLifecycle(emptyList())
    var choosing by rememberSaveable(file) { mutableStateOf(false) }
    val tags = stored?.first ?: return
    val automatic = tags.automatic()
    val marks = mapOf(true to stringResource(R.string.tag_ai_mark), false to stringResource(R.string.tag_words_mark))
    val change = stringResource(R.string.media_tags_change)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (tags.isEmpty()) {
                stringResource(R.string.media_tags_none)
            } else {
                tags.joinToString(" · ") { placed -> placed.tag.name + automatic[placed.tag.name]?.let { " (${marks[it]})" }.orEmpty() }
            },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { choosing = true }, Modifier.semantics { contentDescription = change }, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
            Text(stringResource(R.string.tags))
        }
    }
    if (choosing) TagPicker(known.names(), tags.map { it.tag }.names(), model.actions, emptyList(), "", listOf(file)) { choosing = false }
}
