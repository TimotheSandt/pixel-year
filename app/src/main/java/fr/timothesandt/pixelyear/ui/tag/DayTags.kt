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
import fr.timothesandt.pixelyear.data.PlacedTag
import fr.timothesandt.pixelyear.data.TagTarget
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

/** Les tags d'une journée, d'un moment ou d'une photo. Enregistrés tout de suite, comme l'étoile : ils ne ferment pas la journée. */
class PlacedTagsViewModel(private val app: PixelYearApplication, private val target: TagTarget) : ViewModel() {
    private val dao = app.database.tagDao()

    val stored: StateFlow<Pair<List<PlacedTag>, Set<TagRefusal>>?> =
        combine(dao.observe(target), dao.observeRefusals(target)) { tags, refusals -> tags to refusals.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val actions = TagActions(
        onAdd = { name -> edit { dao.add(target, name) } },
        onRemove = { name, again ->
            stored.value?.first?.find { it.tag.name == name }?.let { placed -> edit { dao.remove(target, placed.tag.id, again?.refused().orEmpty()) } }
        },
        onRefuse = { suggestion: TagSuggestion -> edit { dao.refuse(target, suggestion.refused()) } },
        onAccept = { name -> edit { dao.add(target, name, fromText = true) } },
    )

    private fun edit(change: suspend () -> Unit) {
        viewModelScope.launch {
            change()
            app.widgets.refresh()
        }
    }
}

@Composable
internal fun placedTagsViewModel(target: TagTarget): PlacedTagsViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(key = "tags-${target.code}", factory = viewModelFactory { initializer { PlacedTagsViewModel(app, target) } })
}

/** Ceux qu'un passage a posés, et s'il avait l'IA. */
internal fun List<PlacedTag>.automatic(): Map<String, Boolean> = filter { it.run != null }.associate { it.tag.name to (it.byAi == true) }

/** [text] : ce qui est écrit pour la journée et ses moments, saisie en cours comprise. */
@Composable
fun DayTagSection(date: LocalDate, text: String) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model = placedTagsViewModel(TagTarget.Day(date))
    val stored by model.stored.collectAsStateWithLifecycle()
    val photos by remember(date) { app.database.photoDao().observe(date).map { all -> all.map { it.file } } }.collectAsStateWithLifecycle(emptyList())
    val elsewhere by remember(date) { app.database.tagDao().observeFromElsewhere(date) }.collectAsStateWithLifecycle(emptyList())
    val (tags, refusals) = stored ?: return
    TagSection(tags.map { it.tag }.names(), refusals, text, model.actions, photos, tags.automatic(), elsewhere.names())
}

/** Les tags d'un moment enregistré. [text] : ce qui y est écrit, saisie en cours comprise. */
@Composable
fun MomentTagSection(id: Long, text: String) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val model = placedTagsViewModel(TagTarget.Moment(id))
    val stored by model.stored.collectAsStateWithLifecycle()
    val photos by remember(id) { app.database.photoDao().observeMoment(id).map { all -> all.map { it.file } } }.collectAsStateWithLifecycle(emptyList())
    val (tags, refusals) = stored ?: return
    TagSection(tags.map { it.tag }.names(), refusals, text, model.actions, photos, tags.automatic())
}
