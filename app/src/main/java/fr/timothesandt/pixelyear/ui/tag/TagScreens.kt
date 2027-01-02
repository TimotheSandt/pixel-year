package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.TagImpact
import fr.timothesandt.pixelyear.data.Tagged
import fr.timothesandt.pixelyear.data.TaggedDay
import fr.timothesandt.pixelyear.data.TaggedPeriod
import fr.timothesandt.pixelyear.data.tagged
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.period.PeriodCard
import fr.timothesandt.pixelyear.ui.photo.PhotoPreview
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Tout ce qui peut porter un tag. */
data class TagContent(
    val tags: List<TagEntity>,
    val days: List<DayRecord>,
    val periods: List<PeriodRecord>,
    val categories: List<CriterionEntity>,
)

class TagsViewModel(private val app: PixelYearApplication) : ViewModel() {
    private val dao = app.database.tagDao()

    /** Nul tant que la base n'a pas répondu. */
    val content: StateFlow<TagContent?> = combine(
        dao.observeAll(),
        app.database.journalDao().observeAllRecords(),
        app.database.periodDao().observeAll(),
        app.database.criterionDao().observeAll(),
        ::TagContent,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun create(name: String) {
        viewModelScope.launch { dao.create(name) }
    }

    fun rename(id: Long, name: String) {
        viewModelScope.launch { dao.rename(id, name) }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            dao.deleteForever(id)
            app.widgets.refresh()
        }
    }
}

@Composable
private fun tagsViewModel(): TagsViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(factory = viewModelFactory { initializer { TagsViewModel(app) } })
}

/** Tous les tags, et combien de journées et de périodes les portent. */
@Composable
fun TagListScreen(onOpen: (Long) -> Unit, onTagAll: () -> Unit, onBack: () -> Unit) {
    val model = tagsViewModel()
    val loaded by model.content.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.tags, onBack) {
            IconButton(onClick = { creating = true }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.tag_create)) }
        }
        val content = loaded ?: return@Column
        BigButton(
            stringResource(R.string.pass_title),
            onTagAll,
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
        )
        if (content.tags.isEmpty()) {
            Text(
                stringResource(R.string.tag_none),
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            items(content.tags, key = { it.id }) { tag ->
                Column {
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpen(tag.id) }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(tag.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            uses(TagImpact.of(content.days, content.periods, tag.id)),
                            color = PixelYearTheme.colors.mutedText,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    HorizontalDivider(color = PixelYearTheme.colors.line)
                }
            }
        }
    }
    if (creating) {
        NameDialog(R.string.tag_create, R.string.tag_create_confirm, "", loaded?.tags.orEmpty(), null, { creating = false }) {
            model.create(it)
            creating = false
        }
    }
}

/** « 12 journées et 2 périodes ». */
@Composable
private fun uses(impact: TagImpact): String {
    val days = pluralStringResource(R.plurals.tag_days, impact.days, impact.days)
    val periods = pluralStringResource(R.plurals.tag_periods, impact.periods, impact.periods)
    return when {
        impact.periods == 0 && impact.days == 0 -> stringResource(R.string.tag_unused)
        impact.periods == 0 -> days
        impact.days == 0 -> periods
        else -> stringResource(R.string.tag_days_and_periods, days, periods)
    }
}

/** Ce qui porte un tag, et de quoi le renommer ou le supprimer. */
@Composable
fun TagScreen(
    id: Long,
    today: LocalDate,
    onOpenDay: (LocalDate, rated: Boolean) -> Unit,
    onOpenPeriod: (PeriodRecord) -> Unit,
    /** Montre le tag dans les pixels de cette année. */
    onShowInYear: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val model = tagsViewModel()
    val loaded by model.content.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val content = loaded ?: return
    val tag = content.tags.find { it.id == id }
    // Supprimé, ici ou par un import : il n'y a plus rien à montrer.
    LaunchedEffect(tag == null) { if (tag == null) onBack() }
    if (tag == null) return
    val impact = remember(content, id) { TagImpact.of(content.days, content.periods, id) }
    val found = remember(content, id) { tagged(content.days, content.periods, id) }
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val photos by remember(id) { app.database.tagDao().observePhotos(id) }.collectAsStateWithLifecycle(emptyList())

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(
                tag.name,
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { renaming = true }) { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.tag_rename)) }
            IconButton(onClick = { deleting = true }) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.tag_delete), Modifier.size(22.dp))
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item {
                Text(uses(impact), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodyMedium)
                if (photos.isNotEmpty()) PhotoPreview(photos, Modifier.padding(top = 10.dp))
                found.firstOrNull()?.let { latest ->
                    val year = minOf(latest.date, today).year
                    TextButton(onClick = { onShowInYear(year) }, contentPadding = PaddingValues(vertical = 8.dp)) {
                        Text(stringResource(R.string.tag_show_year))
                    }
                }
            }
            items(found, key = ::keyOf) { item ->
                when (item) {
                    is TaggedDay -> DayRow(item, today) { onOpenDay(item.date, item.day.score != null) }
                    is TaggedPeriod -> PeriodCard(item.record, content.categories, today.year) { onOpenPeriod(item.record) }
                }
            }
        }
    }
    if (renaming) {
        NameDialog(R.string.tag_rename, R.string.save, tag.name, content.tags, id, { renaming = false }) {
            model.rename(id, it)
            renaming = false
        }
    }
    if (deleting) DeleteDialog(tag, impact, { deleting = false }) { model.delete(id) }
}

private fun keyOf(item: Tagged): String = when (item) {
    is TaggedDay -> "${item.date}"
    is TaggedPeriod -> "period-${item.record.period.id}"
}

@Composable
private fun DayRow(item: TaggedDay, today: LocalDate, onOpen: () -> Unit) {
    val (day, score) = item.date to item.day.score
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreTile(score, 48.dp, 30.dp)
        Column(Modifier.weight(1f)) {
            Text(
                if (day.year == today.year) day.dayAndMonth() else "${day.dayAndMonth()} ${day.year}",
                color = PixelYearTheme.colors.mutedText,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                item.day.reason ?: score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NameDialog(title: Int, confirm: Int, initial: String, all: List<TagEntity>, except: Long?, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val key = TagRules.key(name)
    val taken = all.any { it.key == key && it.id != except }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { TagNameField(name, R.string.tag_name, taken) { name = it } },
        confirmButton = {
            TextButton(onClick = { onDone(TagRules.clean(name)) }, enabled = key.isNotEmpty() && !taken) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DeleteDialog(tag: TagEntity, impact: TagImpact, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tag_delete_question, tag.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (impact.days + impact.periods > 0) Text(stringResource(R.string.tag_delete_uses, uses(impact)))
                if (impact.emptiedPeriods > 0) {
                    Text(pluralStringResource(R.plurals.tag_delete_emptied, impact.emptiedPeriods, impact.emptiedPeriods))
                }
                Text(stringResource(R.string.tag_delete_detail))
            }
        },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.tag_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
