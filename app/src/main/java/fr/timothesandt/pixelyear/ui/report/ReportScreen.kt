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
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.data.request
import fr.timothesandt.pixelyear.report.PhoneWriter
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.Reports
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
fun ReportScreen(year: Int, today: LocalDate, onPrepare: () -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val dao = app.database.reportDao()
    val scope = rememberCoroutineScope()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val arrived by app.reports.incoming.collectAsStateWithLifecycle()
    val incoming = arrived[year]
    // Nul dans la liste : lu, et il n'y en a pas.
    val loaded by produceState<List<YearReportEntity?>?>(null, year) { dao.observe(year).collect { value = listOf(it) } }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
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
            fun finish() {
                // La réponse arrivée n'attend plus, sauf si c'était une correction qui la cachait.
                if (!correcting) app.reports.forgetIncoming(year)
                draft = null
                correcting = false
            }
            when {
                writing != null -> Draft(
                    writing, correcting, replaces = report != null && !correcting,
                    onChange = { draft = it.take(YearReportEntity.LONGEST) },
                    onCancel = ::finish,
                ) {
                    val saved = if (correcting && report != null) {
                        report.copy(text = writing.trim(), edited = true)
                    } else {
                        YearReportEntity(year, writing.trim(), incoming?.author ?: writer.author, today)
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
                    draft = it
                }
                writer == ReportWriter.PHONE -> AskPhone(year, today, onPrepare)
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
private fun Draft(text: String, correcting: Boolean, replaces: Boolean, onChange: (String) -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    if (!correcting) Muted(if (replaces) R.string.report_read_replaces else R.string.report_read_first)
    OutlinedTextField(text, onChange, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.report_text)) }, minLines = 8, shape = ButtonShape)
    BigButton(stringResource(R.string.report_keep), onSave, enabled = text.isNotBlank())
    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
}

/** Préparer le texte, le montrer en entier, le partager, puis rapporter la réponse. */
@Composable
private fun AskMyApp(year: Int, today: LocalDate, chosen: List<String>, onChoose: (List<String>) -> Unit, onAnswer: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val recap = rememberRecap(year, today) ?: return
    if (recap.pages.isEmpty()) return Muted(R.string.recap_empty)
    var nothing by remember { mutableStateOf(false) }
    val parts = ReportPart.entries.filter { it.name in chosen }.toSet()
    val cities by produceState(emptyList<CityDays>(), year, ReportPart.CITIES in parts) { if (ReportPart.CITIES in parts) value = app.reports.citiesOf(year) }
    val text = remember(recap, parts, cities) { recap.request(parts, cities) }

    Heading(R.string.report_step_choose)
    Muted(R.string.report_leaves)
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
    Heading(R.string.report_step_send)
    BigButton(
        stringResource(R.string.report_send),
        {
            app.reports.markAsked(year, text.orEmpty())
            val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
            // Pixel Year attend une réponse, pas sa propre demande.
            context.startActivity(chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context.packageName, Reports.RECEIVER))))
        },
        enabled = text != null,
    )
    TextButton(
        onClick = {
            app.reports.markAsked(year, text.orEmpty())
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
            nothing = answer.isNullOrBlank() || answer == text
            if (!nothing) onAnswer(answer.orEmpty().trim().take(YearReportEntity.LONGEST))
        },
        colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
    )
    if (nothing) Text(stringResource(R.string.report_nothing_to_paste), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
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
        is PhoneWriter.State.Writing -> {
            if (now.year != year) Muted(stringResource(R.string.report_other_year, "${now.year}"))
            Text(
                stringResource(R.string.report_phone_writing, "${now.done}", "${now.total}"),
                Modifier.keepScreenOn().semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
            )
            LinearProgressIndicator({ now.done / now.total.toFloat() }, Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
            Muted(if (now.stopping) R.string.report_phone_stopping else R.string.report_phone_leave)
            TextButton(onClick = phone::cancel, enabled = !now.stopping) { Text(stringResource(R.string.cancel)) }
        }
        is PhoneWriter.State.Idle -> {
            Text(stringResource(R.string.report_phone_how), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.report_phone_warning), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Muted(R.string.report_phone_cost)
            BigButton(stringResource(R.string.report_phone_write), { phone.write(recap) })
            now.failure?.let {
                Text(
                    stringResource(
                        when (it) {
                            PhoneWriter.Failure.TOO_LITTLE -> R.string.report_phone_little
                            PhoneWriter.Failure.NOTHING_SURE -> R.string.report_phone_nothing
                            PhoneWriter.Failure.BROKEN -> R.string.report_phone_broken
                        },
                    ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** L'auteur d'un texte que l'écran tient encore alors que l'app a été fermée entre-temps. */
private val ReportWriter.author: ReportAuthor get() = if (this == ReportWriter.PHONE) ReportAuthor.PHONE else ReportAuthor.APP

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
