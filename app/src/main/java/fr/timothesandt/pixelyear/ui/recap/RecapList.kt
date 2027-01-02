package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.report.Recaps
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Tous les récaps : depuis le début, puis chaque année et ses mois. Seulement ceux qui ont assez de jours. */
@Composable
fun RecapListScreen(today: LocalDate, onOpen: (RecapScope) -> Unit, onBack: () -> Unit) {
    val recaps = (LocalContext.current.applicationContext as PixelYearApplication).recaps
    val ready by produceState<List<RecapScope>?>(null, today) { recaps.changes.collect { value = recaps.ready() } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.recaps_title, onBack)
        val all = ready ?: return@Column
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                BigButton(RecapScope.All.title, { onOpen(RecapScope.All) })
                Muted(stringResource(R.string.recaps_all_detail), Modifier.padding(top = 8.dp))
            }
            if (all.isEmpty()) item { Muted(stringResource(R.string.recaps_none)) }
            all.filterIsInstance<RecapScope.Year>().forEach { year ->
                item(year.key) {
                    Column(Modifier.padding(top = 12.dp)) {
                        TextButton(onClick = { onOpen(year) }) {
                            Text(year.title + if (year.isOver(today)) "" else stringResource(R.string.recaps_ongoing), style = MaterialTheme.typography.headlineSmall)
                        }
                        MonthButtons(all.filterIsInstance<RecapScope.Month>().filter { it.month.year == year.year }, onOpen)
                    }
                }
            }
        }
    }
}

/** Les mois d'une année, à toucher. */
@Composable
internal fun MonthButtons(months: List<RecapScope.Month>, onOpen: (RecapScope) -> Unit) = FlowRow {
    months.forEach { about ->
        val spoken = stringResource(R.string.recap_of, about.title)
        TextButton(onClick = { onOpen(about) }, Modifier.semantics { contentDescription = spoken }) { Text(French.sentence(French.month(about.month.monthValue))) }
    }
}

/** « Ton récap de décembre est prêt ». Discrète, et une seule même après plusieurs mois. */
@Composable
internal fun FreshRecapCard(onOpen: (RecapScope) -> Unit, onList: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val fresh by app.recaps.fresh.collectAsStateWithLifecycle()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    if (fresh.isEmpty()) return
    val one = fresh.singleOrNull()
    Row(Modifier.fillMaxWidth().background(PixelYearTheme.colors.surface).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Recaps.textOf(context, fresh), Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        TextButton(
            onClick = {
                app.recaps.dismiss()
                if (one != null) onOpen(one) else onList()
            },
        ) { Text(stringResource(if (one != null && writer == ReportWriter.APP) R.string.recap_with_ai else R.string.recap_see)) }
        IconButton(onClick = app.recaps::dismiss) { Icon(painterResource(R.drawable.ic_clear), stringResource(R.string.recap_dismiss), Modifier.size(20.dp)) }
    }
}
