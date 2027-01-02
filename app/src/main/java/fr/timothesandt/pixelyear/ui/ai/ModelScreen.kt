package fr.timothesandt.pixelyear.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.online.ListedModel
import fr.timothesandt.pixelyear.online.OnlineFormat
import fr.timothesandt.pixelyear.online.OnlineWriter
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Choisir le modèle d'une connexion : ceux que l'app conseille, ceux du service, ou un autre écrit à la main. */
@Composable
fun ModelScreen(id: String, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val all by app.onlineWriter.models.collectAsStateWithLifecycle()
    var typed by rememberSaveable { mutableStateOf("") }
    val connection = connections.find { it.id == id }
    if (connection == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    // Ouvrir ce choix est la demande de la personne. Une liste de moins de six heures n'est pas relue.
    // Une fois seulement : tourner le téléphone ne touche rien.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id) {
        if (!asked) app.onlineWriter.readModels(connection)
        asked = true
    }
    val models = all[id] ?: OnlineWriter.Models()
    val provider = connection.provider
    val wanted = typed.trim()
    val suggested = remember(provider, wanted) { provider.suggested.map { ListedModel(it.model, it.model, it.price) }.filter { it.matches(wanted) } }
    val listed = remember(models.list, wanted) { models.list?.models.orEmpty().filter { it.matches(wanted) } }
    fun pick(model: ListedModel) {
        app.connections.setModel(id, model.id, model.price.takeIf { provider.priceOf(model.id) == null })
        onBack()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        BackHeader(R.string.online_model, onBack)
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(20.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Muted(stringResource(R.string.models_what))
                    Field(typed, R.string.models_search, KeyboardType.Ascii) { typed = it }
                }
            }
            if (OnlineFormat.isModel(wanted) && (suggested + listed).none { it.id == wanted }) {
                item { ModelRow(stringResource(R.string.models_use, wanted), null, priceText(provider.priceOf(wanted)), false) { pick(ListedModel(wanted, wanted)) } }
            }
            if (suggested.isNotEmpty()) {
                item { Title(R.string.models_suggested) }
                items(suggested, { "s " + it.id }) { ModelRow(it.id, null, priceText(it.price), it.id == connection.model) { pick(it) } }
            }
            item {
                Title(R.string.models_listed)
                ListState(models, connection.canList, connection.service) { app.onlineWriter.readModels(connection, again = true) }
            }
            items(listed, { "l " + it.id }) { model ->
                ModelRow(model.name, model.id.takeIf { it != model.name }, priceText(model.price ?: provider.priceOf(model.id)), model.id == connection.model) { pick(model) }
            }
            if (listed.isEmpty() && models.list != null && !models.reading) item { Muted(stringResource(R.string.download_not_found)) }
        }
    }
}

private fun ListedModel.matches(wanted: String) = wanted.isEmpty() || wanted.lowercase() in id.lowercase() || wanted.lowercase() in name.lowercase()

@Composable
private fun ListState(models: OnlineWriter.Models, canList: Boolean, service: String, onRead: () -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (models.reading) {
            Text(stringResource(R.string.models_reading, service), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = PixelYearTheme.colors.text)
            return@Column
        }
        models.failed?.let {
            Text(failureText(it, service), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Muted(stringResource(R.string.models_by_hand))
        }
        models.list?.let { list -> Muted(stringResource(R.string.models_read_at, service, list.readAt.toLocalDate().dayAndMonth(), "%02d:%02d".format(list.readAt.hour, list.readAt.minute))) }
        if (canList) TextButton(onClick = onRead) { Text(stringResource(R.string.models_again)) } else Muted(stringResource(R.string.models_need_key))
    }
}

@Composable
private fun ModelRow(name: String, id: String?, price: String, selected: Boolean, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, role = Role.RadioButton, onClick = onPick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            id?.let { Muted(it) }
            Muted(price)
        }
    }
    HorizontalDivider(color = PixelYearTheme.colors.line)
}
