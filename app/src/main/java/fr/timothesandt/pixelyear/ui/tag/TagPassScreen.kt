package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import fr.timothesandt.pixelyear.ui.theme.Jersey10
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
                        progress != null -> Working(checkNotNull(progress), counts, proposals.size, pass) { undoing = true }
                        run != null && !run.finished -> Interrupted(pause, counts, proposals.size, pass) { undoing = true }
                        run != null -> counts?.let { Finished(run, it) { undoing = true } }
                        else -> Ready(isFirst = true, pass, onOpenAi)
                    }
                }
            }
            // Pas pendant la lecture : chaque nouvelle carte déplacerait les autres sous le doigt.
            if (progress == null && groups.isNotEmpty()) {
                item(key = "review") {
                    Column {
                        Text(stringResource(R.string.pass_review), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Muted(stringResource(R.string.pass_review_detail))
                    }
                }
                items(groups, key = { it.first().key }) { Group(it) }
            }
            // Ce qui attend la personne d'abord ; recommencer vient après.
            if (progress == null && run?.finished == true) {
                item(key = "again") { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { Ready(isFirst = false, pass, onOpenAi) } }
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
            dismissButton = { TextButton(onClick = { undoing = false }) { Text(stringResource(R.string.pass_keep)) } },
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
private fun Finished(run: TagRunEntity, counts: TagRunCounts, onUndo: () -> Unit) {
    Text(
        if (counts.added == 0) stringResource(R.string.pass_done_none) else stringResource(R.string.pass_done, added(counts)),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.titleMedium,
    )
    if (counts.added > 0) Muted(stringResource(if (run.withAi) R.string.pass_done_ai else R.string.pass_done_words))
    val pass = (LocalContext.current.applicationContext as PixelYearApplication).tagPass
    val unreadable by pass.unreadable.collectAsStateWithLifecycle()
    if (unreadable > 0) Muted(pluralStringResource(R.plurals.pass_unreadable, unreadable, unreadable))
    TextAction(stringResource(R.string.pass_undo), onClick = onUndo)
}

/** Avant de commencer, ou de recommencer. */
@Composable
private fun Ready(isFirst: Boolean, pass: TagPass, onOpenAi: () -> Unit) {
    val ai = (LocalContext.current.applicationContext as PixelYearApplication).localAi
    val state by ai.model.state.collectAsStateWithLifecycle()
    val hasAi = ai.isSupported && state is ModelFile.State.Ready
    val plan by produceState<TagPass.Progress?>(null, hasAi) { value = pass.plan() }
    if (isFirst) Text(stringResource(R.string.pass_what), style = MaterialTheme.typography.bodyLarge)
    if (!hasAi) {
        Surface(Modifier.fillMaxWidth(), shape = ButtonShape, color = PixelYearTheme.colors.surface, contentColor = PixelYearTheme.colors.text, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pass_no_ai), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                Muted(stringResource(R.string.pass_no_ai_detail))
                if (ai.isSupported) TextAction(stringResource(R.string.pass_get_ai), onClick = onOpenAi)
            }
        }
    }
    val found = plan ?: return
    if (found.total == 0) {
        Text(stringResource(R.string.pass_nothing), style = MaterialTheme.typography.bodyMedium)
    } else {
        Column {
            Text(stringResource(R.string.pass_to_read), Modifier.semantics { heading() }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Kinds(found, showDone = false)
        }
    }
    BigButton(stringResource(if (isFirst) R.string.pass_start else R.string.pass_again), { pass.start() }, enabled = found.total > 0, colors = if (found.total > 0) mainColors() else quietColors())
    Muted(stringResource(R.string.pass_open_only, Battery.LOW))
}

@Composable
private fun added(counts: TagRunCounts): String {
    val added = pluralStringResource(R.plurals.pass_added, counts.added, counts.added)
    return if (counts.created == 0) added else stringResource(R.string.pass_added_new, added, pluralStringResource(R.plurals.pass_created, counts.created, counts.created))
}

@Composable
private fun Working(progress: TagPass.Progress, counts: TagRunCounts?, toReview: Int, pass: TagPass, onCancel: () -> Unit) {
    PassGauge(progress.percent)
    Results(counts, toReview)
    Kinds(progress, showDone = true)
    BigButton(stringResource(R.string.pass_pause), { pass.pause() })
    BigButton(stringResource(R.string.cancel), onCancel, colors = quietColors())
    Muted(stringResource(R.string.pass_open_only, Battery.LOW))
}

@Composable
private fun Interrupted(why: TagPass.Pause?, counts: TagRunCounts?, toReview: Int, pass: TagPass, onCancel: () -> Unit) {
    val left by produceState<TagPass.Progress?>(null, why) { value = pass.left() }
    left?.let { PassGauge(it.percent) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
    }
    Results(counts, toReview)
    left?.let { Kinds(it, showDone = true) }
    BigButton(stringResource(R.string.pass_resume), { pass.start() })
    BigButton(stringResource(R.string.cancel), onCancel, colors = quietColors())
    TextAction(stringResource(R.string.pass_stop)) { pass.stop() }
}

/** Le pourcentage en gros pixels, et cent pixels qui se remplissent. Pour un lecteur d'écran, une seule chose : « 42 % ». */
@Composable
private fun PassGauge(percent: Int) {
    val colors = PixelYearTheme.colors
    val label = stringResource(R.string.pass_percent, percent)
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f)
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val size = with(LocalDensity.current) { 104.dp.toSp() }
        Text(label, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = Jersey10, fontSize = size, lineHeight = size * 0.8f))
        Canvas(Modifier.fillMaxWidth().aspectRatio(COLUMNS / (100f / COLUMNS))) {
            val gap = 3.dp.toPx()
            val side = (this.size.width - gap * (COLUMNS - 1)) / COLUMNS
            repeat(100) { index ->
                drawRoundRect(
                    if (index < percent) colors.text else colors.futureDay,
                    Offset(index % COLUMNS * (side + gap), index / COLUMNS * (side + gap)),
                    Size(side, side),
                    CornerRadius(3.dp.toPx()),
                )
            }
        }
    }
}

/** Ce qui est posé, et ce qui attendra la personne. */
@Composable
private fun Results(counts: TagRunCounts?, toReview: Int) = Text(
    stringResource(
        R.string.pass_results,
        (counts?.added ?: 0).let { pluralStringResource(R.plurals.pass_added, it, it) },
        pluralStringResource(R.plurals.pass_to_review, toReview, toReview),
    ),
    style = MaterialTheme.typography.titleMedium,
)

/** Une ligne par sorte de chose à lire. */
@Composable
private fun Kinds(progress: TagPass.Progress, showDone: Boolean) = Column {
    TagPass.Kind.entries.forEach { kind ->
        val count = progress.kinds[kind] ?: return@forEach
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(
                    when (kind) {
                        TagPass.Kind.DAYS -> R.string.pass_days
                        TagPass.Kind.MOMENTS -> R.string.pass_moments
                        TagPass.Kind.PERIODS -> R.string.pass_periods
                        TagPass.Kind.PHOTOS -> R.string.pass_photos
                        TagPass.Kind.VIDEOS -> R.string.pass_videos
                    },
                ),
                Modifier.weight(1f),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (showDone) stringResource(R.string.pass_progress, "${count.done}", "${count.total}") else "${count.total}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private const val COLUMNS = 20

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
            if (hidden > 0) TextAction(pluralStringResource(R.plurals.pass_show_more, hidden, hidden)) { open = true }
            BigButton(
                pluralStringResource(R.plurals.pass_accept, kept.size, name, kept.size),
                { decide(kept) },
                enabled = kept.isNotEmpty(),
                colors = if (kept.isNotEmpty()) mainColors() else quietColors(),
            )
            val refuse = stringResource(R.string.pass_refuse_named, name)
            TextAction(stringResource(R.string.pass_refuse), refuse) { decide(emptyList()) }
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

/** Un bouton sans fond, aligné sur le texte autour. [description] : ce qu'un lecteur d'écran dit à la place. */
@Composable
private fun TextAction(text: String, description: String? = null, onClick: () -> Unit) = TextButton(
    onClick,
    Modifier.heightIn(min = 48.dp).then(if (description == null) Modifier else Modifier.semantics { contentDescription = description }),
    contentPadding = PaddingValues(0.dp),
) { Text(text) }

@Composable
private fun mainColors() = ScoreColors(PixelYearTheme.colors.text, PixelYearTheme.colors.background)

@Composable
private fun quietColors() = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

private val MEDIA: Dp = 84.dp
private const val FEW_MEDIA = 6
private const val FEW_TEXTS = 3
