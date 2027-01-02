package fr.timothesandt.pixelyear.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.story.StoryFormat
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.recap.rememberRecap
import fr.timothesandt.pixelyear.ui.report.OnlineCost
import fr.timothesandt.pixelyear.ui.report.PartsChoice
import fr.timothesandt.pixelyear.ui.report.PrepareText
import fr.timothesandt.pixelyear.ui.story.rememberTopics
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Avant que l'app envoie un récap sans le montrer : à qui, quoi, quand et pour combien. L'accord se donne ici et nulle part
 * ailleurs. Aussi « Voir ce qui partirait », une fois donné. L'aperçu est celui de l'année en cours, ou de la précédente si elle
 * commence à peine.
 */
@Composable
fun ConsentScreen(today: LocalDate, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val connection = connections.find { it.id == chosen }
    if (connection == null || !connection.isReady) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val now = rememberRecap(today.year, today, withPlaces = true)?.let { rememberTopics(it) }
    val before = rememberRecap(today.year - 1, today, withPlaces = true)?.let { rememberTopics(it) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.consent_title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.consent_what, connection.name), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.consent_when), style = MaterialTheme.typography.bodyMedium)
            if (now == null || before == null) return@Column
            var nothing by remember { mutableStateOf(false) }
            val topics = listOf(now, before).find { it.isEnough }
            if (topics == null) {
                PartsChoice()
                Muted(stringResource(R.string.consent_no_year))
                OnlineCost(connection, "")
            } else {
                PrepareText(topics, R.string.report_online_leaves, StoryFormat.JSON) { order ->
                    OnlineCost(connection, order?.text.orEmpty())
                    LaunchedEffect(order == null) { nothing = order == null }
                }
            }
            if (writer == ReportWriter.ONLINE) {
                Text(stringResource(R.string.consent_given, connection.service), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { app.reports.turn(false) }) { Text(stringResource(R.string.consent_stop)) }
            } else {
                BigButton(
                    stringResource(R.string.consent_give),
                    {
                        app.reports.consent()
                        onBack()
                    },
                    enabled = !nothing,
                )
            }
        }
    }
}

/** « Ce qui a été envoyé », mot pour mot. */
@Composable
fun SentScreen(onBack: () -> Unit) {
    val log = (LocalContext.current.applicationContext as PixelYearApplication).sentLog
    val all by log.list.collectAsStateWithLifecycle()
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.sent_title, onBack)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Muted(stringResource(if (all.isEmpty()) R.string.sent_nothing else R.string.sent_detail)) }
            all.forEach { sent ->
                item(sent.id) {
                    Column(Modifier.fillMaxWidth().clickable { opened = if (opened == sent.id) null else sent.id }.heightIn(min = 56.dp).padding(vertical = 8.dp)) {
                        Text(stringResource(R.string.sent_about, sent.about, sent.service, sent.model), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Muted("${sent.at.toLocalDate().dayAndMonth()} ${sent.at.year}, ${sent.at.hour} h %02d".format(sent.at.minute))
                        Muted(spentText(sent.spent))
                    }
                }
                if (opened == sent.id) item(sent.id + " text") { SentText(sent.id) }
            }
            if (all.isNotEmpty()) item { TextButton(onClick = log::clear) { Text(stringResource(R.string.sent_clear)) } }
        }
    }
}

@Composable
private fun SentText(id: String) {
    val log = (LocalContext.current.applicationContext as PixelYearApplication).sentLog
    val lines by produceState(emptyList<String>(), id) { value = withContext(Dispatchers.IO) { log.text(id).orEmpty().lines() } }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
}
