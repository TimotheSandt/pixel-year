package fr.timothesandt.pixelyear.ui.map

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.online.MapFailure
import fr.timothesandt.pixelyear.online.MapKind
import fr.timothesandt.pixelyear.online.OnlineMap
import fr.timothesandt.pixelyear.online.OnlineSearch
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.settings.SettingRow
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
private fun onlineMap(): OnlineMap = (LocalContext.current.applicationContext as PixelYearApplication).onlineMap

/** L'interrupteur de la carte en ligne. Il ne s'allume qu'après avoir montré tout ce qui sort. */
@Composable
fun OnlineMapRow() {
    val online = onlineMap()
    val state by online.state.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    SettingRow(
        title = stringResource(R.string.online_map),
        detail = stringResource(if (state.allowed) R.string.online_map_on else R.string.online_map_off),
        modifier = Modifier.toggleable(state.allowed, role = Role.Switch) { if (it) asking = true else online.refuse() },
    ) { Switch(state.allowed, onCheckedChange = null) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.online_map_question)) },
            text = { Text(stringResource(R.string.online_map_leaves), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    online.accept()
                }) { Text(stringResource(R.string.place_online_accept)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Le même interrupteur, puis ce que la carte montre et ce qu'elle garde. */
@Composable
internal fun OnlineMapSection() {
    val online = onlineMap()
    val state by online.state.collectAsStateWithLifecycle()
    Column {
        OnlineMapRow()
        if (!state.allowed) return@Column
        Column(Modifier.selectableGroup().padding(top = 8.dp)) {
            MapKind.entries.forEach { kind ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(kind == state.kind, role = Role.RadioButton) { online.choose(kind) }.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(kind == state.kind, null)
                    Column {
                        Text(stringResource(kind.title), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(kind.detail), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Kept(online)
    }
}

private val MapKind.title: Int
    get() = when (this) {
        MapKind.OFFLINE -> R.string.online_map_none
        MapKind.STREETS -> R.string.online_map_streets
        MapKind.SATELLITE -> R.string.online_map_satellite
    }

private val MapKind.detail: Int
    get() = when (this) {
        MapKind.OFFLINE -> R.string.online_map_none_detail
        MapKind.STREETS -> R.string.online_map_streets_detail
        MapKind.SATELLITE -> R.string.online_map_satellite_detail
    }

/** Ce que MapLibre a gardé, qui dit où la personne a regardé. */
@Composable
private fun Kept(online: OnlineMap) {
    var size by remember { mutableStateOf(online.cacheSize()) }
    var erased by remember { mutableStateOf<Boolean?>(null) }
    SettingRow(
        stringResource(R.string.online_map_cache),
        detail = erased?.let { stringResource(if (it) R.string.online_map_erased else R.string.online_map_not_erased) }
            ?: stringResource(R.string.online_map_cache_detail, fileSize(size), fileSize(OnlineTiles.CACHE_LIMIT)),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        TextButton(onClick = {
            online.erase {
                erased = it
                size = online.cacheSize()
            }
        }) { Text(stringResource(R.string.online_map_erase)) }
    }
}

/** Posé sur la carte tant qu'elle peut montrer quelque chose d'Internet : la mention exigée, et la panne s'il y en a une. */
@Composable
fun OnlineMention(modifier: Modifier = Modifier) {
    val online = onlineMap()
    val state by online.state.collectAsStateWithLifecycle()
    if (state.shown == MapKind.OFFLINE) return
    Column(modifier, horizontalAlignment = Alignment.End) {
        state.failure?.let { failure ->
            Surface(color = PixelYearTheme.colors.background) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(failure.onMap) + " " + stringResource(R.string.online_map_fallback),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        color = PixelYearTheme.colors.text,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = online::retry) { Text(stringResource(R.string.online_map_retry)) }
                }
            }
        }
        Mention(if (state.shown == MapKind.STREETS) R.string.online_map_streets_mention else R.string.online_map_satellite_mention)
    }
}

/** Les noms à citer, avec leurs adresses. Un toucher les ouvre dans le navigateur, jamais dans l'app. */
private val LINKS = listOf(
    "OpenFreeMap" to "https://openfreemap.org",
    "© OpenMapTiles" to "https://www.openmaptiles.org/",
    "OpenStreetMap" to "https://www.openstreetmap.org/copyright",
    "https://cloudless.eox.at" to "https://cloudless.eox.at",
    "EOX IT Services GmbH" to "https://eox.at",
)

@Composable
private fun Mention(@StringRes text: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Surface(modifier, color = PixelYearTheme.colors.background.copy(alpha = 0.85f)) {
        Text(
            linked(stringResource(text), context),
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            color = PixelYearTheme.colors.text,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

private fun linked(text: String, context: Context): AnnotatedString = AnnotatedString.Builder(text).apply {
    val style = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    LINKS.forEach { (name, address) ->
        val from = text.indexOf(name)
        if (from >= 0) {
            val link = LinkAnnotation.Clickable(address, style) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
                } catch (_: ActivityNotFoundException) {
                    // Pas de navigateur : la mention reste lisible.
                }
            }
            addLink(link, from, from + name.length)
        }
    }
}.toAnnotatedString()

private val MapFailure.onMap: Int
    get() = when (this) {
        MapFailure.NO_NETWORK -> R.string.online_map_no_network
        MapFailure.TOO_MANY -> R.string.online_map_too_many
        MapFailure.DOWN, MapFailure.UNREADABLE -> R.string.online_map_down
    }

private val MapFailure.onSearch: Int
    get() = when (this) {
        MapFailure.NO_NETWORK -> R.string.online_search_no_network
        MapFailure.TOO_MANY -> R.string.online_search_too_many
        MapFailure.DOWN -> R.string.online_search_down
        MapFailure.UNREADABLE -> R.string.online_search_unreadable
    }

/** La recherche en ligne de [words]. Rien ne part avant [start], et changer un mot oublie tout. */
@Stable
internal class OnlineSearchState(private val online: OnlineMap, private val scope: CoroutineScope, val words: String, private val around: () -> Place?) {
    var isSearching by mutableStateOf(false)
        private set
    var answer by mutableStateOf<OnlineSearch?>(null)
        private set

    /** Un long texte collé n'est pas une recherche, et n'a pas à sortir. */
    val isOffered: Boolean get() = words.isNotBlank() && words.length <= LONGEST

    fun start() {
        if (isSearching || !isOffered) return
        isSearching = true
        scope.launch {
            try {
                answer = online.search(words, around())
            } finally {
                isSearching = false
            }
        }
    }

    private companion object {
        const val LONGEST = 100
    }
}

@Composable
internal fun rememberOnlineSearch(query: String, around: Place?): OnlineSearchState {
    val online = onlineMap()
    val scope = rememberCoroutineScope()
    val center by rememberUpdatedState(around)
    return remember(query) { OnlineSearchState(online, scope, query.trim()) { center } }
}

/** Après tout ce que le téléphone sait déjà : le bouton, puis ce que le service a répondu. */
@Composable
internal fun OnlineResults(search: OnlineSearchState, onPick: (Place, zoom: Double) -> Unit) {
    val state by onlineMap().state.collectAsStateWithLifecycle()
    if (!state.allowed || !search.isOffered) return
    Column {
        when (val answer = search.answer) {
            null -> ActionRow(
                R.drawable.ic_search,
                stringResource(R.string.online_search, search.words),
                stringResource(if (search.isSearching) R.string.online_search_waiting else R.string.online_search_detail),
                search::start,
            )
            is OnlineSearch.Failed -> {
                Hint(answer.failure.onSearch, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                TextButton(onClick = search::start, enabled = !search.isSearching) { Text(stringResource(R.string.online_map_retry)) }
            }
            is OnlineSearch.Found -> {
                Heading(R.string.online_search_title)
                if (answer.places.isEmpty()) Hint(R.string.online_search_none, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                answer.places.forEach { found -> Line(found.title, found.detail) { onPick(found.place, found.zoom) } }
                Mention(R.string.online_search_mention)
            }
        }
    }
}
