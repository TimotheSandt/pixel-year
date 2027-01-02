package fr.timothesandt.pixelyear.ui.place

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.Chip
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.fullLabel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Mettre [place] à plusieurs journées d'un coup. Celles qui n'ont pas de lieu d'abord ; l'action s'annule ensuite. */
@Composable
fun ApplyPlaceScreen(place: Place, today: LocalDate, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val records by remember { app.database.journalDao().observeAllRecords() }.collectAsStateWithLifecycle(null)
    var all by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // L'écran répond encore pendant qu'il se ferme.
    var done by remember { mutableStateOf(false) }
    val label = rememberPlaceLabel(place, null, keep = false)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.apply_place_title, onBack)
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(label.title ?: place.format(), style = MaterialTheme.typography.titleMedium)
            Text(place.format(), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.apply_place_without), !all) { all = false }
            Chip(stringResource(R.string.apply_place_all), all) { all = true }
        }
        val known = records ?: return@Column
        // Déjà ici : rien à y changer.
        val days = remember(known, all) {
            known.filter { it.day.date <= today && (it.place?.place?.let { at -> all && PlaceRules.distance(at, place) > 1 } ?: true) }.sortedByDescending { it.day.date }
        }
        // Ce qu'on a coché reste coché sous l'autre filtre, tant que la journée existe.
        val dates = remember(known, chosen) { known.map { "${it.day.date}" }.toSet().let { now -> chosen.filter { it in now } } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 20.dp)) {
            if (days.isEmpty()) item { Text(stringResource(R.string.apply_place_none), Modifier.padding(vertical = 12.dp), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium) }
            if (days.size > 1) {
                item {
                    val shown = days.map { "${it.day.date}" }
                    val whole = dates.containsAll(shown)
                    TextButton(onClick = { chosen = if (whole) dates - shown.toSet() else (dates + shown).distinct() }) {
                        Text(stringResource(if (whole) R.string.apply_place_no_day else R.string.apply_place_every_day))
                    }
                }
            }
            items(days, key = { "${it.day.date}" }) { record ->
                val date = "${record.day.date}"
                DayChoice(record, date in dates) { on -> chosen = if (on) dates + date else dates - date }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding()) {
            val text = if (dates.isEmpty()) stringResource(R.string.apply_place_choose) else pluralStringResource(R.plurals.apply_place_do, dates.size, dates.size)
            BigButton(text, {
                done = true
                app.places.moveAll(dates.map { PlaceTarget(LocalDate.parse(it)) }, place)
                onBack()
            }, enabled = dates.isNotEmpty() && !done)
        }
    }
}

@Composable
private fun DayChoice(record: DayRecord, chosen: Boolean, onChange: (Boolean) -> Unit) {
    val now = record.place?.place
    Row(
        Modifier.fillMaxWidth().toggleable(chosen, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 60.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(chosen, onCheckedChange = null)
        ScoreTile(record.day.globalScore, 40.dp, 26.dp)
        Column(Modifier.weight(1f)) {
            Text(record.day.date.fullLabel(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            val detail = if (now == null) record.day.reason else stringResource(R.string.apply_place_replaces, rememberPlaceLabel(now, null, keep = false).title ?: now.format())
            if (!detail.isNullOrBlank()) Text(detail, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}
