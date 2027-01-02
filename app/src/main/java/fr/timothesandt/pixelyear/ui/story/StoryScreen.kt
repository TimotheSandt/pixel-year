package fr.timothesandt.pixelyear.ui.story

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.online.Spent
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AiState
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.ui.ai.failureText
import fr.timothesandt.pixelyear.ui.ai.spentText
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.recap.rememberRecap
import fr.timothesandt.pixelyear.ui.report.ReportScreen
import fr.timothesandt.pixelyear.ui.report.Waiting
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Comment ouvrir le récap : par l'IA si elle est autorisée, ou ce que la personne vient de demander. */
enum class StoryMode { AUTO, AI, PLAIN }

/** Où mènent les stories. [onPage] : la page complète. [onEdit] : lire et corriger le récap de l'IA. [onSetUp] : ses réglages. */
class StoryLinks(val onOpenDay: (date: LocalDate, rated: Boolean) -> Unit, val onPage: () -> Unit, val onEdit: () -> Unit, val onSetUp: () -> Unit, val onPreparePhone: () -> Unit, val onClose: () -> Unit)

/**
 * Le récap de [year], en stories plein écran. C'est ici qu'une IA autorisée se met à l'écrire, une fois et sans autre geste ; les
 * stories de l'app prennent le relais si elle échoue.
 */
@Composable
fun StoryScreen(year: Int, today: LocalDate, mode: StoryMode, links: StoryLinks) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val reports = app.reports
    val scope = rememberCoroutineScope()
    var wish by rememberSaveable { mutableStateOf(mode) }
    // Avec « mon app d'IA » : refaire un récap demande de repasser par le partage.
    var asking by rememberSaveable { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf<Question?>(null) }
    val writer by reports.writer.collectAsStateWithLifecycle()
    val recap = rememberRecap(year, today, withPlaces = true)
    val topics = recap?.let { rememberTopics(it) }
    val loaded = rememberReport(year)
    if (topics == null || loaded == null) {
        Box(Modifier.fillMaxSize().background(PixelYearTheme.colors.background))
        return
    }
    if (!topics.isEnough) {
        // Trop peu de jours pour des stories : la page dit ce qu'il y a.
        Box(Modifier.fillMaxSize().background(PixelYearTheme.colors.background))
        LaunchedEffect(Unit) { links.onPage() }
        return
    }
    val report = loaded.first()
    val withAi = wish == StoryMode.AI || wish == StoryMode.AUTO && writer != ReportWriter.NOBODY
    val now = rememberAi(year, writer)
    // Rien de coché n'a de contenu : attendre une réponse n'aurait pas de fin.
    var empty by remember(topics) { mutableStateOf(false) }
    val arrived by reports.incoming.collectAsStateWithLifecycle()
    val answer = arrived[year]
    var checked by remember { mutableStateOf<Pair<Reports.Answer, Reports.Settled>?>(null) }
    val settled = checked?.takeIf { it.first == answer }?.second
    val useless = settled == Reports.Settled.USELESS
    val sharing = withAi && writer == ReportWriter.APP && !useless && (asking || report == null)

    // Demandé avant que les villes soient lues : ce sera dès qu'elles le sont.
    var soon by remember { mutableStateOf(false) }

    fun ask() {
        wish = StoryMode.AI
        app.phoneWriter.forgetFailure()
        app.onlineWriter.forgetFailure()
        app.onlineWriter.forgetInterrupted(year)
        if (writer == ReportWriter.APP) {
            asking = true
            checked = null
        } else {
            // Rien n'a pu en être fait : elle ne doit pas barrer la route à la suivante.
            if (useless && answer != null) reports.forgetIncoming(answer)
            soon = reports.isIncomplete(topics)
            if (!soon) empty = reports.ask(topics, alone = false) == Reports.Asked.EMPTY
        }
    }
    if (soon) LaunchedEffect(topics) { if (!reports.isIncomplete(topics)) ask() }
    // « Mettre à jour » ou « Refaire » remplacerait ses corrections.
    fun askAgain() = if (report?.edited == true) question = Question.REDO else ask()

    if (withAi && answer != null && !sharing) LaunchedEffect(answer, topics) { checked = answer to reports.settle(answer, topics) }
    if (withAi && report == null && answer == null) LaunchedEffect(topics, now.ready, now.busy) { if (now.ready && !now.busy) empty = reports.ask(topics, alone = true) == Reports.Asked.EMPTY }
    val starting = withAi && report == null && answer == null && now.ready && !now.busy && !empty && now.interrupted == null && !reports.isTried(topics)

    when {
        sharing -> {
            BackHandler(enabled = asking && report != null) { asking = false }
            ReportScreen(
                year, today, onPrepare = links.onPreparePhone, onSetUp = links.onSetUp, onKept = { asking = false }, onRecap = links.onPage,
                onBack = { if (asking && report != null) asking = false else links.onClose() }, onWithoutAi = { wish = StoryMode.PLAIN },
            )
        }
        withAi && (now.writing != null || starting) -> WritingScreen(
            year, now, onCancel = {
                app.phoneWriter.cancel()
                app.onlineWriter.cancel()
                wish = if (report == null) StoryMode.PLAIN else StoryMode.AI
            },
            onWithoutAi = { wish = StoryMode.PLAIN }, links.onClose,
        )
        else -> {
            val data = rememberTold(topics, report, withAi)
            val byAi = withAi && report != null
            val canAsk = writer != ReportWriter.NOBODY
            val failure = (now.failed ?: reports.lastFailure(year).takeIf { now.writing == null })?.let { failureText(it, it.service) }
            val notice = when {
                !withAi -> null
                answer != null && settled == Reports.Settled.WAITS -> StoryNotice(stringResource(R.string.story_new_waits), R.string.story_take) { scope.launch { checked = answer to reports.settle(answer, topics, taken = true) } }
                failure != null -> StoryNotice(failure, R.string.story_retry, ::ask)
                empty -> StoryNotice(stringResource(R.string.report_nothing_chosen), R.string.story_set_up, links.onSetUp)
                useless -> StoryNotice(stringResource(R.string.report_unusable), R.string.story_retry, ::ask)
                now.interrupted != null -> StoryNotice(stringResource(R.string.story_interrupted, now.interrupted), R.string.story_retry, ::ask)
                byAi && canAsk && reports.isOutdated(topics.recap) -> StoryNotice(stringResource(R.string.story_outdated), R.string.story_update, ::askAgain)
                byAi -> null
                now.busy -> StoryNotice(stringResource(R.string.story_busy))
                !now.ready && canAsk -> StoryNotice(stringResource(R.string.story_not_ready), R.string.story_set_up, if (writer == ReportWriter.PHONE) links.onPreparePhone else links.onSetUp)
                else -> null
            }
            val removed by reports.removedPassages.collectAsStateWithLifecycle()
            val more = StoryMore(
                notice,
                actions = buildList {
                    if (byAi) {
                        if (canAsk) add(R.string.story_redo to ::askAgain)
                        add(R.string.story_edit to links.onEdit)
                        add(R.string.story_delete to { question = Question.DELETE })
                        add(R.string.story_without_ai to { wish = StoryMode.PLAIN })
                    } else if (report != null || answer != null) {
                        add(R.string.story_with_ai to { wish = StoryMode.AI })
                    } else if (canAsk && notice == null) {
                        add(R.string.story_with_ai to ::ask)
                    }
                },
                told = listOfNotNull(
                    now.spent?.takeIf { byAi }?.let { spentText(it) },
                    removed[year]?.takeIf { byAi && it > 0 }?.let { pluralStringResource(R.plurals.report_refused, it, it) },
                ),
            )
            // D'autres stories se jouent depuis le début.
            key(byAi, report?.text.takeIf { byAi }) { Play(data, topics.recap, more, links) }
        }
    }
    when (question) {
        Question.REDO -> Confirm(R.string.story_redo_question, R.string.story_redo_detail, R.string.story_redo, { question = null }, ::ask)
        Question.DELETE -> Confirm(R.string.report_delete_question, R.string.report_delete_detail, R.string.report_delete, { question = null }) {
            // Sans l'IA ensuite : l'effacer n'est pas en demander un autre.
            wish = StoryMode.PLAIN
            scope.launch { reports.deleteKept(topics) }
        }
        null -> Unit
    }
}

private enum class Question { REDO, DELETE }

@Composable
private fun Confirm(title: Int, detail: Int, yes: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(detail)) },
    confirmButton = {
        TextButton(
            onClick = {
                onClose()
                onYes()
            },
        ) { Text(stringResource(yes)) }
    },
    dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
)

/** Où en est l'IA autorisée, pour une année. [busy] : elle écrit pour une autre. */
private class AiNow(val writing: AiState.Writing?, val busy: Boolean, val ready: Boolean, val failed: AiFailed?, val interrupted: String?, val spent: Spent?)

@Composable
private fun rememberAi(year: Int, writer: ReportWriter): AiNow {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val phone by app.phoneWriter.state.collectAsStateWithLifecycle()
    val online by app.onlineWriter.state.collectAsStateWithLifecycle()
    val model by app.phoneWriter.model.state.collectAsStateWithLifecycle()
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    val cut by app.onlineWriter.interrupted.collectAsStateWithLifecycle()
    val writing = listOf(phone, online).filterIsInstance<AiState.Writing>().firstOrNull()
    val idle = (if (writer == ReportWriter.PHONE) phone else online) as? AiState.Idle
    val ready = when (writer) {
        ReportWriter.PHONE -> app.phoneWriter.isSupported && model is ModelFile.State.Ready
        ReportWriter.ONLINE -> connections.find { it.id == chosen }?.isReady == true
        ReportWriter.APP, ReportWriter.NOBODY -> false
    }
    return AiNow(
        writing?.takeIf { it.year == year }, writing != null && writing.year != year, ready, idle?.failure?.takeIf { idle.year == year },
        cut[year]?.takeIf { writer == ReportWriter.ONLINE && writing == null }, idle?.spent?.takeIf { idle.year == year },
    )
}

/** L'IA écrit. On peut partir, l'arrêter, ou regarder les stories de l'app en attendant. */
@Composable
private fun WritingScreen(year: Int, now: AiNow, onCancel: () -> Unit, onWithoutAi: () -> Unit, onClose: () -> Unit) = Column(
    Modifier.fillMaxSize().background(PixelYearTheme.colors.background).statusBarsPadding().navigationBarsPadding(),
) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onClose)
        Text(stringResource(R.string.recap_title, "$year"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        now.writing?.let {
            if (it.service.isEmpty()) {
                Waiting(it, year, stringResource(R.string.report_phone_writing, "${it.done}", "${it.total}"), if (it.stopping) R.string.report_phone_stopping else R.string.report_phone_leave, onCancel)
            } else {
                Waiting(it, year, stringResource(if (it.correcting) R.string.report_online_correcting else R.string.report_online_waiting, it.service), R.string.report_online_cancel_detail, onCancel)
            }
        }
        BigButton(stringResource(R.string.story_without_ai), onWithoutAi, colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text))
    }
}

/** Joue [data], où que l'on en soit : rotation, page de détail, autre app. */
@Composable
private fun Play(data: StoryData?, recap: YearRecap, more: StoryMore, links: StoryLinks) {
    // Avant le chargement : sinon perdus à une rotation.
    var place by rememberSaveable { mutableIntStateOf(0) }
    // La story elle-même : si une journée corrigée en retire une autre, on retrouve celle-ci.
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    var stopped by rememberSaveable { mutableStateOf(false) }
    var elapsed by rememberSaveable { mutableFloatStateOf(0f) }
    var detail by rememberSaveable { mutableStateOf(false) }
    // Le lieu où l'on est dans la page de détail, au retour d'une journée.
    val kept = rememberSaveableStateHolder()

    val comfort = rememberComfort()
    val stories = data?.telling?.stories.orEmpty()
    if (data == null || stories.isEmpty()) {
        Box(Modifier.fillMaxSize().background(PixelYearTheme.colors.background))
        return
    }
    val index = stories.indexOfFirst { it.key == shown }.takeIf { it >= 0 } ?: place.coerceIn(stories.indices)
    val story = stories[index]
    val still = comfort.still || comfort.spoken
    val clock = remember(story.key, still) { StoryClock(elapsed, still) }
    val controls = object : StoryControls {
        override val index = index
        override val paused = stopped
        override val clock = clock
        override fun move(by: Int) {
            val to = (index + by).coerceIn(stories.indices)
            if (to == index) return
            place = to
            shown = stories[to].key
            elapsed = 0f
            stopped = false
        }

        override fun pause(stop: Boolean) {
            stopped = stop
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        // Rotation, autre app ou journée ouverte : la même story, arrêtée où elle en était.
        shown = story.key
        place = index
        elapsed = clock.elapsed
        stopped = true
    }
    if (detail) {
        fun back() {
            kept.removeState(story.key)
            detail = false
        }
        BackHandler(onBack = ::back)
        kept.SaveableStateProvider(story.key) { StoryDetailPage(story, recap, links.onOpenDay, ::back) }
    } else {
        StoryPlayer(
            data.telling, data.correctedFrom, recap, controls, comfort, more,
            onDetail = {
                // Figée telle quelle : elle reprend au retour.
                shown = story.key
                elapsed = clock.elapsed
                detail = true
            },
            links.onPage, links.onClose,
        )
    }
}
