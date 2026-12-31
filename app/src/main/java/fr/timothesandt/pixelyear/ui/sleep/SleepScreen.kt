package fr.timothesandt.pixelyear.ui.sleep

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.sleep.SleepAccess
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.components.TimeDialog
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.settings.SectionTitle
import fr.timothesandt.pixelyear.ui.settings.SettingRow
import fr.timothesandt.pixelyear.ui.settings.Value
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import kotlinx.coroutines.launch

/** Réglage facultatif : lire la nuit dans Santé Connect pour demander au réveil comment on a dormi. */
@Composable
fun SleepScreen(onOpenData: () -> Unit, onBack: () -> Unit) {
    val model = sleepViewModel()
    val context = LocalContext.current
    val app = context.applicationContext as PixelYearApplication
    val settings by model.settings.collectAsStateWithLifecycle()
    val categories by model.categories.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.reminders.markOfferAnswered()
    }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        model.onAnswered()
        if (it.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !app.reminders.areAllowed()) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun request() {
        scope.launch { ask.launch(model.permissions()) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.sleep_title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp)) {
            Paragraph(R.string.sleep_intro)
            Paragraph(R.string.sleep_privacy)
            val access = model.access ?: return@Column
            val on = settings.enabled && access.canRead
            Status(access, settings.enabled, model.refused, ::request, context::openHealthConnect)
            if (on) {
                Choices(settings, categories.orEmpty(), model)
            } else if (access == SleepAccess.NOT_GRANTED || access.canRead) {
                Spacer(Modifier.size(12.dp))
                BigButton(stringResource(R.string.sleep_turn_on), onClick = ::request)
            }
            if (on) {
                SettingRow(
                    stringResource(R.string.sleep_data_title),
                    Modifier.clickable(onClick = onOpenData),
                    stringResource(R.string.sleep_data_detail),
                ) {}
            }
            if (settings.enabled) {
                Spacer(Modifier.size(16.dp))
                BigButton(
                    stringResource(R.string.sleep_stop),
                    onClick = model::stop,
                    colors = ScoreColors(PixelYearTheme.colors.surface, PixelYearTheme.colors.text),
                )
                Paragraph(R.string.sleep_stop_detail)
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun Paragraph(@StringRes text: Int) = Text(
    stringResource(text),
    Modifier.padding(top = 8.dp),
    color = PixelYearTheme.colors.mutedText,
    style = MaterialTheme.typography.bodyMedium,
)

/** Ce qui manque pour que ça marche, et le bouton qui le règle. */
@Composable
private fun Status(
    access: SleepAccess,
    enabled: Boolean,
    refused: Boolean,
    onAsk: () -> Unit,
    onOpenHealthConnect: () -> Unit,
) {
    when {
        access == SleepAccess.UNAVAILABLE -> Paragraph(R.string.sleep_unavailable)
        access == SleepAccess.UPDATE_NEEDED ->
            Problem(R.string.sleep_update_needed, R.string.sleep_install, onOpenHealthConnect)
        access == SleepAccess.NOT_GRANTED && refused ->
            Problem(R.string.sleep_refused, R.string.sleep_open_health_connect, onOpenHealthConnect)
        access == SleepAccess.NOT_GRANTED && enabled -> Paragraph(R.string.sleep_withdrawn)
        access == SleepAccess.BACKGROUND_REFUSED && enabled ->
            Problem(R.string.sleep_background_refused, R.string.settings_notifications_allow, onAsk)
        access == SleepAccess.BACKGROUND_UNSUPPORTED && enabled -> Paragraph(R.string.sleep_background_unsupported)
    }
}

@Composable
private fun Problem(@StringRes text: Int, @StringRes action: Int, onAction: () -> Unit) =
    SettingRow(stringResource(text)) { TextButton(onClick = onAction) { Text(stringResource(action)) } }

private enum class Picking { CATEGORY, FROM, TO }

@Composable
private fun Choices(settings: SleepSettings, categories: List<CriterionEntity>, model: SleepViewModel) {
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    val category = categories.find { it.id == settings.categoryId }

    SectionTitle(R.string.sleep_settings)
    SettingRow(
        stringResource(R.string.sleep_category),
        Modifier.clickable { picking = Picking.CATEGORY },
        if (category == null) stringResource(R.string.sleep_category_missing) else null,
    ) { Value(category?.name ?: stringResource(R.string.choose)) }
    SettingRow(
        stringResource(R.string.sleep_from),
        Modifier.clickable { picking = Picking.FROM },
        stringResource(R.string.sleep_from_detail),
    ) { Value(settings.from.label()) }
    SettingRow(stringResource(R.string.sleep_to), Modifier.clickable { picking = Picking.TO }) { Value(settings.to.label()) }
    SectionTitle(R.string.sleep_score_title)
    Paragraph(R.string.sleep_score_detail)
    Paragraph(R.string.sleep_score_yours)
    Spacer(Modifier.size(12.dp))

    val close = { picking = null }
    when (picking) {
        Picking.CATEGORY -> CategoryDialog(categories, settings.categoryId, close) {
            model.setCategory(it)
            close()
        }
        Picking.FROM -> TimeDialog(stringResource(R.string.sleep_from), settings.from, close) {
            model.setWindow(settings.startingAt(it))
            close()
        }
        Picking.TO -> TimeDialog(stringResource(R.string.sleep_to), settings.to, close) {
            model.setWindow(settings.endingAt(it))
            close()
        }
        null -> Unit
    }
}

@Composable
private fun CategoryDialog(
    categories: List<CriterionEntity>,
    selected: Long?,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.sleep_category)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            categories.forEach { category ->
                SettingRow(
                    category.name,
                    Modifier.fillMaxWidth()
                        .selectable(category.id == selected, role = Role.RadioButton) { onPick(category.id) },
                ) { RadioButton(category.id == selected, onClick = null) }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** L'écran de Santé Connect, ou sa page d'installation s'il manque. */
private fun Context.openHealthConnect() {
    val installed = HealthConnectClient.getSdkStatus(this) == HealthConnectClient.SDK_AVAILABLE
    val intent = if (installed) {
        Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
    } else {
        Intent(Intent.ACTION_VIEW, "market://details?id=com.google.android.apps.healthdata".toUri())
    }
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Ni Santé Connect ni magasin d'applications : l'explication reste à l'écran.
    }
}
