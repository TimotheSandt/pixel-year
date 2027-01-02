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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.data.CityDays
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.data.request
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.Spent
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AiState
import fr.timothesandt.pixelyear.report.AnswerCheck
import fr.timothesandt.pixelyear.report.RecapOrder
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.ui.ai.ceiling
import fr.timothesandt.pixelyear.ui.ai.dollars
import fr.timothesandt.pixelyear.ui.ai.failureText
import fr.timothesandt.pixelyear.ui.ai.kept
import fr.timothesandt.pixelyear.ui.ai.spentText
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.recap.rememberRecap
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Le rapport de [year] écrit par une IA : le lire, le corriger, l'effacer, ou en demander un. */
@Composable
fun ReportScreen(year: Int, today: LocalDate, onPrepare: () -> Unit, onSetUp: () -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.reportDao()
    val scope = rememberCoroutineScope()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val arrived by app.reports.incoming.collectAsStateWithLifecycle()
    val incoming = arrived[year]
    val online by app.onlineWriter.state.collectAsStateWithLifecycle()
    // Nul dans la liste : lu, et il n'y en a pas.
    val loaded by produceState<List<YearReportEntity?>?>(null, year) { dao.observe(year).collect { value = listOf(it) } }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    // D'où vient ce brouillon : l'empreinte de la réponse arrivée, s'il en vient, et l'IA qui l'a écrit.
    var draftOf by rememberSaveable { mutableStateOf<Int?>(null) }
    var draftBy by rememberSaveable { mutableStateOf<ReportAuthor?>(null) }
    var correcting by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    // Ici et pas plus bas : un envoi raté ou une réponse annulée ne doit pas remettre les cases comme au départ.
    var chosen by rememberSaveable { mutableStateOf(ReportPart.DEFAULT.map { it.name }) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(stringResource(R.string.report_title, "$year"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        val report = (loaded ?: return@Column).first()
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Une réponse arrivée passe après la correction en cours, sans la perdre.
            val writing = draft ?: incoming?.text
            // La réponse que la personne a sous les yeux, ou nul si un autre texte la cache.
            val shown = incoming?.takeIf { !correcting && (draft == null || it.text.hashCode() == draftOf) }
            val author = if (draft == null) incoming?.author else draftBy
            fun finish() {
                // Elle n'attend plus. Une autre, arrivée derrière ce texte, attend encore.
                shown?.let(app.reports::forgetIncoming)
                draft = null
                correcting = false
            }
            val spent = (online as? AiState.Idle)?.takeIf { it.year == year && it.failure == null }?.spent
            when {
                writing != null -> Draft(
                    writing, correcting, replaces = report != null && !correcting,
                    spent = spent.takeIf { shown?.author == ReportAuthor.API },
                    onChange = {
                        if (draft == null) {
                            draftOf = incoming?.text.hashCode()
                            draftBy = incoming?.author
                        }
                        draft = it.take(YearReportEntity.LONGEST)
                    },
                    onCancel = ::finish,
                ) {
                    val saved = if (correcting && report != null) {
                        report.copy(text = writing.trim(), edited = true)
                    } else {
                        YearReportEntity(year, writing.trim(), author ?: writer.author, today)
                    }
                    finish()
                    asking = false
                    scope.launch { dao.put(saved) }
                }
                report != null && !asking -> Written(
                    report,
                    onCorrect = {
                        correcting = true
                        draft = report.text
                    },
                    onDelete = { scope.launch { dao.delete(year) } },
                    onRedo = { asking = true }.takeIf { writer != ReportWriter.NOBODY },
                )
                writer == ReportWriter.APP -> AskMyApp(year, today, chosen, { chosen = it }) {
                    correcting = false
                    draftOf = null
                    draftBy = ReportAuthor.APP
                    draft = it
                }
                writer == ReportWriter.PHONE -> AskPhone(year, today, onPrepare)
                writer == ReportWriter.ONLINE -> AskOnline(year, today, chosen, { chosen = it }, onSetUp)
                else -> Muted(R.string.report_nobody)
            }
        }
    }
}

@Composable
private fun Muted(@StringRes text: Int) = Muted(stringResource(text))

@Composable
private fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Written(report: YearReportEntity, onCorrect: () -> Unit, onDelete: () -> Unit, onRedo: (() -> Unit)?) {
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
    SelectionContainer { Text(report.text, style = MaterialTheme.typography.bodyLarge) }
    Muted(R.string.report_may_be_wrong)
    FlowRow {
        TextButton(onClick = onCorrect) { Text(stringResource(R.string.report_correct)) }
        if (onRedo != null) TextButton(onClick = onRedo) { Text(stringResource(R.string.report_redo)) }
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

/** Relire avant de garder : rien de ce qu'écrit une IA n'entre dans l'app sans cela. */
@Composable
private fun Draft(text: String, correcting: Boolean, replaces: Boolean, spent: Spent?, onChange: (String) -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    if (!correcting) Muted(if (replaces) R.string.report_read_replaces else R.string.report_read_first)
    if (spent != null) Muted(spentText(spent))
    OutlinedTextField(text, onChange, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.report_text)) }, minLines = 8, shape = ButtonShape)
    BigButton(stringResource(R.string.report_keep), onSave, enabled = text.isNotBlank())
    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
}

/** Choisir ce qui part et le montrer en entier. [then] reçoit l'année et ce texte, nul si rien n'est coché. */
@Composable
private fun PrepareText(
    year: Int,
    today: LocalDate,
    chosen: List<String>,
    onChoose: (List<String>) -> Unit,
    @StringRes leaves: Int,
    then: @Composable (YearRecap, String?) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val recap = rememberRecap(year, today) ?: return
    if (recap.pages.isEmpty()) return Muted(R.string.recap_empty)
    val parts = ReportPart.entries.filter { it.name in chosen }.toSet()
    val cities by produceState(emptyList<CityDays>(), year, ReportPart.CITIES in parts) { value = if (ReportPart.CITIES in parts) app.reports.citiesOf(year) else emptyList() }
    val text = remember(recap, parts, cities) { recap.request(parts, cities) }

    Heading(R.string.report_step_choose)
    Muted(leaves)
    ReportPart.entries.forEach { part ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(part in parts, role = Role.Checkbox) { onChoose(if (it) chosen + part.name else chosen - part.name) },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(part in parts, null)
            Text(stringResource(part.label), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Muted(R.string.report_never_photos)
    Heading(R.string.report_step_read)
    if (text == null) Muted(R.string.report_nothing_chosen)
    if (text != null) SelectionContainer {
        Text(text, Modifier.fillMaxWidth().background(PixelYearTheme.colors.surface, ButtonShape).padding(14.dp), style = MaterialTheme.typography.bodySmall)
    }
    then(recap, text)
}

/** Partager le texte avec une autre app, puis rapporter la réponse. */
@Composable
private fun AskMyApp(year: Int, today: LocalDate, chosen: List<String>, onChoose: (List<String>) -> Unit, onAnswer: (String) -> Unit) = PrepareText(year, today, chosen, onChoose, R.string.report_leaves) { recap, text ->
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    var nothing by remember { mutableStateOf(false) }
    Heading(R.string.report_step_send)
    BigButton(
        stringResource(R.string.report_send),
        {
            app.sharedAi.write(RecapOrder(recap, text))
            val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
            // Pixel Year attend une réponse, pas sa propre demande.
            context.startActivity(chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context.packageName, Reports.RECEIVER))))
        },
        enabled = text != null,
    )
    TextButton(
        onClick = {
            app.sharedAi.write(RecapOrder(recap, text))
            context.clipboard.setPrimaryClip(ClipData.newPlainText("Pixel Year", text))
        },
        enabled = text != null,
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
private fun Waiting(now: AiState.Writing, year: Int, message: String, detail: Int, onCancel: () -> Unit) {
    if (now.year != year) Muted(stringResource(R.string.report_other_year, "${now.year}"))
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
private fun AskOnline(year: Int, today: LocalDate, chosen: List<String>, onChoose: (List<String>) -> Unit, onSetUp: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val picked by app.connections.chosen.collectAsStateWithLifecycle()
    val state by app.onlineWriter.state.collectAsStateWithLifecycle()
    val connection = connections.find { it.id == picked }
    (state as? AiState.Writing)?.let {
        Waiting(it, year, stringResource(R.string.report_online_waiting, it.service), R.string.report_online_cancel_detail, app.onlineWriter::cancel)
        return
    }
    val interrupted by app.onlineWriter.interrupted.collectAsStateWithLifecycle()
    interrupted[year]?.let {
        Text(stringResource(R.string.report_online_closed, it), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        BigButton(stringResource(R.string.report_online_closed_ok), { app.onlineWriter.forgetInterrupted(year) })
        return
    }
    (state as? AiState.Idle)?.takeIf { it.year == year }?.failure?.let { Failure(it) }
    if (connection == null || !connection.isReady) {
        Muted(R.string.report_online_not_ready)
        BigButton(stringResource(R.string.report_online_set_up), onSetUp)
        return
    }
    val ai = remember(connection) { app.onlineWriter.ai(connection) }
    PrepareText(year, today, chosen, onChoose, R.string.report_online_leaves) { recap, text ->
        Heading(R.string.report_step_send)
        Text(stringResource(R.string.report_online_to, connection.name, connection.target.host, connection.model), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        val cost = connection.price?.estimate(text.orEmpty())
        Muted(
            when {
                cost == null -> stringResource(R.string.report_online_cost_unknown)
                connection.ownPrice != null -> stringResource(R.string.report_online_cost_yours, dollars(cost.likely), ceiling(cost.most))
                connection.listedPrice != null -> stringResource(R.string.report_online_cost_listed, dollars(cost.likely), ceiling(cost.most))
                else -> stringResource(R.string.report_online_cost, dollars(cost.likely), ceiling(cost.most))
            },
        )
        Muted(connection.provider.kept)
        BigButton(stringResource(R.string.report_online_send), { ai.write(RecapOrder(recap, checkNotNull(text))) }, enabled = text != null)
        TextButton(onClick = onSetUp) { Text(stringResource(R.string.report_online_change)) }
    }
}

/** Faire écrire le rapport ici, sans que rien ne sorte du téléphone. */
@Composable
private fun AskPhone(year: Int, today: LocalDate, onPrepare: () -> Unit) {
    val phone = (LocalContext.current.applicationContext as PixelYearApplication).phoneWriter
    val model by phone.model.state.collectAsStateWithLifecycle()
    val state by phone.state.collectAsStateWithLifecycle()
    val recap = rememberRecap(year, today) ?: return
    if (recap.pages.isEmpty()) return Muted(R.string.recap_empty)
    if (!phone.isSupported || model !is ModelFile.State.Ready) {
        Muted(if (phone.isSupported) R.string.report_phone_no_model else R.string.ai_unsupported)
        if (phone.isSupported) BigButton(stringResource(R.string.report_phone_prepare), onPrepare)
        return
    }
    when (val now = state) {
        is AiState.Writing -> Waiting(
            now, year, stringResource(R.string.report_phone_writing, "${now.done}", "${now.total}"),
            if (now.stopping) R.string.report_phone_stopping else R.string.report_phone_leave, phone::cancel,
        )
        is AiState.Idle -> {
            Text(stringResource(R.string.report_phone_how), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.report_phone_warning), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Muted(R.string.report_phone_cost)
            BigButton(stringResource(R.string.report_phone_write), { phone.write(RecapOrder(recap, text = null)) })
            now.failure?.takeIf { now.year == year }?.let { Failure(it) }
        }
    }
}

/** L'auteur d'un texte que l'écran tient encore alors que l'app a été fermée entre-temps. */
private val ReportWriter.author: ReportAuthor
    get() = when (this) {
        ReportWriter.PHONE -> ReportAuthor.PHONE
        ReportWriter.ONLINE -> ReportAuthor.API
        ReportWriter.APP, ReportWriter.NOBODY -> ReportAuthor.APP
    }

@Composable
private fun Heading(@StringRes text: Int) = Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

private val ReportPart.label: Int
    get() = when (this) {
        ReportPart.FIGURES -> R.string.report_part_figures
        ReportPart.TAGS -> R.string.report_part_tags
        ReportPart.TEXTS -> R.string.report_part_texts
        ReportPart.CITIES -> R.string.report_part_cities
    }

private val Context.clipboard: ClipboardManager get() = getSystemService(ClipboardManager::class.java)
