package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.Battery
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.ai.TagPass
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.ShownProposal
import fr.timothesandt.pixelyear.data.TagRunCounts
import fr.timothesandt.pixelyear.data.TagRunEntity
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.photo.Photo
import fr.timothesandt.pixelyear.ui.photo.rememberImage
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** « Créer tous les tags » : ce qui sera lu, où il en est, ce qu'il a posé, et ce qui reste à décider. */
@Composable
fun TagPassScreen(onOpenAi: () -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val pass = app.tagPass
    val runs = app.database.tagRunDao()
    val progress by pass.progress.collectAsStateWithLifecycle()
    val pause by pass.pause.collectAsStateWithLifecycle()
    // Une liste plutôt que rien : « pas encore lu » et « aucun passage » ne doivent pas se confondre.
    val last by remember { runs.observeRuns() }.collectAsStateWithLifecycle(null)
    val proposals by remember { runs.observeProposals() }.collectAsStateWithLifecycle(emptyList())
    val loaded = last ?: return
    val run = loaded.firstOrNull()
    val counts by remember(run?.id) { run?.let { runs.observeCounts(it.id) } ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val groups = remember(proposals) { proposals.groupBy { it.key }.values.sortedByDescending { it.size } }
    var undoing by rememberSaveable { mutableStateOf(false) }

    // L'écran qui s'éteint quitterait l'app, et arrêterait tout.
    if (progress != null) KeepScreenOn()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.pass_title, onBack)
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "pass") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when {
                        progress != null -> Working(checkNotNull(progress), pass)
                        run != null && !run.finished -> Interrupted(pause, pass)
                        else -> Ready(run, counts, pass, onOpenAi)
                    }
                    if (run != null && progress == null && counts != null) {
                        TextButton(onClick = { undoing = true }) { Text(stringResource(R.string.pass_undo)) }
                    }
                }
            }
            if (groups.isNotEmpty()) {
                item(key = "review") {
                    Column {
                        Text(stringResource(R.string.pass_review), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Muted(stringResource(R.string.pass_review_detail))
                    }
                }
                items(groups, key = { it.first().key }) { Group(it) }
            }
        }
    }
    if (undoing) {
        AlertDialog(
            onDismissRequest = { undoing = false },
            title = { Text(stringResource(R.string.pass_undo_question)) },
            text = { Text(stringResource(R.string.pass_undo_detail)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        undoing = false
                        pass.undo()
                    },
                ) { Text(stringResource(R.string.pass_undo)) }
            },
            dismissButton = { TextButton(onClick = { undoing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun Ready(last: TagRunEntity?, counts: TagRunCounts?, pass: TagPass, onOpenAi: () -> Unit) {
    val ai = (LocalContext.current.applicationContext as PixelYearApplication).localAi
    val state by ai.model.state.collectAsStateWithLifecycle()
    val hasAi = ai.isSupported && state is ModelFile.State.Ready
    val plan by produceState<TagPass.Plan?>(null, hasAi, last) { value = pass.plan() }
    if (last != null && counts != null) {
        Text(
            stringResource(R.string.pass_done, added(counts)),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
        )
        Muted(stringResource(if (last.withAi) R.string.pass_done_ai else R.string.pass_done_words))
    } else {
        Text(stringResource(R.string.pass_what), style = MaterialTheme.typography.bodyLarge)
    }
    if (!hasAi) {
        Surface(shape = ButtonShape, color = PixelYearTheme.colors.surface, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pass_no_ai), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                Muted(stringResource(R.string.pass_no_ai_detail))
                if (ai.isSupported) TextButton(onClick = onOpenAi, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.pass_get_ai)) }
            }
        }
    }
    val found = plan ?: return
    Text(
        when {
            found.total == 0 -> stringResource(R.string.pass_nothing)
            !hasAi -> stringResource(R.string.pass_to_read, texts(found.texts))
            else -> stringResource(R.string.pass_to_read, stringResource(R.string.pass_texts_and_media, texts(found.texts), pluralStringResource(R.plurals.pass_media, found.media, found.media)))
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    BigButton(stringResource(if (last == null) R.string.pass_start else R.string.pass_again), { pass.start() }, enabled = found.total > 0, colors = if (found.total > 0) mainColors() else quietColors())
    Muted(stringResource(R.string.pass_open_only, Battery.LOW))
}

@Composable
private fun added(counts: TagRunCounts): String {
    val added = pluralStringResource(R.plurals.pass_added, counts.added, counts.added)
    return if (counts.created == 0) added else stringResource(R.string.pass_added_new, added, pluralStringResource(R.plurals.pass_created, counts.created, counts.created))
}

@Composable
private fun texts(count: Int) = pluralStringResource(R.plurals.pass_texts, count, count)

@Composable
private fun Working(progress: TagPass.Progress, pass: TagPass) {
    Text(stringResource(R.string.pass_progress, progress.done, progress.total), style = MaterialTheme.typography.titleMedium)
    LinearProgressIndicator(
        { if (progress.total == 0) 0f else progress.done / progress.total.toFloat() },
        Modifier.fillMaxWidth(),
        color = PixelYearTheme.colors.text,
        trackColor = PixelYearTheme.colors.line,
    )
    Muted(stringResource(R.string.pass_open_only, Battery.LOW))
    BigButton(stringResource(R.string.pass_pause), { pass.pause() }, colors = quietColors())
    TextButton(onClick = { pass.stop() }) { Text(stringResource(R.string.pass_stop)) }
}

@Composable
private fun Interrupted(why: TagPass.Pause?, pass: TagPass) {
    Text(
        when (why) {
            TagPass.Pause.BATTERY -> stringResource(R.string.pass_paused_battery, Battery.LOW)
            TagPass.Pause.WRITER -> stringResource(R.string.pass_paused_writer)
            TagPass.Pause.FAILED -> stringResource(R.string.pass_paused_failed)
            TagPass.Pause.ASKED -> stringResource(R.string.pass_paused)
            TagPass.Pause.AWAY, null -> stringResource(R.string.pass_paused_away)
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.titleMedium,
    )
    Muted(stringResource(R.string.pass_paused_detail))
    BigButton(stringResource(R.string.pass_resume), { pass.start() })
    TextButton(onClick = { pass.stop() }) { Text(stringResource(R.string.pass_stop)) }
}

/** Un tag proposé et tous les endroits où il irait. Décocher ceux qui sont faux, puis décider d'un geste. */
@Composable
private fun Group(proposals: List<ShownProposal>) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val scope = rememberCoroutineScope()
    val name = proposals.first().name
    var open by rememberSaveable { mutableStateOf(false) }
    var excluded by remember { mutableStateOf(emptySet<Long>()) }
    val kept = proposals.map { it.id } - excluded
    fun decide(accepted: List<Long>) {
        scope.launch {
            app.database.tagRunDao().decide(accepted, proposals.map { it.id } - accepted.toSet())
            app.widgets.refresh()
        }
    }
    Surface(shape = ButtonShape, color = PixelYearTheme.colors.surface, contentColor = PixelYearTheme.colors.text, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Muted(pluralStringResource(R.plurals.pass_places, proposals.size, proposals.size))
            }
            val (media, texts) = proposals.partition { it.file != null }
            val shownMedia = if (open) media else media.take(FEW_MEDIA)
            val shownTexts = if (open) texts else texts.take(FEW_TEXTS)
            fun toggle(id: Long) {
                excluded = if (id in excluded) excluded - id else excluded + id
            }
            if (shownMedia.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shownMedia.forEach { proposal -> MediaChoice(proposal, proposal.id !in excluded) { toggle(proposal.id) } }
                }
            }
            shownTexts.forEach { proposal -> TextChoice(proposal, proposal.id !in excluded) { toggle(proposal.id) } }
            val hidden = proposals.size - shownMedia.size - shownTexts.size
            if (hidden > 0) TextButton(onClick = { open = true }) { Text(pluralStringResource(R.plurals.pass_show_more, hidden, hidden)) }
            BigButton(
                pluralStringResource(R.plurals.pass_accept, kept.size, name, kept.size),
                { decide(kept) },
                enabled = kept.isNotEmpty(),
                colors = if (kept.isNotEmpty()) mainColors() else quietColors(),
            )
            val refuse = stringResource(R.string.pass_refuse_named, name)
            TextButton(onClick = { decide(emptyList()) }, Modifier.semantics { contentDescription = refuse }) { Text(stringResource(R.string.pass_refuse)) }
        }
    }
}

@Composable
private fun MediaChoice(proposal: ShownProposal, on: Boolean, onToggle: () -> Unit) {
    val store = (LocalContext.current.applicationContext as PixelYearApplication).photos
    val file = checkNotNull(proposal.file)
    val isVideo = BackupArchive.isVideoName(file)
    val day = proposal.day?.dayAndMonth().orEmpty()
    val label = stringResource(if (isVideo) R.string.pass_video_of else R.string.pass_photo_of, day)
    Box(Modifier.size(MEDIA).toggleable(on, role = Role.Checkbox) { onToggle() }.semantics { contentDescription = label }) {
        BoxWithConstraints(Modifier.fillMaxSize().alpha(if (on) 1f else 0.3f)) {
            Photo(
                rememberImage(file, constraints.maxWidth) { store.load(file, it) },
                ContentScale.Crop,
                Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(PixelYearTheme.colors.background),
                isVideo = isVideo,
            )
        }
        Checkbox(on, null, Modifier.align(Alignment.TopEnd).padding(4.dp).background(PixelYearTheme.colors.surface, RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun TextChoice(proposal: ShownProposal, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { onToggle() }.heightIn(min = 48.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(on, null)
        Column(Modifier.weight(1f)) {
            proposal.day?.let { Text(it.dayAndMonth(), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall) }
            Text(proposal.text.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun mainColors() = ScoreColors(PixelYearTheme.colors.text, PixelYearTheme.colors.background)

@Composable
private fun quietColors() = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

private val MEDIA: Dp = 84.dp
private const val FEW_MEDIA = 6
private const val FEW_TEXTS = 3
