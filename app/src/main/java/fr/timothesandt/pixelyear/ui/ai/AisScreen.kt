package fr.timothesandt.pixelyear.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import fr.timothesandt.pixelyear.download.Downloads
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.OnlineFormat
import fr.timothesandt.pixelyear.online.OnlineWriter
import fr.timothesandt.pixelyear.report.PhoneWriter
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/**
 * L'IA du récap : l'autoriser ou non, laquelle écrit, et les services en ligne reliés. Rien ne part d'ici, sauf « Tester ».
 * [onConsent] : la page qui dit ce qui partirait seul, et à qui. [onSent] : ce qui est déjà parti.
 */
@Composable
fun AisScreen(onConsent: () -> Unit, onSent: () -> Unit, onOpenPhone: () -> Unit, onAdd: () -> Unit, onOpen: (Connection) -> Unit, onPickModel: (Connection) -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.ais_title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.ais_what), style = MaterialTheme.typography.bodyLarge)
            Allowed(onConsent)
            Title(R.string.ais_yours)
            Writers(connections, onConsent, onOpenPhone, onOpen, onPickModel)
            val sent by app.sentLog.list.collectAsStateWithLifecycle()
            if (sent.isNotEmpty()) TextButton(onClick = onSent) { Text(stringResource(R.string.sent_title)) }
            Title(R.string.ais_connections)
            Muted(stringResource(R.string.ais_connections_what))
            connections.forEach { ConnectionCard(it) { onOpen(it) } }
            BigButton(stringResource(R.string.ais_add), onAdd, colors = PixelYearTheme.colors.let { if (connections.isEmpty()) ScoreColors(it.text, it.background) else ScoreColors(it.surface, it.text) })
        }
    }
}

/** L'interrupteur. En ligne, l'allumer montre d'abord ce qui partirait seul. */
@Composable
private fun Allowed(onConsent: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val reports = app.reports
    val writer by reports.writer.collectAsStateWithLifecycle()
    val picked by reports.picked.collectAsStateWithLifecycle()
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    val unready = connections.find { it.id == chosen }?.takeIf { picked == ReportWriter.ONLINE && !it.isReady }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val isOn = writer != ReportWriter.NOBODY
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(isOn, role = Role.Switch) {
            when {
                !it -> reports.turn(false)
                picked == ReportWriter.NOBODY || unready != null -> choosing = true
                picked == ReportWriter.ONLINE -> onConsent()
                else -> reports.turn(true)
            }
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ais_allow), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Muted(stringResource(if (isOn) R.string.ais_allow_on else R.string.ais_allow_off))
        }
        Switch(isOn, null)
    }
    val first = if (picked == ReportWriter.NOBODY) stringResource(R.string.ais_choose_first) else unready?.let { stringResource(R.string.ais_finish_first, it.name) }
    if (choosing && first != null) Text(first, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun Writers(connections: List<Connection>, onConsent: () -> Unit, onOpenPhone: () -> Unit, onOpen: (Connection) -> Unit, onPickModel: (Connection) -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val reports = app.reports
    val writer by reports.picked.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    Column {
        Choice(stringResource(R.string.report_writer_app), stringResource(R.string.report_writer_app_detail), writer == ReportWriter.APP, { reports.setWriter(ReportWriter.APP) })
        PhoneChoice(writer == ReportWriter.PHONE, { reports.setWriter(ReportWriter.PHONE) }, onOpenPhone)
        connections.forEach { connection ->
            val isChosen = writer == ReportWriter.ONLINE && chosen == connection.id
            val model = connection.model.ifEmpty { stringResource(R.string.ais_no_model) }
            Choice(connection.name, stringResource(R.string.ais_model_status, model, connectionStatus(connection)), isChosen, {
                if (!isChosen) reports.setWriter(connection)
                if (connection.isReady && !reports.isConsented()) onConsent()
            }) {
                if (!isChosen) return@Choice
                if (connection.isReady) {
                    TextButton(onClick = onConsent) { Text(stringResource(R.string.ais_what_leaves)) }
                    TextButton(onClick = { onPickModel(connection) }) { Text(stringResource(R.string.ais_change_model)) }
                    TestPart(connection)
                } else {
                    TextButton(onClick = { onOpen(connection) }) { Text(stringResource(R.string.ais_complete)) }
                }
            }
        }
    }
}

/** Une IA à choisir. [more] : ce qui la règle, sous elle. */
@Composable
private fun Choice(name: String, detail: String, selected: Boolean, onSelect: () -> Unit, enabled: Boolean = true, more: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, enabled, Role.RadioButton, onClick = onSelect).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Muted(detail)
        }
    }
    Column(Modifier.padding(start = 32.dp, bottom = 4.dp)) { more() }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}

@Composable
private fun PhoneChoice(selected: Boolean, onSelect: () -> Unit, onOpen: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model by app.phoneWriter.model.state.collectAsStateWithLifecycle()
    val downloads by app.downloads.states.collectAsStateWithLifecycle()
    val download = downloads[PhoneWriter.MODEL.id]
    val isReady = model is ModelFile.State.Ready
    val isComing = model is ModelFile.State.Importing || download is Downloads.State.Running || download == Downloads.State.Installing
    val isSupported = app.phoneWriter.isSupported
    val status = stringResource(
        when {
            !isSupported -> R.string.ai_unsupported
            isReady -> R.string.ais_ready
            isComing -> R.string.ais_coming
            else -> R.string.ais_to_download
        },
    )
    Choice(stringResource(R.string.report_writer_phone), stringResource(R.string.ais_phone_status, status, stringResource(R.string.report_writer_phone_detail)), selected, onSelect, isSupported || selected) {
        // Aussi quand elle n'est plus choisie : sinon ses 2,5 Go resteraient sans que rien ne le dise.
        if (isSupported && (selected || isReady || isComing)) {
            TextButton(onClick = onOpen) { Text(stringResource(if (isReady) R.string.ais_phone_manage else if (isComing) R.string.ais_phone_follow else R.string.ais_phone_get)) }
        }
    }
}

@Composable
private fun ConnectionCard(connection: Connection, onOpen: () -> Unit) {
    Surface(onOpen, Modifier.fillMaxWidth(), shape = ButtonShape, color = PixelYearTheme.colors.surface, contentColor = PixelYearTheme.colors.text, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(connection.name, style = MaterialTheme.typography.titleMedium)
                Text(connection.model.ifEmpty { stringResource(R.string.ais_no_model) }, style = MaterialTheme.typography.bodyMedium)
                Muted(listOfNotNull(connectionStatus(connection), keyText(connection.keyEnding)).joinToString(" · "))
            }
            Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(20.dp), tint = PixelYearTheme.colors.mutedText)
        }
    }
}

/** Nul s'il n'y a pas de clé. */
@Composable
internal fun keyText(ending: String?): String? = when {
    ending == null -> null
    ending.isEmpty() -> stringResource(R.string.online_key_kept)
    else -> stringResource(R.string.online_key_kept_ending, ending)
}

/** Une petite demande sans rien du journal : ce qu'elle coûtera au plus, puis ce qu'elle a donné. */
@Composable
internal fun TestPart(connection: Connection) {
    val writer = (LocalContext.current.applicationContext as PixelYearApplication).onlineWriter
    val tests by writer.tests.collectAsStateWithLifecycle()
    val now = tests[connection.id]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val canTest = connection.isReady && now != OnlineWriter.Test.Running
        BigButton(stringResource(R.string.test_start), { writer.test(connection) }, enabled = canTest, colors = PixelYearTheme.colors.let { ScoreColors(it.surface, if (canTest) it.text else it.mutedText) })
        // Le résultat d'un ancien réglage ne dit rien du nouveau.
        val result = when (now) {
            is OnlineWriter.Test.Worked -> stringResource(R.string.test_worked, connection.service, spentText(now.spent)).takeIf { now.connection == connection }
            is OnlineWriter.Test.Failed -> failureText(now.failed, connection.service).takeIf { now.connection.copy(keyEnding = null) == connection.copy(keyEnding = null) }
            OnlineWriter.Test.Running -> stringResource(R.string.test_running)
            null -> null
        }
        if (result != null) Text(result, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        if (now != OnlineWriter.Test.Running) {
            val most = connection.price?.estimate(OnlineFormat.TEST_TEXT, most = OnlineFormat.TEST_TOKENS)?.most
            Muted(if (most == null) stringResource(R.string.test_what_unknown) else stringResource(R.string.test_what, ceiling(most)))
        }
    }
}

@Composable
internal fun Title(text: Int) = Text(stringResource(text), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun Muted(text: String) = Text(text, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
