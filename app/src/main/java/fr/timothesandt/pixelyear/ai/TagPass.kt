package fr.timothesandt.pixelyear.ai

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.TagRunEntity
import fr.timothesandt.pixelyear.data.TagTarget
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagFound
import fr.timothesandt.pixelyear.domain.TagInput
import fr.timothesandt.pixelyear.domain.TagJudge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** La charge en pourcent, et le téléphone est-il branché ? */
data class Battery(val percent: Int, val plugged: Boolean) {
    val isLow: Boolean get() = percent <= LOW && !plugged

    companion object {
        const val LOW = 20

        /** Android la donne à tout le monde : aucune permission. */
        fun of(context: Context): Battery {
            val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Battery(100, plugged = true)
            val scale = now.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            return Battery(now.getIntExtra(BatteryManager.EXTRA_LEVEL, scale) * 100 / scale, now.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
        }
    }
}

/**
 * « Créer tous les tags » : lit tout ce qui est écrit et toutes les images, une par une. Ne travaille que pendant que l'app
 * est à l'écran ; sortie de l'app, batterie basse ou pause rendent aussitôt la mémoire du modèle. Ce qui est lu est
 * retenu dans la base : il reprend là, même après la fermeture de l'app.
 */
class TagPass(private val app: PixelYearApplication) {
    /** Ce qui se lit, dans l'ordre où c'est lu. */
    enum class Kind { DAYS, MOMENTS, PERIODS, PHOTOS, VIDEOS }

    data class Count(val done: Int, val total: Int)

    /** Où en est la lecture, sorte par sorte. Une sorte dont il n'y a rien n'y est pas. */
    data class Progress(val kinds: Map<Kind, Count>) {
        val done: Int get() = kinds.values.sumOf { it.done }
        val total: Int get() = kinds.values.sumOf { it.total }

        /** 100 seulement quand tout est lu. */
        val percent: Int get() = if (total == 0) 0 else done * 100 / total
    }

    enum class Pause {
        ASKED,

        /** Batterie basse, et téléphone pas branché. */
        BATTERY,

        /** L'app n'est plus à l'écran. Reprend tout seul quand elle y revient. */
        AWAY,

        /** L'IA du rapport écrit : deux modèles à la fois prendraient trop de mémoire. */
        WRITER,

        /** Le moteur a refusé de s'ouvrir. */
        FAILED,
    }

    private class Item(val kind: Kind, val target: TagTarget, val text: String?, val file: String?)

    private fun progressOf(all: List<Item>, done: Set<String>) =
        Progress(all.groupBy { it.kind }.mapValues { (_, items) -> Count(items.count { it.target.code in done }, items.size) })

    private val runs get() = app.database.tagRunDao()

    // Un seul fil : ni l'app ni la batterie ne doivent en souffrir.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val preferences = app.getSharedPreferences("tag_pass", Context.MODE_PRIVATE)
    private val working = MutableStateFlow<Progress?>(null)
    private val stopped = MutableStateFlow<Pause?>(null)
    private var work: Job? = null

    /** Tenu par une lecture jusqu'à sa toute fin, modèle fermé compris, et par ce qui ne supporte pas d'en croiser une. */
    private val turn = Mutex()

    /** Nul si rien n'est en cours. */
    val progress: StateFlow<Progress?> = working.asStateFlow()

    /** Pourquoi il s'est arrêté avant la fin, depuis l'ouverture de l'app. */
    val pause: StateFlow<Pause?> = stopped.asStateFlow()

    private val lost = MutableStateFlow(0)

    /** Images que la dernière lecture n'a pas pu ouvrir, depuis l'ouverture de l'app. */
    val unreadable: StateFlow<Int> = lost.asStateFlow()

    /** Remplacé dans les tests. */
    internal var battery: () -> Battery = { Battery.of(app) }

    private val canUseAi: Boolean get() = app.localAi.isSupported && app.localAi.model.state.value is ModelFile.State.Ready

    /** Ce qu'un nouveau passage lirait. Sans l'IA, les images ne peuvent pas l'être. */
    suspend fun plan(): Progress = progressOf(items(canUseAi), emptySet())

    /** Où s'est arrêté le passage en cours ; nul s'il n'y en a pas. */
    suspend fun left(): Progress? = runs.last()?.takeUnless { it.finished }?.let { run -> progressOf(items(run.withAi && canUseAi), runs.done(run.id).toSet()) }

    /** Commence, ou reprend le passage interrompu. */
    @Synchronized
    fun start(): Job {
        work?.takeIf { it.isActive }?.let { return it }
        stopped.value = null
        return scope.launch {
            // Celle qu'on vient d'arrêter finit d'abord.
            turn.withLock {
                val last = runs.last()
                if (last == null || last.finished) lost.value = 0
                val run = last?.takeUnless { it.finished } ?: TagRunEntity(started = app.now(), withAi = canUseAi).let { it.copy(id = runs.insertRun(it)) }
                read(run)
            }
        }.also { work = it }
    }

    fun pause(why: Pause = Pause.ASKED) {
        val job = work?.takeIf { it.isActive } ?: return
        stopped.value = why
        job.cancel()
    }

    /** L'app revient à l'écran, ou le quitte. */
    fun onShown() {
        if (stopped.value == Pause.AWAY) start()
    }

    fun onHidden() = pause(Pause.AWAY)

    /** S'arrête pour de bon, puis fait [action], qui change toute la base, sans qu'aucune lecture ne la croise. Ne reprend pas seul. */
    suspend fun halt(action: suspend () -> Unit) {
        synchronized(this) { work }?.cancelAndJoin()
        stopped.value = null
        turn.withLock { action() }
    }

    /** S'arrête là : ce qui est lu est gardé, ce qui reste ne le sera pas. */
    fun stop(): Job = afterWork { run -> if (!run.finished) runs.settle(run.id) }

    /** Retire tout ce que le dernier passage a posé, et rien d'autre. */
    fun undo(): Job = afterWork { runs.undo(it.id) }

    private fun afterWork(action: suspend (TagRunEntity) -> Unit): Job {
        val job = work
        return scope.launch {
            job?.cancelAndJoin()
            stopped.value = null
            turn.withLock { runs.last()?.let { action(it) } }
            app.widgets.refresh()
        }
    }

    private suspend fun read(run: TagRunEntity) {
        try {
            val ai = run.withAi && canUseAi
            val all = items(ai)
            val done = runs.done(run.id).toMutableSet()
            val rest = all.filter { it.target.code !in done }
            working.value = progressOf(all, done)
            // L'app s'est arrêtée d'un coup pendant ce texte ou cette image. Une fois, c'est le hasard ; deux, elle recommencerait.
            val suspect = preferences.getString(READING, null)
            val stops = if (suspect != null && suspect == preferences.getString(SUSPECT, null)) preferences.getInt(STOPS, 0) + 1 else 1
            if (suspect != null) {
                preferences.edit(commit = true) {
                    putString(SUSPECT, suspect)
                    putInt(STOPS, stops)
                }
            }
            if (rest.isNotEmpty() && ai) app.localAi.keepOpen()
            rest.forEach { item ->
                currentCoroutineContext().ensureActive()
                val obstacle = when {
                    battery().isLow -> Pause.BATTERY
                    ai && app.phoneWriter.isWorking -> Pause.WRITER
                    else -> null
                }
                if (obstacle != null) {
                    stopped.value = obstacle
                    return
                }
                preferences.edit(commit = true) { putString(READING, item.target.code) }
                val isFatal = item.target.code == suspect && stops >= MOST_STOPS
                if (isFatal) lost.value++
                runs.record(run.id, item.target, if (isFatal) emptyList() else find(item, ai))
                if (item.target.code == suspect) preferences.edit { remove(SUSPECT) }
                done += item.target.code
                working.value = progressOf(all, done)
            }
            runs.settle(run.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            stopped.value = Pause.FAILED
        } finally {
            withContext(NonCancellable) {
                preferences.edit(commit = true) { remove(READING) }
                app.localAi.release()
                working.value = null
                app.widgets.refresh()
            }
        }
    }

    private suspend fun find(item: Item, ai: Boolean): List<TagFound> {
        val known = app.database.tagDao().all().names()
        if (item.file != null) return app.localAi.judgePhoto(item.file, known)?.let { TagJudge.photo(it, known, app.localAi.baseTags) } ?: emptyList<TagFound>().also { lost.value++ }
        val text = checkNotNull(item.text)
        val words = app.tagSource.suggest(TagInput(text, known))
        return TagJudge.text(text, words, if (ai) app.localAi.judgeText(text, known) else emptyList(), known)
    }

    /** Les textes d'abord : ils vont vite. Puis les images, des plus récentes aux plus anciennes. */
    private suspend fun items(withImages: Boolean): List<Item> {
        val content = app.database.backupDao()
        val texts = content.allDays().map { Item(Kind.DAYS, TagTarget.Day(it.date), it.reason, null) } +
            content.allMoments().map { Item(Kind.MOMENTS, TagTarget.Moment(it.id), it.reason, null) } +
            content.allPeriods().map { Item(Kind.PERIODS, TagTarget.Period(it.id), it.text, null) }
        val media = if (withImages) content.allPhotos().reversed() + content.allPeriodPhotos().reversed() else emptyList()
        return texts.filter { !it.text.isNullOrBlank() } + media.map { Item(if (it.duration == null) Kind.PHOTOS else Kind.VIDEOS, TagTarget.Media(it.file), null, it.file) }
    }

    private companion object {
        const val READING = "reading"

        /** L'élément sur lequel l'app s'est déjà arrêtée, et combien de fois. */
        const val SUSPECT = "suspect"
        const val STOPS = "stops"
        const val MOST_STOPS = 2
    }
}
