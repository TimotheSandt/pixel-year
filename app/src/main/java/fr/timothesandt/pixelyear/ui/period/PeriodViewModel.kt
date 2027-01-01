package fr.timothesandt.pixelyear.ui.period

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodTags
import fr.timothesandt.pixelyear.data.TagTarget
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.data.removalOf
import fr.timothesandt.pixelyear.domain.PeriodProblem
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.TagRefusal
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.domain.refused
import fr.timothesandt.pixelyear.photo.CopyFailure
import fr.timothesandt.pixelyear.photo.isVideo
import fr.timothesandt.pixelyear.ui.photo.PeriodPhotoSource
import fr.timothesandt.pixelyear.ui.photo.PhotoSource
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.tag.TagActions
import fr.timothesandt.pixelyear.ui.tag.automatic
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Ce que la personne est en train de saisir. */
data class PeriodForm(
    val start: LocalDate,
    val end: LocalDate,
    val score: Int? = null,
    val text: String = "",
    /** Notes de catégories, par identifiant. */
    val categories: Map<Long, Int> = emptyMap(),
    val memorable: Boolean = false,
    /** Photos choisies pour une période pas encore enregistrée : leurs adresses, rien n'est copié avant. */
    val photos: List<String> = emptyList(),
    /** Noms de ses tags, et propositions refusées : enregistrés avec elle. */
    val tags: List<String> = emptyList(),
    val refusals: Set<TagRefusal> = emptySet(),
)

/** Ce que l'écran doit dire de la saisie. */
data class PeriodCheck(
    val days: Int,
    /** Jours qui ont leur propre note : celle de la période ne les change pas. */
    val alreadyNoted: Int,
    val problem: PeriodProblem?,
    val allCategories: List<CriterionEntity>,
) {
    val canSave: Boolean get() = problem == null
}

/** [id] vaut 0 pour une nouvelle période, proposée de [start] à [end]. */
class PeriodViewModel(
    val id: Long,
    start: LocalDate,
    end: LocalDate,
    private val app: PixelYearApplication,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val periods = app.database.periodDao()
    private val criteria = app.database.criterionDao()

    /** Photos déjà copiées d'une période enregistrée. */
    val storedPhotos: StateFlow<Int> = periods.observePhotos(id).map { it.size }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Leurs copies, que l'IA des tags peut regarder. */
    val photoFiles: StateFlow<List<String>> = periods.observePhotos(id).map { photos -> photos.map { it.file } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Ceux qu'un passage a posés, et s'il avait l'IA. */
    val automaticTags: StateFlow<Map<String, Boolean>> = app.database.tagDao().observe(TagTarget.Period(id)).map { it.automatic() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Photos et vidéos qui n'ont pas pu être copiées : la période n'a pas été enregistrée, pour le dire avant. */
    var refused by mutableStateOf<Map<String, CopyFailure>>(emptyMap())
        private set

    /** Enregistrement en cours : une vidéo peut prendre du temps. */
    var saving by mutableStateOf(false)
        private set

    /** Ses photos : tout de suite pour une période enregistrée, avec la saisie pour une nouvelle. */
    fun photoSource(): PhotoSource {
        val current = checkNotNull(form)
        return if (id != 0L) PeriodPhotoSource(app, id, current.start, current.end) else Draft(current.start, current.end)
    }

    private inner class Draft(override val first: LocalDate, override val last: LocalDate) : PhotoSource {
        override val isPeriod = true
        override val photos = snapshotFlow { form?.photos.orEmpty() }
            .map { all -> all.map { ShownPhoto(it, isVideo(app, it.toUri())) } }.flowOn(Dispatchers.IO)
        override suspend fun add(addresses: List<String>): Map<String, CopyFailure> {
            change { it.copy(photos = (it.photos + addresses).distinct()) }
            return emptyMap()
        }
        override suspend fun remove(photos: List<ShownPhoto>) = change { it.copy(photos = it.photos - photos.map { photo -> photo.key }.toSet()) }
        override suspend fun hasOnlyPhotos() = false
    }

    /** Nul tant que la base n'a pas répondu, ou si la période n'existe plus. */
    var form by mutableStateOf(restore() ?: PeriodForm(start, end).takeIf { id == 0L })
        private set

    init {
        if (form == null) {
            viewModelScope.launch {
                periods.all().find { it.period.id == id }?.let { record ->
                    val (period, scores) = record
                    update(
                        PeriodForm(
                            period.start, period.end, period.score, period.text.orEmpty(),
                            scores.associate { it.criterionId to it.score }, period.manuallyMemorable,
                            tags = record.tags.names(),
                            refusals = app.database.tagDao().periodRefusals(id).toSet(),
                        ),
                    )
                }
            }
        }
        // Une catégorie supprimée entre-temps : la base refuserait sa note.
        viewModelScope.launch {
            criteria.observeAll().collect { all ->
                val ids = all.map { it.id }.toSet()
                if (form?.categories?.keys?.all { it in ids } == false) {
                    change { form -> form.copy(categories = form.categories.filterKeys { it in ids }) }
                }
            }
        }
    }

    fun check(form: PeriodForm, today: LocalDate): Flow<PeriodCheck> =
        combine(criteria.observeAll(), app.database.journalDao().observeNotedDays(), storedPhotos) { all, noted, _ ->
            PeriodCheck(
                days = PeriodRules.length(form.start, form.end),
                alreadyNoted = noted.count { it in form.start..form.end },
                problem = problem(form, today),
                allCategories = all,
            )
        }

    private fun problem(form: PeriodForm, today: LocalDate): PeriodProblem? {
        val hasContent = form.score != null || form.categories.isNotEmpty() || form.text.isNotBlank() || form.tags.isNotEmpty() ||
            // Une période enregistrée peut n'avoir plus que ses photos.
            storedPhotos.value > 0
        return PeriodRules.problem(form.start, form.end, hasContent, today)
    }

    /** Les jours viennent toujours des pixels de l'année. */
    fun setDays(start: LocalDate, end: LocalDate) = change { it.copy(start = start, end = end) }

    fun setMemorable(memorable: Boolean) = change { it.copy(memorable = memorable) }

    fun setScore(score: Int?) = change { it.copy(score = score) }

    fun setCategory(id: Long, score: Int?) =
        change { it.copy(categories = if (score == null) it.categories - id else it.categories + (id to score)) }

    fun addCategory(name: String) {
        viewModelScope.launch { criteria.add(name) }
    }

    val tagActions = TagActions(
        onAdd = { name ->
            change { form ->
                val known = form.tags.any { TagRules.key(it) == TagRules.key(name) }
                if (known) form else form.copy(tags = (form.tags + name).sortedBy(TagRules::key), refusals = form.refusals - removalOf(TagRules.key(name)))
            }
        },
        onRemove = { name, again -> change { it.copy(tags = it.tags - name, refusals = it.refusals + again?.refused().orEmpty() + removalOf(TagRules.key(name))) } },
        onRefuse = { suggestion -> change { it.copy(refusals = it.refusals + suggestion.refused()) } },
    )

    fun setText(text: String) = change { it.copy(text = text) }

    fun save(onSaved: () -> Unit) {
        val current = form ?: return
        val today = app.today()
        // Un double appui ne doit pas créer deux périodes.
        if (saving || problem(current, today) != null) return
        saving = true
        refused = emptyMap()
        viewModelScope.launch {
            try {
                // Supprimée entre-temps, par un import par exemple : la saisie devient une période nouvelle.
                val known = if (periods.all().any { it.period.id == id }) id else 0
                val period = entity(current, known)
                refused = app.photos.savePeriod(
                    period, current.categories, current.photos, PeriodTags(current.tags, current.refusals),
                )
                if (refused.isNotEmpty()) {
                    // Celles qui ne se lisent plus ne reviendront pas ; les autres attendent un choix.
                    change { it.copy(photos = it.photos - refused.filterValues { why -> why == CopyFailure.UNREADABLE }.keys) }
                    return@launch
                }
                app.onPeriodChanged(period)
                onSaved()
            } catch (e: CancellationException) {
                // Copie annulée par la personne : la saisie reste telle quelle.
                if (!isActive) throw e
            } catch (_: IllegalArgumentException) {
                // Sa seule catégorie a été supprimée pendant la copie : il ne reste rien à enregistrer, et l'écran le dit.
            } finally {
                saving = false
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            app.photos.removePeriod(id)
            app.widgets.refresh()
            onDeleted()
        }
    }

    private fun entity(form: PeriodForm, id: Long) =
        PeriodEntity(id, form.start, form.end, form.score, form.text.trim().ifEmpty { null }, form.memorable)

    private fun change(edit: (PeriodForm) -> PeriodForm) {
        form?.let { update(edit(it)) }
    }

    private fun update(new: PeriodForm) {
        form = new
        savedState[START] = new.start.toString()
        savedState[END] = new.end.toString()
        savedState[SCORE] = new.score
        savedState[TEXT] = new.text
        savedState[MEMORABLE] = new.memorable
        savedState[PHOTOS] = new.photos.toTypedArray()
        savedState[TAGS] = new.tags.toTypedArray()
        savedState[REFUSED] = new.refusals.flatMap { listOf(it.key, it.evidence) }.toTypedArray()
        savedState[CATEGORIES] = new.categories.keys.toLongArray()
        savedState[SCORES] = new.categories.values.toIntArray()
    }

    private fun restore(): PeriodForm? {
        val start = savedState.get<String>(START) ?: return null
        return PeriodForm(
            LocalDate.parse(start),
            LocalDate.parse(savedState.get<String>(END)),
            savedState[SCORE],
            savedState.get<String>(TEXT).orEmpty(),
            (savedState.get<LongArray>(CATEGORIES) ?: LongArray(0)).zip((savedState.get<IntArray>(SCORES) ?: IntArray(0)).toList()).toMap(),
            savedState[MEMORABLE] ?: false,
            savedState.get<Array<String>>(PHOTOS).orEmpty().toList(),
            savedState.get<Array<String>>(TAGS).orEmpty().toList(),
            savedState.get<Array<String>>(REFUSED).orEmpty().toList().chunked(2) { (key, evidence) -> TagRefusal(key, evidence) }.toSet(),
        )
    }

    private companion object {
        const val START = "period_start"
        const val END = "period_end"
        const val MEMORABLE = "period_memorable"
        const val PHOTOS = "period_photos"
        const val TAGS = "period_tags"
        const val REFUSED = "period_refused_tags"
        const val SCORE = "period_score"
        const val TEXT = "period_text"
        const val CATEGORIES = "period_categories"
        const val SCORES = "period_category_scores"
    }
}

/** [owner] : l'écran de saisie, quand un autre écran vient changer ses jours. */
@Composable
fun periodViewModel(
    id: Long,
    start: LocalDate,
    end: LocalDate,
    owner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
): PeriodViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        viewModelStoreOwner = owner,
        key = "period-$id-$start-$end",
        factory = viewModelFactory { initializer { PeriodViewModel(id, start, end, app, createSavedStateHandle()) } },
    )
}
