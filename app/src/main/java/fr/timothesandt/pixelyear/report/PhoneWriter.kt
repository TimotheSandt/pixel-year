package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.KnownModel
import fr.timothesandt.pixelyear.ai.LiteRtWriter
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.ai.Writer
import fr.timothesandt.pixelyear.data.Quote
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.data.quotes
import fr.timothesandt.pixelyear.data.story
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.random.Random

/**
 * Le rapport écrit par une petite IA sur le téléphone, avec un fichier que la personne télécharge elle-même. Elle n'écrit que
 * les pages où elle ne s'est pas trompée pendant la mesure ([PageKind]) ; les autres gardent les phrases de l'app. Une page à la
 * fois : l'IA ne fait que relier des phrases déjà justes ([PageFacts]), [PageCheck] la relit, et une page refusée garde les
 * phrases de l'app. Les textes de la personne sont cités par l'app, sans jamais passer par l'IA.
 */
class PhoneWriter(private val app: PixelYearApplication) {
    sealed interface State {
        /** [failure] : pourquoi le dernier rapport n'existe pas. */
        data class Idle(val failure: Failure? = null) : State

        /** [done] pages sur [total]. [stopping] : annulé, mais la page en cours se termine d'abord. */
        data class Writing(val year: Int, val done: Int, val total: Int, val stopping: Boolean = false) : State
    }

    enum class Failure {
        /** Trop peu de journées : aucune page n'a deux phrases à relier. */
        TOO_LITTLE,

        /** Aucune page n'a passé la relecture. */
        NOTHING_SURE,
        BROKEN,
    }

    val model = ModelFile(app, File(app.filesDir, "writer"), MODEL)

    /** Remplacés dans les tests. */
    var isSupported: Boolean = LiteRtWriter.isSupported()
        internal set
    internal var open: (File) -> Writer = { LiteRtWriter(app, it) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var work: Job? = null
    private val current = MutableStateFlow<State>(State.Idle())
    val state: StateFlow<State> = current.asStateFlow()
    val isWorking: Boolean get() = work?.isActive == true

    /** Continue si la personne quitte l'écran : le rapport l'attend ensuite dans [Reports.incoming]. */
    fun write(recap: YearRecap): Job {
        work?.takeIf { !it.isCompleted }?.let { return it }
        val toWrite = recap.pages.count { page -> page.facts()?.let { PagePrompt.of(it, 0) } != null }
        if (toWrite == 0) {
            current.value = State.Idle(Failure.TOO_LITTLE)
            return Job().apply { complete() }
        }
        current.value = State.Writing(recap.year, 0, toWrite)
        // Retenu avant de commencer : annuler tout de suite marche aussi.
        return scope.launch(start = CoroutineStart.LAZY) {
            try {
                val text = model.turn.withLock { compose(recap, toWrite) }
                text?.let { app.reports.offer(Reports.Answer(recap.year, it, ReportAuthor.PHONE)) }
                current.value = State.Idle(if (text == null) Failure.NOTHING_SURE else null)
            } catch (e: CancellationException) {
                current.value = State.Idle()
                throw e
            } catch (_: Exception) {
                current.value = State.Idle(Failure.BROKEN)
            }
        }.also {
            work = it
            it.start()
        }
    }

    /** La page en cours se termine d'abord : le moteur ne se coupe pas au milieu. */
    fun cancel() {
        work?.cancel()
        current.update { if (it is State.Writing) it.copy(stopping = true) else it }
    }

    fun delete(): Job {
        cancel()
        return model.delete(LiteRtWriter.folder(app))
    }

    /** Nul si l'IA n'a rien écrit de sûr : ce serait le récap de l'app sous un autre nom. */
    private suspend fun compose(recap: YearRecap, toWrite: Int): String? = open(model.file).use { writer ->
        var done = 0
        var written = 0
        val told = recap.pages.map { page ->
            currentCoroutineContext().ensureActive()
            val facts = page.facts()?.takeIf { PagePrompt.of(it, 0) != null } ?: return@map page.told()
            val text = attempt(writer, facts)
            if (text != null) written++
            done++
            current.update { if (it is State.Writing) it.copy(done = done) else it }
            text ?: page.told()
        }
        if (written == 0) null else assemble(recap, told)
    }

    private fun RecapPage.told() = story().sentences.joinToString(" ")

    private suspend fun attempt(writer: Writer, facts: PageFacts): String? {
        // « Refaire » ne redonne pas toujours les mêmes débuts.
        val first = Random.nextInt(0, 3)
        repeat(ATTEMPTS) { attempt ->
            currentCoroutineContext().ensureActive()
            val prompt = PagePrompt.of(facts, first + attempt) ?: return null
            val text = prompt.complete(writer.write(prompt.rules, prompt.message, seed = Random.nextInt(1, Int.MAX_VALUE)))
            if (PageCheck.accepts(text, facts)) return text.replace(TREND, "($1)").replace("[", "").replace("]", "")
        }
        return null
    }

    /** Chaque page, puis ce que la personne a écrit, mot pour mot. Un texte déjà cité ne l'est pas deux fois. */
    private fun assemble(recap: YearRecap, told: List<String>): String {
        val moments = recap.pages.filterIsInstance<RecapPage.Memorables>().flatMap { it.quotes() }
        // Des citations entières peuvent manquer si elles sont trop longues, jamais coupées au milieu.
        var room = YearReportEntity.LONGEST - told.sumOf { it.length + 2 }
        return recap.pages.zip(told).flatMap { (page, text) ->
            val quotes = when (page) {
                is RecapPage.Overview -> page.quotes.filter { quote -> moments.none { it.text == quote.text } }
                is RecapPage.Memorables -> moments
                else -> emptyList()
            }
            listOf(text) + quotes.map { it.written() }.filter { quote ->
                (quote.length + 2 <= room).also { fits -> if (fits) room -= quote.length + 2 }
            }
        }.joinToString("\n\n")
    }

    private fun Quote.written() = "$from : « ${text.trim()} »"

    companion object {
        /** « [6,3 puis 7,1] » se lit mieux entre parenthèses ; les autres blocs les ont déjà. */
        private val TREND = Regex("""\[([\d,]+ puis [\d,]+)]""")
        private const val ATTEMPTS = 2
        private const val FILE = "gemma-4-E2B-it.litertlm"
        private const val PAGE = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm"

        /** Gemma 4 E2B (Apache 2.0), celui de la mesure. Révision fixée. */
        val MODEL = KnownModel(
            "ia-rapport", "IA du rapport", FILE, PAGE, "$PAGE/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/$FILE?download=true",
            bytes = 2_481_831_936, sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", working = 900_000_000,
        )
    }
}
