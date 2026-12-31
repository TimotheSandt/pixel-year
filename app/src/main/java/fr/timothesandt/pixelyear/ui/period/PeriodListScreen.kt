package fr.timothesandt.pixelyear.ui.period

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.ui.components.BackHeader
import java.time.LocalDate

/** Toutes les périodes, de la plus récente à la plus ancienne. [onShow] en montre une dans son année. */
@Composable
fun PeriodListScreen(today: LocalDate, onShow: (Long) -> Unit, onBack: () -> Unit) {
    val database = (LocalContext.current.applicationContext as PixelYearApplication).database
    val periods by remember { database.periodDao().observeAll() }.collectAsStateWithLifecycle(emptyList())
    val categories by remember { database.criterionDao().observeAll() }.collectAsStateWithLifecycle(emptyList())
    val sorted = periods.sortedWith(compareByDescending<PeriodRecord> { it.period.end }.thenByDescending { it.period.start })
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.period_list, onBack)
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            items(sorted, key = { it.period.id }) { record ->
                PeriodCard(record, categories, today.year, openLabel = R.string.period_show) { onShow(record.period.id) }
            }
        }
    }
}
