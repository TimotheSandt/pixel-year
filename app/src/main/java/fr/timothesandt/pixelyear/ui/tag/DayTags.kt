package fr.timothesandt.pixelyear.ui.tag

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagRefusal
import fr.timothesandt.pixelyear.domain.TagSuggestion
import fr.timothesandt.pixelyear.domain.refused
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Les tags d'une journée. Enregistrés tout de suite, comme l'étoile : ils ne ferment pas la journée. */
class DayTagsViewModel(private val app: PixelYearApplication, private val date: LocalDate) : ViewModel() {
    private val dao = app.database.tagDao()

    val stored: StateFlow<Pair<List<TagEntity>, Set<TagRefusal>>?> =
        combine(dao.observeDay(date), dao.observeDayRefusals(date)) { tags, refusals -> tags to refusals.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val actions = TagActions(
        onAdd = { name -> edit { dao.addToDay(date, name) } },
        onRemove = { name, again ->
            stored.value?.first?.find { it.name == name }?.let { tag -> edit { dao.removeFromDay(date, tag.id, again?.refused().orEmpty()) } }
        },
        onRefuse = { suggestion: TagSuggestion -> edit { dao.refuseForDay(date, suggestion.refused()) } },
    )

    private fun edit(change: suspend () -> Unit) {
        viewModelScope.launch {
            change()
            app.widgets.refresh()
        }
    }
}

/** [text] : ce qui est écrit pour la journée et ses moments, saisie en cours comprise. */
@Composable
fun DayTagSection(date: LocalDate, text: String) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model: DayTagsViewModel = viewModel(key = "tags-$date", factory = viewModelFactory { initializer { DayTagsViewModel(app, date) } })
    val stored by model.stored.collectAsStateWithLifecycle()
    val photos by remember(date) { app.database.photoDao().observe(date).map { all -> all.map { it.file } } }.collectAsStateWithLifecycle(emptyList())
    val (tags, refusals) = stored ?: return
    TagSection(tags.names(), refusals, text, model.actions, photos)
}
