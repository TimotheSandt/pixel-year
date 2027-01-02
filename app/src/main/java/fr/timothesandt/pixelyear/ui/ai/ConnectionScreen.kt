package fr.timothesandt.pixelyear.ui.ai

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.OnlineFormat
import fr.timothesandt.pixelyear.online.Price
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.components.BigButton
import fr.timothesandt.pixelyear.ui.components.ScoreColors
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Choisir le service à relier. */
@Composable
fun ProvidersScreen(onPick: (Provider) -> Unit, onBack: () -> Unit) {
    // Une seule colonne quand le texte est agrandi : un nom ne se coupe pas.
    val columns = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.ais_add, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.providers_what), style = MaterialTheme.typography.bodyLarge)
            Provider.entries.chunked(columns).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { ProviderTile(it, Modifier.weight(1f).fillMaxHeight()) { onPick(it) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ProviderTile(provider: Provider, modifier: Modifier, onPick: () -> Unit) {
    Surface(onPick, modifier.heightIn(min = 88.dp), shape = ButtonShape, color = PixelYearTheme.colors.surface, contentColor = PixelYearTheme.colors.text, border = BorderStroke(1.dp, PixelYearTheme.colors.line)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(providerTitle(provider), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(provider.maker))
        }
    }
}

/** Relier un service : son nom, sa clé, et son adresse s'il n'en a pas une connue. */
@Composable
fun NewConnectionScreen(provider: Provider, onAdded: (Connection) -> Unit, onBack: () -> Unit) {
    val connections = (LocalContext.current.applicationContext as PixelYearApplication).connections
    Frame(providerTitle(provider), onBack) {
        Tip(provider)
        ConnectionForm(provider, null, R.string.add) { name, address, key ->
            val added = connections.add(provider, name, address, key)
            added?.let(onAdded)
            added != null
        }
    }
}

/** Une connexion déjà là : son modèle, son prix, l'essayer, lui confier le rapport, puis la corriger ou l'effacer. */
@Composable
fun ConnectionScreen(id: String, onPickModel: (Connection) -> Unit, onConsent: () -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val chosen by app.connections.chosen.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf(false) }
    var pricing by rememberSaveable { mutableStateOf(false) }
    val connection = connections.find { it.id == id }
    if (connection == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    Frame(connection.name, onBack) {
        Text(connectionStatus(connection), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Line(R.string.online_model, connection.model.ifEmpty { stringResource(R.string.ais_no_model) }, R.string.ais_change_model) { onPickModel(connection) }
        if (connection.model.isNotEmpty()) {
            Line(R.string.price_title, priceText(connection.price), R.string.price_change) { pricing = true }
            if (connection.price != null) Muted(stringResource(if (connection.ownPrice != null) R.string.price_from_you else if (connection.listedPrice != null) R.string.price_from_list else R.string.price_from_app))
        }
        TestPart(connection)
        if (writer == ReportWriter.ONLINE && chosen == id) {
            Text(stringResource(R.string.connection_writes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        } else {
            BigButton(
                stringResource(R.string.connection_choose),
                {
                    app.reports.setWriter(connection)
                    onConsent()
                },
                enabled = connection.isReady,
            )
        }
        Title(R.string.connection_settings)
        ConnectionForm(connection.provider, connection, R.string.online_save) { name, address, key ->
            app.onlineWriter.forgetTest(id)
            app.connections.edit(id, name, address, key)
        }
        if (connection.keyEnding != null) TextButton(
            onClick = {
                app.onlineWriter.forgetTest(id)
                app.connections.forgetKey(id)
            },
        ) { Text(stringResource(R.string.online_key_delete)) }
        TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.connection_delete)) }
    }
    if (pricing) PriceDialog(connection, { pricing = false }) {
        app.connections.setPrice(id, it)
        pricing = false
    }
    if (!deleting) return
    AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.connection_delete_question, connection.name)) },
        text = { Text(stringResource(R.string.connection_delete_detail)) },
        confirmButton = { TextButton(onClick = { app.reports.delete(connection) }) { Text(stringResource(R.string.ai_delete_confirm)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Frame(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
    }
}

@Composable
private fun Tip(provider: Provider) = Text(
    stringResource(provider.tip),
    Modifier.fillMaxWidth().background(PixelYearTheme.colors.surface, ButtonShape).padding(14.dp),
    style = MaterialTheme.typography.bodyMedium,
)

/** Une valeur, et le geste qui la change. Toute la ligne se touche. */
@Composable
private fun Line(title: Int, value: String, action: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = stringResource(action), role = Role.Button, onClick = onClick),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Muted(stringResource(title))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
    Text(stringResource(R.string.change), style = MaterialTheme.typography.labelLarge)
}

/** [onSave] : faux si le téléphone n'a pas pu chiffrer la clé. */
@Composable
private fun ConnectionForm(provider: Provider, before: Connection?, action: Int, onSave: (String, String, String) -> Boolean) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(before?.name ?: provider.title.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(before?.address.orEmpty()) }
    // Jamais `rememberTextFieldState`, qui se sauve : Android écrirait la clé, en clair, dans l'état de l'écran.
    val typed = remember { TextFieldState() }
    val key = typed.text.toString()
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val checked = provider.address ?: OnlineFormat.address(address, provider)
    val isKeyFine = key.isBlank() || OnlineFormat.isKey(key.trim())
    if (provider.address == null) {
        Field(address, R.string.online_address, KeyboardType.Uri, R.string.online_address_wrong.takeIf { address.isNotBlank() && checked == null }) {
            address = it
            saved = null
        }
        // Ce qu'il faut savoir de l'adresse d'Ollama est déjà en haut de l'écran.
        if (provider != Provider.OLLAMA) Muted(stringResource(R.string.online_address_detail))
    }
    before?.keyEnding?.let { Text(keyText(it).orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold) }
    OutlinedSecureTextField(
        typed,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(if (before?.keyEnding != null) R.string.online_key_replace else if (provider.needsKey) R.string.online_key else R.string.online_key_optional)) },
        supportingText = if (isKeyFine) null else ({ Text(stringResource(R.string.online_key_wrong)) }),
        isError = !isKeyFine,
        // Sans cela, la dernière lettre tapée reste lisible un moment.
        textObfuscationMode = TextObfuscationMode.Hidden,
        shape = ButtonShape,
    )
    provider.keyPage?.let { page -> TextButton(onClick = { context.browse(page) }) { Text(stringResource(R.string.online_key_get, page.toUri().host.orEmpty())) } }
    Muted(stringResource(R.string.online_key_safe))
    if (provider.address == null && before?.keyEnding != null) Muted(stringResource(R.string.online_key_server))
    Field(name, R.string.connection_name, KeyboardType.Text) {
        name = it.take(Connection.LONGEST_NAME)
        saved = null
    }
    val isNew = before == null
    val changed = isNew || key.isNotBlank() || name.trim() != before.name || checked != before.address
    val canSave = checked != null && isKeyFine && changed && (!isNew || !provider.needsKey || key.isNotBlank())
    BigButton(
        stringResource(action),
        {
            saved = onSave(name, checkNotNull(checked), key)
            if (saved == true) {
                address = checked
                typed.clearText()
            }
        },
        enabled = canSave,
        // Éteint, il se voit éteint. Pour une connexion déjà là, ce n'est pas le geste principal de l'écran.
        colors = PixelYearTheme.colors.let { if (!canSave) ScoreColors(it.surface, it.mutedText) else if (isNew) ScoreColors(it.text, it.background) else ScoreColors(it.surface, it.text) },
    )
    val message = if (saved == false) R.string.online_error_vault else if (saved == true && !isNew && key.isEmpty()) R.string.online_saved else null
    if (message != null) Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
}

/** La page du service, dans le navigateur : l'app n'y va pas elle-même. */
private fun Context.browse(page: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
    } catch (_: ActivityNotFoundException) {
        // Pas de navigateur : l'adresse est écrite sur le bouton.
    }
}

/** Le prix que le service annonce, pour que les estimations soient justes. */
@Composable
private fun PriceDialog(connection: Connection, onDismiss: () -> Unit, onSave: (Price?) -> Unit) {
    var read by rememberSaveable { mutableStateOf(connection.price?.let { plainRate(it.read) }.orEmpty()) }
    var written by rememberSaveable { mutableStateOf(connection.price?.let { plainRate(it.written) }.orEmpty()) }
    val price = read.toPrice()?.let { first -> written.toPrice()?.let { Price(first, it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.price_change)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Muted(stringResource(R.string.price_what))
                Field(read, R.string.price_read, KeyboardType.Decimal, R.string.price_wrong.takeIf { read.isNotBlank() && read.toPrice() == null }) { read = it }
                Field(written, R.string.price_written, KeyboardType.Decimal, R.string.price_wrong.takeIf { written.isNotBlank() && written.toPrice() == null }) { written = it }
                if (connection.ownPrice != null) TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.price_reset)) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(price) }, enabled = price != null) { Text(stringResource(R.string.online_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun String.toPrice(): Double? = trim().replace(',', '.').takeIf { text -> text.isNotEmpty() && text.all { it in '0'..'9' || it == '.' } }?.toDoubleOrNull()?.takeIf { it <= 10_000 }

@Composable
internal fun Field(value: String, label: Int, keyboard: KeyboardType, error: Int? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(),
    label = { Text(stringResource(label)) },
    supportingText = error?.let { { Text(stringResource(it)) } },
    isError = error != null,
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard, imeAction = ImeAction.Next),
    singleLine = true,
    shape = ButtonShape,
)
