package fr.timothesandt.pixelyear.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.download.Downloadable
import fr.timothesandt.pixelyear.ui.photo.fileSize
import fr.timothesandt.pixelyear.ui.theme.ButtonShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Une ligne de la liste. [detail] distingue deux mêmes noms. */
data class DownloadChoice(val file: Downloadable, val detail: String)

/**
 * Chercher un fichier par son nom, puis le prendre. Aucun n'est mis en avant : la liste reste vide tant que rien n'est écrit,
 * sauf ceux [underway], déjà demandés.
 */
@Composable
fun DownloadSearch(label: Int, underway: List<DownloadChoice>, search: (String) -> List<DownloadChoice>) {
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        underway.forEach {
            Name(it)
            DownloadPart(it.file)
        }
        OutlinedTextField(query, { query = it.take(LONGEST) }, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true, shape = ButtonShape)
        if (query.isBlank()) return@Column
        val found = search(query.trim()).filter { one -> underway.none { it.file.id == one.file.id } }
        if (found.isEmpty() && underway.isEmpty()) Text(stringResource(R.string.download_not_found), style = MaterialTheme.typography.bodyMedium)
        found.take(MOST).forEach { choice ->
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = choice.file.id.takeIf { it != open } }.heightIn(min = 48.dp), Arrangement.Center) { Name(choice) }
            if (open == choice.file.id) DownloadPart(choice.file)
        }
        if (found.size > MOST) Text(stringResource(R.string.download_more), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Name(choice: DownloadChoice) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(choice.file.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Text(choice.detail, color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    }
    Text(fileSize(choice.file.bytes), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
}

private const val LONGEST = 60
private const val MOST = 8
