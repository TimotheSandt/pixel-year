package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagInput
import fr.timothesandt.pixelyear.domain.TagRefusal
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.domain.TagSuggestion
import fr.timothesandt.pixelyear.domain.visible
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext

private val PillShape = RoundedCornerShape(12.dp)

/** Ce que la personne décide pour les tags d'une journée ou d'une période. */
class TagActions(
    val onAdd: (String) -> Unit,
    /** Reçoit aussi ce qui proposerait ce tag à nouveau tout de suite. */
    val onRemove: (String, TagSuggestion?) -> Unit,
    val onRefuse: (TagSuggestion) -> Unit,
    /** Une proposition venue du texte. */
    val onAccept: (String) -> Unit = onAdd,
)

/** Les tags mis, ceux proposés d'après [text] (et [photos], les copies de l'app), et le bouton pour en choisir. Rien ne s'ajoute sans un toucher. */
@Composable
fun TagSection(
    tags: List<String>,
    refusals: Set<TagRefusal>,
    text: String,
    actions: TagActions,
    photos: List<String> = emptyList(),
    /** Ceux qu'un passage a posés, et s'il avait l'IA. */
    automatic: Map<String, Boolean> = emptyMap(),
    /** Ceux que les moments et les photos donnent à cette journée. */
    elsewhere: List<String> = emptyList(),
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val stored by remember { app.database.tagDao().observeAll() }.collectAsStateWithLifecycle(null)
    val known = stored?.names() ?: return
    val found by produceState(emptyList<TagSuggestion>(), text, known) {
        // Pas à chaque lettre : « foot » clignoterait dans « football ».
        delay(TYPING)
        value = withContext(Dispatchers.Default) { app.tagSource.suggest(TagInput(text, known)) }
    }
    val proposed = found.visible(tags, refusals)
    var choosing by rememberSaveable { mutableStateOf(false) }

    Column {
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.tags),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            val add = stringResource(R.string.tag_add)
            TextButton(onClick = { choosing = true }, Modifier.semantics { contentDescription = add }) {
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.tag), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (tags.isNotEmpty()) {
            Pills {
                tags.forEach { name ->
                    val again = found.find { TagRules.key(it.name) == TagRules.key(name) }
                    Pill(name, clear = stringResource(R.string.tag_remove, name), onClear = { actions.onRemove(name, again) }, byAi = automatic[name])
                }
            }
        }
        if (elsewhere.isNotEmpty()) {
            Text(
                stringResource(R.string.tag_elsewhere, elsewhere.joinToString(" · ")),
                Modifier.padding(top = 8.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (proposed.isNotEmpty()) {
            Text(
                stringResource(R.string.tag_proposed),
                Modifier.padding(top = 10.dp, bottom = 6.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            Pills {
                proposed.forEach {
                    Pill(
                        it.name,
                        clear = stringResource(R.string.tag_refuse, it.name),
                        onClear = { actions.onRefuse(it) },
                        add = stringResource(R.string.tag_accept, it.name),
                        onAdd = { actions.onAccept(it.name) },
                    )
                }
            }
        }
    }
    if (choosing) TagPicker(known, tags, actions, found, text, photos) { choosing = false }
}

private const val TYPING = 300L

@Composable
private fun Pills(content: @Composable () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) { content() }

/** Un tag et sa croix. Proposé, avec [onAdd], il est seulement entouré : il n'est pas encore mis. */
@Composable
private fun Pill(name: String, clear: String, onClear: () -> Unit, add: String? = null, onAdd: (() -> Unit)? = null, byAi: Boolean? = null) {
    val colors = PixelYearTheme.colors
    Surface(
        shape = PillShape,
        color = if (onAdd == null) colors.surface else colors.background,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val label = if (onAdd == null) {
                Modifier
            } else {
                Modifier.clickable(role = Role.Button, onClick = onAdd).semantics { contentDescription = add.orEmpty() }
            }
            Row(
                label.weight(1f, fill = false).heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onAdd != null) Icon(painterResource(R.drawable.ic_add), null, Modifier.size(14.dp))
                TagName(name, Modifier.weight(1f, fill = false))
                byAi?.let { AutomaticTagMark(it) }
            }
            IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ic_clear), clear, Modifier.size(16.dp)) }
        }
    }
}

/** Posé par « Créer tous les tags », et pas par la personne. */
@Composable
private fun AutomaticTagMark(byAi: Boolean) {
    val description = stringResource(if (byAi) R.string.tag_by_ai else R.string.tag_by_words)
    Text(
        stringResource(if (byAi) R.string.tag_ai_mark else R.string.tag_words_mark),
        Modifier.semantics { contentDescription = description },
        color = PixelYearTheme.colors.mutedText,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun TagName(name: String, modifier: Modifier = Modifier) = Text(
    name,
    modifier,
    style = MaterialTheme.typography.bodyMedium,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

/** Les tags d'une journée qu'on relit. En toucher un montre tout ce qui le porte. */
@Composable
fun TagLinks(tags: List<Pair<Long, String>>, onOpen: (Long) -> Unit) {
    if (tags.isEmpty()) return
    Column {
        Text(
            stringResource(R.string.tags),
            Modifier.padding(bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        Pills {
            tags.forEach { (id, name) ->
                Surface(
                    onClick = { onOpen(id) },
                    shape = PillShape,
                    color = PixelYearTheme.colors.surface,
                    contentColor = PixelYearTheme.colors.text,
                    border = BorderStroke(1.dp, PixelYearTheme.colors.line),
                ) {
                    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { TagName(name) }
                }
            }
        }
    }
}

/** Choisir parmi les tags existants, ou en écrire un nouveau. Le texte écrit sert aussi à chercher. */
@Composable
internal fun TagPicker(known: List<String>, tags: List<String>, actions: TagActions, found: List<TagSuggestion>, text: String, photos: List<String>, onClose: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val key = TagRules.key(typed)
    val present = tags.map(TagRules::key).toSet()
    // Ceux d'une période pas encore enregistrée n'existent que dans la saisie.
    val all = (known + tags).distinctBy(TagRules::key).sortedBy(TagRules::key)
    val shown = all.filter { key in TagRules.key(it) }
    val isNew = key.isNotEmpty() && all.none { TagRules.key(it) == key }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.tags)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (key.isEmpty()) LikelyTags(text, photos, known, present, actions)
                TagNameField(typed, if (all.isEmpty()) R.string.tag_new else R.string.tag_search, taken = false) { typed = it }
                Pills {
                    shown.forEach { name ->
                        val on = TagRules.key(name) in present
                        TagToggle(name, on) {
                            if (on) actions.onRemove(name, found.find { TagRules.key(it.name) == TagRules.key(name) }) else actions.onAdd(name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isNew) {
                TextButton(
                    onClick = {
                        actions.onAdd(TagRules.clean(typed))
                        onClose()
                    },
                ) { Text(stringResource(R.string.tag_create_named, TagRules.clean(typed))) }
            } else {
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
        },
        dismissButton = if (isNew) {
            { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } }
        } else {
            null
        },
    )
}

/** Ceux que l'IA juge les plus probables, si la personne l'a installée. Elle se trompe : ils ne s'ajoutent qu'au toucher. */
@Composable
private fun LikelyTags(text: String, photos: List<String>, known: List<String>, present: Set<String>, actions: TagActions) {
    val ai = (LocalContext.current.applicationContext as PixelYearApplication).localAi
    if (ai.model.state.collectAsStateWithLifecycle().value !is ModelFile.State.Ready || (text.isBlank() && photos.isEmpty())) return
    var failed by remember { mutableStateOf(false) }
    // Ajouter un tag change [known] : la liste ne doit pas se refaire sous le doigt.
    val start = remember { known }
    var working by remember { mutableStateOf(true) }
    val likely by produceState(emptyList<String>(), text, photos) {
        working = true
        ai.rank(text, photos, start).catch { failed = true }.collect { value = it }
        working = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(
                when {
                    failed -> R.string.ai_failed
                    working -> R.string.ai_working
                    else -> R.string.ai_likely
                },
            ),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodySmall,
        )
        Pills {
            likely.forEach { name ->
                val on = TagRules.key(name) in present
                TagToggle(name, on) { if (on) actions.onRemove(name, null) else actions.onAdd(name) }
            }
        }
    }
}

@Composable
internal fun TagNameField(name: String, label: Int, taken: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
    value = name,
    onValueChange = { onChange(it.take(TagRules.MAX_LENGTH)) },
    label = { Text(stringResource(label)) },
    isError = taken,
    supportingText = if (taken) {
        { Text(stringResource(R.string.tag_taken)) }
    } else {
        null
    },
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
internal fun TagToggle(name: String, on: Boolean, onToggle: () -> Unit) {
    val colors = PixelYearTheme.colors
    Surface(
        modifier = Modifier.clip(PillShape).toggleable(on, role = Role.Checkbox) { onToggle() },
        shape = PillShape,
        color = if (on) colors.text else colors.surface,
        contentColor = if (on) colors.background else colors.text,
        border = BorderStroke(1.dp, if (on) colors.text else colors.line),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { TagName(name) }
    }
}
