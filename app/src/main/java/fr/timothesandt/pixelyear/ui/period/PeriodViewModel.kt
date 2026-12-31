package fr.timothesandt.pixelyear.ui.period

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.domain.PeriodProblem
import fr.timothesandt.pixelyear.domain.PeriodRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Ce que la personne est en train de saisir. */
data class PeriodForm(
    val start: LocalDate,
    val end: LocalDate,
    val score: Int? = null,
    val text: String = "",
    /** Notes de catégories, par identifiant. */
    val categories: Map<Long, Int> = emptyMap(),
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
    private var saving = false

    /** Nul tant que la base n'a pas répondu, ou si la période n'existe plus. */
    var form by mutableStateOf(restore() ?: PeriodForm(start, end).takeIf { id == 0L })
        private set

    init {
        if (form == null) {
            viewModelScope.launch {
                periods.all().find { it.period.id == id }?.let { (period, scores) ->
                    update(
                        PeriodForm(
                            period.start, period.end, period.score, period.text.orEmpty(),
                            scores.associate { it.criterionId to it.score },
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
        combine(criteria.observeAll(), app.database.journalDao().observeNotedDays()) { all, noted ->
            PeriodCheck(
                days = PeriodRules.length(form.start, form.end),
                alreadyNoted = noted.count { it in form.start..form.end },
                problem = problem(form, today),
                allCategories = all,
            )
        }

    private fun problem(form: PeriodForm, today: LocalDate): PeriodProblem? {
        val hasContent = form.score != null || form.categories.isNotEmpty() || form.text.isNotBlank()
        return PeriodRules.problem(form.start, form.end, hasContent, today)
    }

    /** Vrai une fois le dernier jour choisi, ou pour une période déjà enregistrée. */
    private val endChosen: Boolean get() = id != 0L || savedState[END_CHOSEN] ?: false || proposedSeveral
    private val proposedSeveral = start != end

    /** Déplace le début. Pas encore choisie, la fin le suit : son calendrier s'ouvre alors au bon mois. */
    fun setStart(date: LocalDate) = change { it.copy(start = date, end = if (endChosen) maxOf(it.end, date) else date) }

    /** Déplace la fin ; le début suit s'il se retrouvait après. */
    fun setEnd(date: LocalDate) {
        savedState[END_CHOSEN] = true
        change { it.copy(end = date, start = minOf(it.start, date)) }
    }

    fun setScore(score: Int?) = change { it.copy(score = score) }

    fun setCategory(id: Long, score: Int?) =
        change { it.copy(categories = if (score == null) it.categories - id else it.categories + (id to score)) }

    fun addCategory(name: String) {
        viewModelScope.launch { criteria.add(name) }
    }

    fun setText(text: String) = change { it.copy(text = text) }

    fun save(onSaved: () -> Unit) {
        val current = form ?: return
        val today = app.now().toLocalDate()
        // Un double appui ne doit pas créer deux périodes.
        if (saving || problem(current, today) != null) return
        saving = true
        viewModelScope.launch {
            // Supprimée entre-temps, par un import par exemple : la saisie devient une période nouvelle.
            val known = if (periods.all().any { it.period.id == id }) id else 0
            periods.save(entity(current, known), current.categories)
            // La veille est maintenant notée : sa relance n'a plus lieu d'être.
            val yesterday = today.minusDays(1)
            if (current.score != null && yesterday in current.start..current.end) app.reminders.dismiss(yesterday)
            app.widgets.refresh()
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            periods.delete(id)
            app.widgets.refresh()
            onDeleted()
        }
    }

    private fun entity(form: PeriodForm, id: Long) =
        PeriodEntity(id, form.start, form.end, form.score, form.text.trim().ifEmpty { null })

    private fun change(edit: (PeriodForm) -> PeriodForm) {
        form?.let { update(edit(it)) }
    }

    private fun update(new: PeriodForm) {
        form = new
        savedState[START] = new.start.toString()
        savedState[END] = new.end.toString()
        savedState[SCORE] = new.score
        savedState[TEXT] = new.text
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
        )
    }

    private companion object {
        const val START = "period_start"
        const val END = "period_end"
        const val END_CHOSEN = "period_end_chosen"
        const val SCORE = "period_score"
        const val TEXT = "period_text"
        const val CATEGORIES = "period_categories"
        const val SCORES = "period_category_scores"
    }
}

@Composable
fun periodViewModel(id: Long, start: LocalDate, end: LocalDate): PeriodViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(
        key = "period-$id-$start-$end",
        factory = viewModelFactory { initializer { PeriodViewModel(id, start, end, app, createSavedStateHandle()) } },
    )
}
