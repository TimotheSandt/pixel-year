package fr.timothesandt.pixelyear.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.Writing
import fr.timothesandt.pixelyear.data.RecapEntity
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.domain.inTitle
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.OnlineFormat
import fr.timothesandt.pixelyear.online.Price
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AnswerCheck
import fr.timothesandt.pixelyear.report.AiState
import fr.timothesandt.pixelyear.report.RecapOrder
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.report.isRemoved
import fr.timothesandt.pixelyear.report.scopeKey
import fr.timothesandt.pixelyear.story.KeptPart
import fr.timothesandt.pixelyear.story.KeptText
import fr.timothesandt.pixelyear.story.StoryCheck
import fr.timothesandt.pixelyear.story.StoryFormat
import fr.timothesandt.pixelyear.story.StoryReader
import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.Telling
import fr.timothesandt.pixelyear.story.YearStory
import fr.timothesandt.pixelyear.story.tell
import fr.timothesandt.pixelyear.ui.ai.ceiling
import fr.timothesandt.pixelyear.ui.ai.dollars
import fr.timothesandt.pixelyear.ui.ai.failureText
import fr.timothesandt.pixelyear.ui.ai.kept
import fr.timothesandt.pixelyear.ui.ai.spentText
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.story.AiPhrase
import fr.timothesandt.pixelyear.ui.story.emphasized
import fr.timothesandt.pixelyear.ui.story.rememberReport
import fr.timothesandt.pixelyear.ui.story.rememberTold
import fr.timothesandt.pixelyear.ui.story.rememberTopics
import fr.timothesandt.pixelyear.ui.story.sourceOf
import fr.timothesandt.pixelyear.ui.story.tell
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Le récap de [about] écrit par une IA : le lire, le corriger, l'effacer, ou en demander un. [onKept] : une réponse vient de passer
 * le contrôle, et d'être gardée. [onWithoutAi] : ouvert par les stories pour passer par le partage, même si un récap existe.
 */
@Composable
fun ReportScreen(
    about: RecapScope,
    today: LocalDate,
    onPrepare: () -> Unit,
    onSetUp: () -> Unit,
    onRecap: (() -> Unit)?,
    onBack: () -> Unit,
    onKept: () -> Unit,
    onWithoutAi: (() -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.reportDao()
    val scope = rememberCoroutineScope()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val arrived by app.reports.incoming.collectAsStateWithLifecycle()
    val key = about.key
    val incoming = arrived[key]
    val loaded = rememberReport(key)
    // Un texte collé, ou une réponse que la personne corrige : l'IA, le texte, puis les clés de ses numéros. Une autre réponse,
    // déjà payée, peut arriver pendant ce temps : elle attend derrière, sans rien effacer ni se mêler à celui-ci.
    var held by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val topics = rememberTopics(about, today)
    var correcting by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(onWithoutAi != null) }
    var checked by remember { mutableStateOf<Pair<Reports.Answer, Reports.Settled>?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(stringResource(R.string.report_title, about.inTitle), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        val report = (loaded ?: return@Column).first()
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val from = topics ?: return@Column
            val answer = held?.let { (by, text) -> Reports.Answer(key, text, ReportAuthor.valueOf(by), held?.drop(2)?.takeIf { it.isNotEmpty() }) } ?: incoming
            fun finish() {
                // N'attend plus que si c'est bien celle qui était montrée.
                if (answer != null) app.reports.forgetIncoming(answer)
                held = null
            }
            val settled = checked?.takeIf { it.first == answer }?.second
            suspend fun settle(one: Reports.Answer, taken: Boolean) {
                val how = app.reports.settle(one, from, taken)
                checked = one to how
                if (how != Reports.Settled.KEPT) return
                held = null
                asking = false
                onKept()
            }
            if (answer != null && !correcting && settled == null) {
                LaunchedEffect(answer, from) { settle(answer, taken = false) }
                return@Column
            }
            if (onWithoutAi != null) BigButton(stringResource(R.string.story_without_ai), onWithoutAi, colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text))
            when {
                !app.reports.canWrite(about, if (writer == ReportWriter.NOBODY) ReportWriter.APP else writer) && report == null && answer == null -> Muted(R.string.report_phone_year_only)
                // Une réponse arrivée passe après la correction en cours, sans la perdre.
                correcting && report != null -> Correction(report.text, from, { correcting = false }) { text ->
                    correcting = false
                    app.reports.markCorrected(key)
                    scope.launch { dao.put(report.copy(text = text, edited = true)) }
                }
                answer != null && settled == Reports.Settled.WAITS -> {
                    Text(stringResource(R.string.story_new_waits), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    BigButton(stringResource(R.string.story_take), { scope.launch { settle(answer, taken = true) } })
                    TextButton(onClick = ::finish) { Text(stringResource(R.string.report_keep_mine)) }
                }
                answer != null -> androidx.compose.runtime.key(answer) {
                    Review(
                        answer, from,
                        onCancel = ::finish,
                    ) { text, edited ->
                        finish()
                        asking = false
                        scope.launch { dao.put(RecapEntity(key, text, answer.author, today, edited)) }
                    }
                }
                report != null && !asking -> Written(
                    report, from,
                    onStories = {
                        // Demander les stories de ce récap, c'est vouloir ses phrases.
                        app.settings.saveAiPhrases(true)
                        onKept()
                    },
                    onWithoutAi = onRecap?.let {
                        {
                            app.settings.saveAiPhrases(false)
                            it()
                        }
                    },
                    onCorrect = { correcting = true },
                    onDelete = { scope.launch { app.reports.deleteKept(from) } },
                    onRedo = { asking = true }.takeIf { writer != ReportWriter.NOBODY },
                )
                from.recap.pages.isEmpty() -> Muted(R.string.recap_empty)
                !from.isEnough -> Muted(stringResource(R.string.report_few, "${StoryRules.YEAR_DAYS}"))
                writer == ReportWriter.APP -> AskMyApp(from) { held = listOf(ReportAuthor.APP.name, it) + app.reports.askedKeys(key).orEmpty() }
                writer == ReportWriter.PHONE -> AskPhone(from, onPrepare)
                writer == ReportWriter.ONLINE -> AskOnline(from, onSetUp)
                else -> {
                    NotAllowed()
                    BigButton(stringResource(R.string.report_online_set_up), onSetUp)
                }
            }
        }
    }
}

/** Personne n'écrit : aucune IA choisie, ou un service en ligne pas encore autorisé. */
@Composable
private fun NotAllowed() {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val picked by app.reports.picked.collectAsStateWithLifecycle()
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    val name = connections.find { it.id == chosen }?.name?.takeIf { picked == ReportWriter.ONLINE }
    Muted(if (name == null) stringResource(R.string.report_nobody) else stringResource(R.string.report_not_allowed, name))
}

@Composable
private fun Muted(@StringRes text: Int) = Muted(stringResource(text))

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Written(
    report: RecapEntity,
    topics: StoryTopics,
    onStories: () -> Unit,
    onWithoutAi: (() -> Unit)?,
    onCorrect: () -> Unit,
    onDelete: () -> Unit,
    onRedo: (() -> Unit)?,
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    val date = "${report.writtenOn.dayAndMonth()} ${report.writtenOn.year}"
    val author = stringResource(
        when (report.author) {
            ReportAuthor.PHONE -> R.string.report_by_phone
            ReportAuthor.APP -> R.string.report_by_app
            ReportAuthor.API -> R.string.report_by_api
        },
        date,
    )
    Text(
        author + if (report.edited) stringResource(R.string.report_edited) else "",
        Modifier.background(PixelYearTheme.colors.surface, ButtonShape).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium,
    )
    // Le contrôle relit tous les textes cités : hors du fil de l'écran.
    val telling = rememberTold(topics, report, withAi = true)?.telling
    if (topics.isEnough) BigButton(stringResource(R.string.story_open), onStories)
    // Un ancien rapport, sans repères, se lit tel que la personne l'a gardé.
    if (KeptText.read(report.text) == null) {
        SelectionContainer { Text(report.text, style = MaterialTheme.typography.bodyLarge) }
    } else if (telling == null) {
        // Dans un instant.
    } else if (telling.byAi) {
        Told(telling)
    } else {
        Muted(R.string.report_gone)
    }
    Muted(R.string.report_may_be_wrong)
    FlowRow {
        TextButton(onClick = onCorrect) { Text(stringResource(R.string.report_correct)) }
        if (onRedo != null) TextButton(onClick = onRedo) { Text(stringResource(R.string.report_redo)) }
        if (onWithoutAi != null) TextButton(onClick = onWithoutAi) { Text(stringResource(R.string.report_without_ai)) }
        TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.report_delete)) }
    }
    if (!deleting) return
    AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.report_delete_question)) },
        text = { Text(stringResource(R.string.report_delete_detail)) },
        confirmButton = {
            TextButton(
                onClick = {
                    deleting = false
                    onDelete()
                },
            ) { Text(stringResource(R.string.report_delete)) }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Ce que l'IA a écrit, story par story, comme ce sera joué. Ses repères ne se voient jamais. */
@Composable
private fun Told(telling: Telling) = SelectionContainer {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        telling.stories.forEach { story ->
            when (story) {
                is YearStory.Classic -> Card(story.topic.title) {
                    story.phrase?.let { AiPhrase(it, PixelYearTheme.colors.text, MaterialTheme.typography.bodyLarge.fontSize.value) } ?: Muted(R.string.report_from_app)
                }
                is YearStory.Written -> Card(story.title, story.mood) { ink ->
                    Text(emphasized(story.text), color = ink, style = MaterialTheme.typography.bodyLarge)
                    Text(sourceOf(story), color = ink, style = MaterialTheme.typography.bodySmall)
                }
                is YearStory.Closing -> story.question?.let { Card(stringResource(R.string.report_question)) { ink -> Text(it, color = ink, style = MaterialTheme.typography.bodyLarge) } }
            }
        }
    }
}

/** [mood] : la note dont parle une story rédigée, qui en prend la couleur, comme à l'écran des stories. */
@Composable
private fun Card(title: String?, mood: Int? = null, content: @Composable (Color) -> Unit) {
    val colors = scoreColors(mood)
    Column(Modifier.fillMaxWidth().background(colors.background, ButtonShape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(title, color = colors.ink, style = MaterialTheme.typography.titleMedium)
        content(colors.ink)
    }
}

/** Une réponse dont l'app n'a pu faire aucune story. [onSave] reçoit le texte, et s'il a été corrigé. */
@Composable
private fun Review(answer: Reports.Answer, topics: StoryTopics, onCancel: () -> Unit, onSave: (String, Boolean) -> Unit) {
    // Un simple texte : pas de quoi en faire des stories, mais rien n'empêche de le garder.
    if (!StoryReader.read(answer.text).formatted) {
        Muted(R.string.report_plain)
        val fits = answer.text.take(RecapEntity.LONGEST)
        if (fits != answer.text) Muted(R.string.report_plain_long)
        Correction(fits, topics, onCancel) { onSave(it, it != answer.text) }
        return
    }
    Text(stringResource(R.string.report_unusable), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
    if (answer.author == ReportAuthor.APP) {
        val context = LocalContext.current
        val first = remember(answer, topics) { topics.tell(answer.text, keys = answer.keys) }
        Muted(R.string.report_ask_again)
        BigButton(stringResource(R.string.report_copy_correction), { context.clipboard.setPrimaryClip(ClipData.newPlainText("Pixel Year", StoryRequest.correction(first))) })
    }
    TextButton(onClick = onCancel) { Text(stringResource(R.string.report_forget)) }
}

/** Corriger à la main, un champ par phrase. Un texte sans repères n'en a qu'un. */
@Composable
private fun Correction(text: String, topics: StoryTopics, onCancel: () -> Unit, onSave: (String) -> Unit) {
    val parts = remember(text) { KeptText.read(text) }
    var typed by rememberSaveable { mutableStateOf(parts?.flatMap { listOf(it.title.orEmpty(), it.text) } ?: listOf(text)) }
    fun type(at: Int, value: String) {
        typed = typed.mapIndexed { i, old -> if (i == at) value else old }
    }
    if (parts == null) {
        OutlinedTextField(typed.first(), { type(0, it.take(RecapEntity.LONGEST)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.report_text)) }, minLines = 8, shape = ButtonShape)
    } else {
        Muted(R.string.report_correct_how)
        parts.forEachIndexed { i, part ->
            val label = when (part.id) {
                null -> stringResource(R.string.report_story_text)
                KeptPart.QUESTION -> stringResource(R.string.report_question)
                // Une story que l'année n'a plus.
                else -> topics.topic(part.id)?.title ?: return@forEachIndexed
            }
            if (part.title != null) Field(typed[2 * i], stringResource(R.string.report_story_title), StoryCheck.LONGEST_TITLE) { type(2 * i, it) }
            Field(typed[2 * i + 1], label, StoryCheck.LONGEST_TRUSTED) { type(2 * i + 1, it) }
        }
    }
    val changed = if (parts == null) typed.first().trim() else KeptText.write(parts.mapIndexed { i, part -> part.copy(title = typed[2 * i].takeIf { part.title != null }, text = typed[2 * i + 1]) })
    BigButton(stringResource(R.string.report_keep), { onSave(changed) }, enabled = changed.isNotBlank())
    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun Field(value: String, label: String, longest: Int, onChange: (String) -> Unit) =
    OutlinedTextField(value, { onChange(it.take(longest)) }, Modifier.fillMaxWidth(), label = { Text(label) }, shape = ButtonShape)

/** Choisir ce qui part et le montrer en entier. [then] reçoit la demande, nulle si rien de coché n'a de contenu. */
@Composable
internal fun PrepareText(
    topics: StoryTopics,
    @StringRes leaves: Int,
    format: StoryFormat,
    then: @Composable (RecapOrder?) -> Unit,
) {
    val reports = (LocalContext.current.applicationContext as PixelYearApplication).reports
    val parts by reports.parts.collectAsStateWithLifecycle()
    val removed by reports.without.collectAsStateWithLifecycle()
    val order = remember(topics, parts, removed, format) { reports.orderOf(topics, format) }

    Heading(R.string.report_step_choose)
    Muted(leaves)
    PartsChoice()
    if (ReportPart.TEXTS in parts && topics.recap.writings.isNotEmpty()) MyTexts(topics, removed, reports::setSent)
    Muted(R.string.report_never_photos)
    Heading(R.string.report_step_read)
    if (order == null) Muted(R.string.report_nothing_chosen)
    order?.text?.let {
        WholeText(it)
        TextSize(it)
    }
    then(order)
}

/** Ce que la personne confie. Une case ajoutée redemande l'accord d'envoi automatique. */
@Composable
internal fun PartsChoice() {
    val reports = (LocalContext.current.applicationContext as PixelYearApplication).reports
    val parts by reports.parts.collectAsStateWithLifecycle()
    ReportPart.entries.forEach { part ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(part in parts, role = Role.Checkbox) { reports.setParts(if (it) parts + part else parts - part) },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(part in parts, null)
            Text(stringResource(part.label), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun TextSize(text: String) = Muted(stringResource(R.string.report_size, "%,d".format(Locale.FRENCH, text.length), "%,d".format(Locale.FRENCH, Price.tokens(text))))

/** Tout ce qui part, au mot près. Une année très écrite s'ouvre en plein écran : ici, elle barrerait le chemin du bouton. */
@Composable
private fun WholeText(text: String) {
    val frame = Modifier.fillMaxWidth().background(PixelYearTheme.colors.surface, ButtonShape)
    if (text.length <= LONGEST_BLOCK) {
        SelectionContainer { Text(text, frame.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
        return
    }
    var open by rememberSaveable { mutableStateOf(false) }
    Text(text.take(SHOWN_START) + "…", frame.padding(14.dp), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.report_only_start, "%,d".format(Locale.FRENCH, text.length - SHOWN_START)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.report_read_whole)) }
    if (!open) return
    val lines = remember(text) { text.lines() }
    FullScreen(R.string.report_whole, { open = false }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp)) { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
    }
}

/** Par-dessus l'écran, avec son propre défilement. Le retour le ferme. */
@Composable
private fun FullScreen(@StringRes title: Int, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Column(Modifier.fillMaxSize().background(PixelYearTheme.colors.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onClose)
            Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        content()
    }
}

/** Retirer un texte avant l'envoi. Ce choix est gardé. */
@Composable
private fun MyTexts(topics: StoryTopics, removed: Set<String>, onSend: (List<Writing>, Boolean) -> Unit) {
    val all = topics.recap.writings
    val heads = remember(topics) { topics.findings.mapNotNull { it.words }.associate { it.id to it.head } }
    var open by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val sent = all.count { !it.isRemoved(removed) }
    Muted(pluralStringResource(R.plurals.report_texts_sent, all.size, "$sent", "${all.size}"))
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.report_texts_choose)) }
    if (!open) return
    val keys = remember(all) { all.map { TagRules.key(it.text) } }
    val shown = remember(all, query) { TagRules.key(query).let { wanted -> if (wanted.isEmpty()) all else all.filterIndexed { i, _ -> wanted in keys[i] } } }
    val marked = remember(topics) { topics.quotes.map { it.id.removePrefix("citation:") }.toSet() }
    FullScreen(R.string.report_texts_choose, { open = false }) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Muted(pluralStringResource(R.plurals.report_texts_sent, all.size, "$sent", "${all.size}"))
            if (all.size > FEW_TEXTS) OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.report_texts_search)) }, singleLine = true, shape = ButtonShape)
            FlowRow {
                TextButton(onClick = { onSend(shown, true) }, enabled = shown.any { it.isRemoved(removed) }) { Text(stringResource(R.string.report_texts_all)) }
                TextButton(onClick = { onSend(shown, false) }, enabled = shown.any { !it.isRemoved(removed) }) { Text(stringResource(R.string.report_texts_none)) }
                if (marked.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            val (kept, others) = all.partition { it.id in marked }
                            onSend(others, false)
                            onSend(kept, true)
                        },
                    ) { Text(stringResource(R.string.report_texts_marked)) }
                }
            }
            if (shown.isEmpty()) Muted(R.string.report_texts_not_found)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp)) {
            items(shown, key = { it.id }) { writing ->
                val sends = !writing.isRemoved(removed)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(sends, role = Role.Checkbox) { onSend(listOf(writing), it) }.padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(sends, null)
                    Column(Modifier.weight(1f)) {
                        Muted(heads[writing.id].orEmpty())
                        Text(writing.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/** Un texte trop long : le dire et proposer, jamais le couper. */
@Composable
private fun TooLong(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)

/** Partager le texte avec une autre app, puis rapporter la réponse. */
@Composable
private fun AskMyApp(topics: StoryTopics, onAnswer: (String) -> Unit) = PrepareText(topics, R.string.report_leaves, StoryFormat.LINES) { order ->
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val text = order?.text
    // Android refuse de passer un texte trop gros d'une app à l'autre, et l'app plante.
    val fits = text != null && text.length <= LONGEST_SHARED
    var nothing by remember { mutableStateOf(false) }
    Heading(R.string.report_step_send)
    if (text != null && !fits) TooLong(stringResource(R.string.report_too_long_shared)) else if (text != null && text.length > LONG_CHAT) Muted(R.string.report_long_chat)
    BigButton(
        stringResource(R.string.report_send),
        {
            app.sharedAi.write(checkNotNull(order))
            val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
            // Pixel Year attend une réponse, pas sa propre demande.
            context.startActivity(chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context.packageName, Reports.RECEIVER))))
        },
        enabled = fits,
    )
    TextButton(
        onClick = {
            app.sharedAi.write(checkNotNull(order))
            context.clipboard.setPrimaryClip(ClipData.newPlainText("Pixel Year", text))
        },
        enabled = fits,
    ) { Text(stringResource(R.string.report_copy)) }
    Heading(R.string.report_step_back)
    Muted(R.string.report_how_back)
    BigButton(
        stringResource(R.string.report_paste),
        {
            val answer = context.clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            // Son propre texte, encore dans le presse-papiers, n'est pas une réponse.
            val checked = AnswerCheck.check(answer) { it == text }
            nothing = checked is AnswerCheck.Checked.Refused
            if (checked is AnswerCheck.Checked.Fine) onAnswer(checked.text)
        },
        colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
    )
    if (nothing) Text(stringResource(R.string.report_nothing_to_paste), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
}

/** Une IA écrit : ce que l'on attend, et de quoi l'arrêter. */
@Composable
internal fun Waiting(now: AiState.Writing, key: String, message: String, detail: Int, onCancel: () -> Unit) {
    if (now.scope != key) Muted(stringResource(R.string.report_other_year, RecapScope.of(now.scope)?.title.orEmpty()))
    Text(message, Modifier.keepScreenOn().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
    if (now.total > 0) {
        LinearProgressIndicator({ now.done / now.total.toFloat() }, Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
    }
    Muted(detail)
    TextButton(onClick = onCancel, enabled = !now.stopping) { Text(stringResource(R.string.cancel)) }
}

/**
 * Pourquoi il n'y a pas de rapport, ce que cela a compté, et les autres IA prêtes. Aucune ne prend le relais seule : en toucher
 * une la choisit, et elle montre à son tour ce qui partirait, à qui et pour combien, avant son propre « Envoyer ».
 */
@Composable
private fun Failure(failed: AiFailed) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val model by app.phoneWriter.model.state.collectAsStateWithLifecycle()
    Text(
        failureText(failed, failed.service),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold,
    )
    failed.spent?.let { Muted(spentText(it)) }
    Muted(R.string.report_online_recap_stays)
    val others = connections.filter { it.isReady && it.id != failed.connection }
    // Lu : l'échec ne suit pas la personne chez l'IA suivante.
    fun leave(choose: () -> Unit) {
        app.onlineWriter.forgetFailure()
        choose()
    }
    FlowRow {
        others.forEach { TextButton(onClick = { leave { app.reports.setWriter(it) } }) { Text(stringResource(R.string.report_try_with, it.name)) } }
        if (failed.connection != null && app.phoneWriter.isSupported && model is ModelFile.State.Ready) {
            TextButton(onClick = { leave { app.reports.setWriter(ReportWriter.PHONE) } }) { Text(stringResource(R.string.report_try_phone)) }
        }
        TextButton(onClick = { leave { app.reports.setWriter(ReportWriter.APP) } }) { Text(stringResource(R.string.report_try_app)) }
    }
    Muted(R.string.report_try_detail)
}

/** Envoyer le texte à un service en ligne. Tout ce qui compte est au-dessus du bouton : à qui, combien, combien de temps. */
@Composable
private fun AskOnline(topics: StoryTopics, onSetUp: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val picked by app.connections.chosen.collectAsStateWithLifecycle()
    val state by app.onlineWriter.state.collectAsStateWithLifecycle()
    val connection = connections.find { it.id == picked }
    (state as? AiState.Writing)?.let {
        Waiting(it, topics.scopeKey, stringResource(if (it.correcting) R.string.report_online_correcting else R.string.report_online_waiting, it.service), R.string.report_online_cancel_detail, app.onlineWriter::cancel)
        return
    }
    val interrupted by app.onlineWriter.interrupted.collectAsStateWithLifecycle()
    interrupted[topics.scopeKey]?.let {
        Text(stringResource(R.string.report_online_closed, it), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        BigButton(stringResource(R.string.report_online_closed_ok), { app.onlineWriter.forgetInterrupted(topics.scopeKey) })
        return
    }
    (state as? AiState.Idle)?.takeIf { it.scope == topics.scopeKey }?.failure?.let { Failure(it) }
    if (connection == null || !connection.isReady) {
        Muted(R.string.report_online_not_ready)
        BigButton(stringResource(R.string.report_online_set_up), onSetUp)
        return
    }
    PrepareText(topics, R.string.report_online_leaves, StoryFormat.JSON) { order ->
        Heading(R.string.report_step_send)
        OnlineCost(connection, order?.text.orEmpty())
        BigButton(stringResource(R.string.report_online_send), { app.reports.ask(topics, alone = false) }, enabled = order != null && !app.reports.isIncomplete(topics))
        TextButton(onClick = onSetUp) { Text(stringResource(R.string.report_online_change)) }
    }
}

/** À qui, combien, et ce que le service en garde. */
@Composable
internal fun OnlineCost(connection: Connection, text: String) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    Text(stringResource(R.string.report_online_to, connection.name, connection.target.host, connection.model), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    Muted(R.string.report_online_strong)
    if (connection.provider == Provider.OLLAMA) Muted(stringResource(R.string.report_ollama_window, "%,d".format(Locale.FRENCH, Price.tokens(text) + OnlineFormat.MOST_TOKENS)))
    val cost = connection.price?.estimate(text, tries = 2)
    Muted(
        when {
            cost == null -> stringResource(R.string.report_online_cost_unknown)
            connection.ownPrice != null -> stringResource(R.string.report_online_cost_yours, dollars(cost.likely), ceiling(cost.most))
            connection.listedPrice != null -> stringResource(R.string.report_online_cost_listed, dollars(cost.likely), ceiling(cost.most))
            else -> stringResource(R.string.report_online_cost, dollars(cost.likely), ceiling(cost.most))
        },
    )
    Muted(R.string.report_online_twice)
    if (app.onlineWriter.schemaFor(connection) != null) Muted(R.string.report_online_schema)
    Muted(connection.provider.kept)
}

/** Faire écrire le rapport ici, sans que rien ne sorte du téléphone. */
@Composable
private fun AskPhone(topics: StoryTopics, onPrepare: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val (phone, reports) = app.phoneWriter to app.reports
    val model by phone.model.state.collectAsStateWithLifecycle()
    val state by phone.state.collectAsStateWithLifecycle()
    if (!phone.isSupported || model !is ModelFile.State.Ready) {
        Muted(if (phone.isSupported) R.string.report_phone_no_model else R.string.ai_unsupported)
        if (phone.isSupported) BigButton(stringResource(R.string.report_phone_prepare), onPrepare)
        return
    }
    when (val now = state) {
        is AiState.Writing -> Waiting(
            now, topics.scopeKey, stringResource(R.string.report_phone_writing, "${now.done}", "${now.total}"),
            if (now.stopping) R.string.report_phone_stopping else R.string.report_phone_leave, phone::cancel,
        )
        is AiState.Idle -> {
            Text(stringResource(R.string.report_phone_how), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.report_phone_warning), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Muted(R.string.report_phone_cost)
            BigButton(stringResource(R.string.report_phone_write), { reports.ask(topics, alone = false) })
            now.failure?.takeIf { now.scope == topics.scopeKey }?.let { Failure(it) }
        }
    }
}

@Composable
private fun Heading(@StringRes text: Int) = Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

/** Au-delà, un bloc de texte est trop long à faire défiler, et finit par figer l'écran. */
private const val LONGEST_BLOCK = 6_000
private const val SHOWN_START = 700

/** En caractères. Android s'arrête vers 500 000, copies comprises. */
private const val LONGEST_SHARED = 200_000

/** Plus long que ce que certaines apps d'IA acceptent en un message. */
private const val LONG_CHAT = 30_000
private const val FEW_TEXTS = 10

private val ReportPart.label: Int
    get() = when (this) {
        ReportPart.FIGURES -> R.string.report_part_figures
        ReportPart.TAGS -> R.string.report_part_tags
        ReportPart.TEXTS -> R.string.report_part_texts
        ReportPart.CITIES -> R.string.report_part_cities
    }

private val Context.clipboard: ClipboardManager get() = getSystemService(ClipboardManager::class.java)
