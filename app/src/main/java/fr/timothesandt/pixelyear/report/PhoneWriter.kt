package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.KnownModel
import fr.timothesandt.pixelyear.ai.LiteRtWriter
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.ai.Writer
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.story.KeptText
import fr.timothesandt.pixelyear.story.StoryCheck
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.Topic
import fr.timothesandt.pixelyear.story.withPhrases
import java.io.File
import kotlin.random.Random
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

/** Où se pose ce que l'IA du téléphone écrit. La page des tags en nomme plusieurs : sous le premier, qui a le plus grand écart. */
private fun StoryTopics.storyOf(kind: PageKind): Topic? = when (kind) {
    PageKind.OVERVIEW -> topic("graphique:annee")
    PageKind.TAGS -> topics.find { it.id.startsWith("graphique:tag:") }
}

/**
 * [text], sans les phrases de l'IA du téléphone dont un chiffre, une date ou un nom n'est plus celui d'aujourd'hui : sous un
 * dessin à jour, elles le contrediraient.
 */
fun StoryTopics.withCurrentPhrases(text: String): String {
    val parts = KeptText.read(text) ?: return text
    val facts = recap.pages.mapNotNull { it.facts() }.mapNotNull { facts -> storyOf(facts.kind)?.let { it.id to facts } }.toMap()
    return KeptText.write(
        parts.map { part ->
            val now = facts[part.id]
            val current = now != null && StoryCheck.isCurrent(part.text, now.sentences.joinToString(" ")) && now.required.all { StoryCheck.plain(it) in StoryCheck.plain(part.text) }
            if (current || part.text.isEmpty()) part else part.copy(text = "")
        },
    )
}

/**
 * Le rapport écrit par une petite IA sur le téléphone, avec un fichier que la personne télécharge elle-même. Elle n'écrit que
 * les pages où elle ne s'est pas trompée pendant la mesure ([PageKind]). Une page à la
 * fois : l'IA ne fait que relier des phrases déjà justes ([PageFacts]), et [PageCheck] la relit. Les textes de la personne sont
 * cités par l'app, sans jamais passer par l'IA.
 */
class PhoneWriter(private val app: PixelYearApplication) : RecapAi {
    override val author = ReportAuthor.PHONE
    val model = ModelFile(app, File(app.filesDir, "writer"), MODEL)

    /** Remplacés dans les tests. */
    var isSupported: Boolean = LiteRtWriter.isSupported()
        internal set
    internal var open: (File) -> Writer = { LiteRtWriter(app, it) }

    internal var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var work: Job? = null
    private val current = MutableStateFlow<AiState>(AiState.Idle())
    override val state: StateFlow<AiState> = current.asStateFlow()
    val isReady: Boolean get() = isSupported && model.state.value is ModelFile.State.Ready
    val isWorking: Boolean get() = work?.isActive == true

    /** Continue si la personne quitte l'écran : le rapport l'attend ensuite dans [Reports.incoming]. */
    override fun write(order: RecapOrder) {
        if (app.reports.writer.value != ReportWriter.NOBODY) write(order.topics)
    }

    internal fun write(topics: StoryTopics): Job {
        work?.takeIf { !it.isCompleted }?.let { return it }
        val recap = topics.recap
        val toWrite = if (topics.isEnough) recap.pages.count { page -> page.facts()?.let { PagePrompt.of(it, 0) } != null } else 0
        if (toWrite == 0) {
            current.value = AiState.Idle(AiFailed(AiFailure.TOO_LITTLE), topics.scopeKey)
            return Job().apply { complete() }
        }
        current.value = AiState.Writing(topics.scopeKey, 0, toWrite)
        // Retenu avant de commencer : annuler tout de suite marche aussi.
        return scope.launch(start = CoroutineStart.LAZY) {
            try {
                val text = model.turn.withLock { compose(topics) }
                val failure = if (text == null) AiFailure.NOTHING_SURE else app.reports.accept(topics.scopeKey, text, author)
                app.reports.remember(topics.scopeKey, failure?.let { AiFailed(it) })
                current.value = AiState.Idle(failure?.let { AiFailed(it) }, topics.scopeKey)
            } catch (e: CancellationException) {
                app.reports.remember(topics.scopeKey, null)
                current.value = AiState.Idle()
                throw e
            } catch (_: Exception) {
                current.value = AiState.Idle(AiFailed(AiFailure.BROKEN), topics.scopeKey)
            }
        }.also { job ->
            work = job
            // Annulé avant d'avoir commencé : rien d'autre ne le dirait.
            job.invokeOnCompletion { if (work === job) current.update { if (it is AiState.Writing) AiState.Idle() else it } }
            job.start()
        }
    }

    /** La page en cours se termine d'abord : le moteur ne se coupe pas au milieu. */
    override fun cancel() {
        work?.cancel()
        current.update { if (it is AiState.Writing) it.copy(stopping = true) else it }
    }

    /** L'échec a été lu. */
    fun forgetFailure() = current.update { if (it is AiState.Idle) AiState.Idle() else it }

    fun delete(): Job {
        cancel()
        return model.delete(LiteRtWriter.folder(app))
    }

    /**
     * Les stories de l'app, avec les phrases de l'IA sur celles de la moyenne et des tags. Elle ne choisit ni leur ordre ni leur
     * sujet : voir la mesure dans STATUS.md. Nul si elle n'a rien écrit de sûr.
     */
    private suspend fun compose(topics: StoryTopics): String? = open(model.file).use { writer ->
        val phrases = mutableMapOf<String, String>()
        topics.recap.pages.forEach { page ->
            currentCoroutineContext().ensureActive()
            val facts = page.facts()?.takeIf { PagePrompt.of(it, 0) != null } ?: return@forEach
            val story = topics.storyOf(facts.kind)
            val text = attempt(writer, facts)
            if (text != null && story != null) phrases[story.id] = text
            current.update { if (it is AiState.Writing) it.copy(done = it.done + 1) else it }
        }
        if (phrases.isEmpty()) null else topics.withPhrases(phrases)
    }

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

    companion object {
        /** « [6,3 puis 7,1] » se lit mieux entre parenthèses ; les autres blocs les ont déjà. */
        private val TREND = Regex("""\[([\d,]+ puis [\d,]+)]""")
        private const val ATTEMPTS = 2
        private const val FILE = "gemma-4-E2B-it.litertlm"
        private const val PAGE = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm"

        /** Gemma 4 E2B (Apache 2.0), celui de la mesure. Révision fixée. */
        val MODEL = KnownModel(
            "ia-rapport", "IA du récap", FILE, PAGE, "$PAGE/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/$FILE?download=true",
            bytes = 2_481_831_936, sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", working = 900_000_000,
        )
    }
}
