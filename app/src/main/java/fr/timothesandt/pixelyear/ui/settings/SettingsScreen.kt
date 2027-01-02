package fr.timothesandt.pixelyear.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.AddCategoryDialog
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.TimeDialog
import fr.timothesandt.pixelyear.ui.components.scoreColors
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.map.OnlineMapRow
import fr.timothesandt.pixelyear.ui.place.OnlineAddressQuestion
import fr.timothesandt.pixelyear.ui.place.rememberPlaceSwitch
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalTime

@Composable
fun SettingsScreen(
    onOpenSleep: () -> Unit,
    onOpenAddresses: () -> Unit,
    onCompletePhotos: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenWriter: () -> Unit,
    onOpenOnline: () -> Unit,
    onBack: () -> Unit,
) {
    val model = settingsViewModel()
    val settings by model.settings.collectAsStateWithLifecycle()
    val criteria by model.criteria.collectAsStateWithLifecycle()
    val sleep by model.sleep.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.settings_title, onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp),
        ) {
            DayEndSection(settings.dayEnd, model::setDayEnd)
            ReminderSection(settings.reminder, model::setReminder)
            val categories = criteria ?: return@Column
            CategoryReminderSection(categories.filter { !it.archived }, model::setCategoryReminder)
            SettingRow(
                stringResource(R.string.sleep_title),
                Modifier.clickable(onClick = onOpenSleep),
                stringResource(R.string.sleep_row_detail),
            ) { Value(stringResource(if (sleep.enabled) R.string.sleep_on else R.string.sleep_off)) }
            PlaceRow()
            SettingRow(
                stringResource(R.string.address_files_title),
                Modifier.clickable(onClick = onOpenAddresses),
                stringResource(R.string.address_files_row),
            ) {}
            AddressRow()
            OnlineMapRow()
            AiRow(onOpenAi)
            ReportRow(onOpenWriter, onOpenOnline)
            CriteriaSection(categories, model)
            ThresholdSection(settings.thresholds, model::setThresholds)
            BackupSection(model)
            CompletePhotosRow(onCompletePhotos)
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun SectionTitle(title: Int) = Text(
    stringResource(title),
    Modifier.padding(top = 20.dp, bottom = 2.dp).semantics { heading() },
    color = PixelYearTheme.colors.mutedText,
    style = MaterialTheme.typography.bodyMedium,
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            detail?.let {
                Text(it, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
            }
        }
        trailing()
    }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}

@Composable
internal fun Value(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)

@Composable
private fun PlaceRow() {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val enabled by app.places.enabled.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(app.locator.isAllowed()) }
    // L'accord se change dans les réglages d'Android.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = app.locator.isAllowed() }
    val switch = rememberPlaceSwitch { allowed = app.locator.isAllowed() }
    val blocked = enabled && !allowed
    SettingRow(
        title = stringResource(R.string.settings_place),
        detail = stringResource(if (blocked) R.string.settings_place_denied else R.string.settings_place_detail),
        modifier = Modifier.toggleable(enabled && allowed, role = Role.Switch) { switch(it) },
    ) { Switch(enabled && allowed, onCheckedChange = null) }
}

/** Coupé au départ : les coordonnées des lieux sortent alors du téléphone. */
@Composable
private fun AddressRow() {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    if (!remember { app.addressFinder.isAvailable() }) return
    val online by app.places.online.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    SettingRow(
        title = stringResource(R.string.settings_address),
        detail = stringResource(if (online) R.string.settings_address_on else R.string.settings_address_off),
        modifier = Modifier.toggleable(online, role = Role.Switch) { if (it) asking = true else app.places.setOnline(false) },
    ) { Switch(online, onCheckedChange = null) }
    if (asking) {
        OnlineAddressQuestion({ asking = false }) {
            asking = false
            app.places.setOnline(true)
        }
    }
}

/** Qui écrit le rapport d'une année. Personne au départ : le récap de l'app n'en a pas besoin. */
@Composable
private fun ReportRow(onOpenWriter: () -> Unit, onOpenOnline: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val reports = app.reports
    val model by app.phoneWriter.model.state.collectAsStateWithLifecycle()
    val online by app.onlineWriter.setup.collectAsStateWithLifecycle()
    val writer by reports.writer.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val names = mapOf(ReportWriter.NOBODY to R.string.report_writer_nobody, ReportWriter.PHONE to R.string.report_writer_phone, ReportWriter.APP to R.string.report_writer_app, ReportWriter.ONLINE to R.string.report_writer_online)
    val details = mapOf(
        ReportWriter.NOBODY to R.string.report_writer_nobody_detail,
        ReportWriter.PHONE to R.string.report_writer_phone_detail,
        ReportWriter.APP to R.string.report_writer_app_detail,
        ReportWriter.ONLINE to R.string.report_writer_online_detail,
    )
    SettingRow(
        stringResource(R.string.report_writer),
        Modifier.clickable { choosing = true },
        stringResource(R.string.report_writer_detail),
    ) { Value(stringResource(names.getValue(writer))) }
    // Aussi quand elle n'est plus choisie : sinon ses 2,5 Go resteraient sans que rien ne le dise.
    if (writer == ReportWriter.PHONE || model is ModelFile.State.Ready) {
        SettingRow(
            stringResource(R.string.writer_title),
            Modifier.clickable(onClick = onOpenWriter),
            stringResource(if (model is ModelFile.State.Ready) R.string.writer_row_ready else R.string.writer_row_absent),
        ) { Value(stringResource(if (model is ModelFile.State.Ready) R.string.sleep_on else R.string.sleep_off)) }
    }
    // Aussi quand il n'est plus choisi, tant qu'il reste une clé à effacer.
    if (writer == ReportWriter.ONLINE || online.keyEnding != null) {
        SettingRow(
            stringResource(R.string.online_title),
            Modifier.clickable(onClick = onOpenOnline),
            stringResource(if (online.keyEnding != null) R.string.online_row_key else R.string.online_row_no_key),
        ) { Value(stringResource(if (online.target != null) R.string.sleep_on else R.string.sleep_off)) }
    }
    if (!choosing) return
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.report_writer)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                ReportWriter.entries.forEach {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(it == writer, role = Role.RadioButton) {
                            reports.setWriter(it)
                            choosing = false
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(it == writer, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(stringResource(names.getValue(it)), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(details.getValue(it)), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AiRow(onOpen: () -> Unit) {
    val ai = (LocalContext.current.applicationContext as PixelYearApplication).localAi
    val state by ai.model.state.collectAsStateWithLifecycle()
    SettingRow(
        stringResource(R.string.ai_title),
        Modifier.clickable(onClick = onOpen),
        stringResource(R.string.ai_row_detail),
    ) { Value(stringResource(if (state is ModelFile.State.Ready) R.string.sleep_on else R.string.sleep_off)) }
}

/** Seulement s'il reste d'anciennes photos à compléter ou à reconnaître. */
@Composable
private fun CompletePhotosRow(onOpen: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val remaining by remember { app.photoCompleter.remaining }.collectAsStateWithLifecycle(emptyList())
    if (remaining.isEmpty()) return
    val count = remaining.count { it.state != SearchState.IGNORED }
    SettingRow(
        stringResource(R.string.complete_row),
        Modifier.clickable(onClick = onOpen),
        if (count > 0) {
            pluralStringResource(R.plurals.complete_row_detail, count, count)
        } else {
            pluralStringResource(R.plurals.complete_row_left, remaining.size, remaining.size)
        },
    ) {}
}

/** Jusqu'à quelle heure on est encore la veille. */
@Composable
private fun DayEndSection(end: DayEnd, onChange: (DayEnd) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    SectionTitle(R.string.settings_day)
    SettingRow(
        title = stringResource(R.string.settings_day_end),
        detail = dayEndDetail(end),
        modifier = Modifier.clickable { choosing = true },
    ) { Value(hourLabel(end)) }
    if (!choosing) return
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.settings_day_end)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (0..DayEnd.LATEST).map(::DayEnd).forEach {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(it == end, role = Role.RadioButton) {
                            onChange(it)
                            choosing = false
                        },
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(it == end, onClick = null)
                        Text(hourLabel(it), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Text(stringResource(R.string.settings_day_end_note), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun hourLabel(end: DayEnd): String =
    if (end.hour == 0) stringResource(R.string.midnight) else stringResource(R.string.hour, end.hour)

@Composable
private fun dayEndDetail(end: DayEnd): String =
    if (end.hour == 0) stringResource(R.string.settings_day_end_midnight) else stringResource(R.string.settings_day_end_late, hourLabel(end))

@Composable
private fun ReminderSection(reminder: ReminderSettings, onChange: (ReminderSettings) -> Unit) {
    val context = LocalContext.current
    val reminders = (context.applicationContext as PixelYearApplication).reminders
    var allowed by rememberSaveable { mutableStateOf(reminders.areAllowed()) }
    // L'accord se change dans les réglages d'Android : relu à chaque retour.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = reminders.areAllowed() }
    var picking by rememberSaveable { mutableStateOf(false) }

    SectionTitle(R.string.settings_reminder)
    if (!allowed) {
        SettingRow(stringResource(R.string.settings_notifications_off)) {
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                },
            ) { Text(stringResource(R.string.settings_notifications_allow)) }
        }
    }
    SettingRow(
        title = stringResource(R.string.settings_reminder_time),
        detail = stringResource(R.string.settings_reminder_time_detail),
        modifier = Modifier.clickable { picking = true },
    ) { Value(reminder.evening.label()) }
    SettingRow(
        title = stringResource(R.string.settings_follow_up),
        detail = stringResource(R.string.settings_follow_up_detail, ReminderSettings.MORNING.label()),
        modifier = Modifier.toggleable(reminder.followUp, role = Role.Switch) {
            onChange(reminder.copy(followUp = it))
        },
    ) { Switch(reminder.followUp, onCheckedChange = null) }

    if (picking) {
        TimeDialog(stringResource(R.string.settings_reminder_time), reminder.evening, onDismiss = { picking = false }) {
            onChange(reminder.copy(evening = it))
            picking = false
        }
    }
}

/** Une heure facultative par catégorie : le matin pour le sommeil, par exemple. */
@Composable
private fun CategoryReminderSection(categories: List<CriterionEntity>, onChange: (Long, LocalTime?) -> Unit) {
    if (categories.isEmpty()) return
    val app = LocalContext.current.applicationContext as PixelYearApplication
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.reminders.markOfferAnswered()
    }

    SectionTitle(R.string.settings_category_reminders)
    Text(
        stringResource(R.string.settings_category_reminders_detail),
        color = PixelYearTheme.colors.mutedText,
        style = MaterialTheme.typography.bodySmall,
    )
    categories.forEach { category ->
        val label = stringResource(R.string.settings_category_reminder_edit, category.name)
        SettingRow(category.name, Modifier.clickable(onClickLabel = label) { editingId = category.id }) {
            Value(category.reminderTime?.label() ?: stringResource(R.string.settings_no_reminder))
        }
    }
    categories.find { it.id == editingId }?.let { category ->
        TimeDialog(
            title = stringResource(R.string.settings_category_reminder_edit, category.name),
            initial = category.reminderTime ?: DEFAULT_CATEGORY_TIME,
            onDismiss = { editingId = null },
            onRemove = category.reminderTime?.let {
                {
                    onChange(category.id, null)
                    editingId = null
                }
            },
        ) {
            onChange(category.id, it)
            editingId = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !app.reminders.areAllowed()) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

private val DEFAULT_CATEGORY_TIME = LocalTime.of(9, 0)

@Composable
private fun CriteriaSection(criteria: List<CriterionEntity>, model: SettingsViewModel) {
    val (archived, active) = criteria.partition { it.archived }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }

    SectionTitle(R.string.settings_criteria)
    active.forEach { criterion ->
        SettingRow(criterion.name) {
            IconButton(onClick = { editingId = criterion.id }) {
                Icon(
                    painterResource(R.drawable.ic_edit),
                    stringResource(R.string.settings_criterion_edit, criterion.name),
                    Modifier.size(20.dp),
                )
            }
        }
    }
    TextButton(onClick = { adding = true }) {
        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.settings_criterion_add), style = MaterialTheme.typography.bodyMedium)
    }
    if (archived.isNotEmpty()) {
        SectionTitle(R.string.settings_archived)
        archived.forEach { criterion ->
            SettingRow(criterion.name) {
                TextButton(onClick = { model.restoreCriterion(criterion.id) }) {
                    Text(stringResource(R.string.settings_restore))
                }
                IconButton(onClick = { model.askToDelete(criterion) }) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        stringResource(R.string.delete_category_named, criterion.name),
                        Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    model.deletion?.let { pending ->
        DeleteCategoryDialog(
            pending = pending,
            onCancel = model::cancelDeletion,
            onArchive = {
                model.cancelDeletion()
                model.archiveCriterion(pending.category.id)
            },
            onDelete = model::confirmDeletion,
        )
    }
    if (adding) {
        AddCategoryDialog(criteria, onDismiss = { adding = false }) {
            model.addCriterion(it)
            adding = false
        }
    }
    active.find { it.id == editingId }?.let { criterion ->
        EditCriterionDialog(
            criterion = criterion,
            all = criteria,
            position = active.indexOf(criterion),
            count = active.size,
            onMove = { model.moveCriterion(criterion.id, it) },
            onArchive = {
                model.archiveCriterion(criterion.id)
                editingId = null
            },
            onDelete = {
                model.askToDelete(criterion)
                editingId = null
            },
            onRename = {
                model.renameCriterion(criterion.id, it)
                editingId = null
            },
            onDismiss = { editingId = null },
        )
    }
}

@Composable
private fun ThresholdSection(thresholds: MemorableThresholds, onChange: (MemorableThresholds) -> Unit) {
    var editingHigh by rememberSaveable { mutableStateOf<Boolean?>(null) }

    SectionTitle(R.string.settings_memorable)
    ThresholdRow(R.string.settings_high, thresholds.high) { editingHigh = true }
    ThresholdRow(R.string.settings_low, thresholds.low) { editingHigh = false }

    when (editingHigh) {
        true -> ThresholdDialog(
            title = R.string.settings_high,
            initial = thresholds.high,
            allowed = thresholds.low + 1..Score.MAX,
            onDismiss = { editingHigh = null },
        ) {
            onChange(thresholds.copy(high = it))
            editingHigh = null
        }
        false -> ThresholdDialog(
            title = R.string.settings_low,
            initial = thresholds.low,
            allowed = Score.MIN..<thresholds.high,
            onDismiss = { editingHigh = null },
        ) {
            onChange(thresholds.copy(low = it))
            editingHigh = null
        }
        null -> Unit
    }
}

@Composable
private fun ThresholdRow(title: Int, score: Int, onEdit: () -> Unit) {
    SettingRow(stringResource(title), Modifier.clickable(onClick = onEdit)) {
        Spacer(Modifier.size(22.dp).background(scoreColors(score).background, PixelShape))
        Value(Score.format(score))
    }
}

@Composable
private fun BackupSection(model: SettingsViewModel) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> model.export(uri, photos = false, videos = false) }
    }
    // Gardé pendant que la personne choisit où ranger le fichier.
    var withPhotos by rememberSaveable { mutableStateOf(false) }
    var withVideos by rememberSaveable { mutableStateOf(false) }
    val createArchive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let { uri -> model.export(uri, withPhotos, withVideos) }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::readImport) }
    var noPicker by rememberSaveable { mutableStateOf(false) }
    fun orExplain(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        noPicker = true
    }
    val quiet = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text)

    val fileName = "pixel-year-${app.now().toLocalDate()}"

    BackupDialogs(model) { photos, videos ->
        withPhotos = photos
        withVideos = videos
        orExplain { if (photos || videos) createArchive.launch("$fileName.zip") else create.launch("$fileName.json") }
    }
    SectionTitle(R.string.settings_data)
    Text(
        stringResource(R.string.settings_data_detail),
        Modifier.padding(top = 4.dp, bottom = 10.dp),
        color = PixelYearTheme.colors.mutedText,
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton(
            stringResource(R.string.settings_export),
            onClick = { model.prepareExport { orExplain { create.launch("$fileName.json") } } },
            modifier = Modifier.weight(1f),
            colors = quiet,
        )
        BigButton(
            stringResource(R.string.settings_import),
            // Tous les types : beaucoup d'apps de fichiers ne reconnaissent pas le JSON.
            onClick = { orExplain { open.launch(arrayOf("*/*")) } },
            modifier = Modifier.weight(1f),
            colors = quiet,
        )
    }
    if (noPicker) MessageDialog(stringResource(R.string.backup_no_picker)) { noPicker = false }
}
