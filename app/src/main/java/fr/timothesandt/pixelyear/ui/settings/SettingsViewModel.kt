package fr.timothesandt.pixelyear.ui.settings

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AppSettings
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.BackupException
import fr.timothesandt.pixelyear.data.BackupFile
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DeletionImpact
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.reminder.CategoryReminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalTime

/** Une suppression à confirmer : rien n'est encore effacé. */
data class PendingDeletion(val category: CriterionEntity, val impact: DeletionImpact)

/** Où en est un export ou un import. */
sealed interface BackupStep {
    data class Exported(val days: Int) : BackupStep

    /** Fichier entièrement vérifié : rien n'est encore remplacé. */
    data class Confirm(val backup: Backup, val currentDays: Int, val currentPhotos: Int, val currentVideos: Int, val staging: File) : BackupStep

    /** Il y a des photos ou des vidéos : lesquelles mettre dans l'export ? Nombre, puis taille en octets. */
    data class ChooseMedia(val photos: Pair<Int, Long>, val videos: Pair<Int, Long>) : BackupStep

    /** Lecture ou écriture en cours. [total] nul : taille inconnue. */
    data class Working(val exporting: Boolean, val done: Long, val total: Long?) : BackupStep
    data class Imported(val days: Int) : BackupStep
    data class Failed(val problem: Problem) : BackupStep

    enum class Problem { EXPORT, EXPORT_CANCELLED, UNREADABLE, INVALID, TOO_RECENT, NO_SPACE, IMPORT }
}

class SettingsViewModel(private val app: PixelYearApplication) : ViewModel() {
    private val criterionDao = app.database.criterionDao()
    private val backupDao = app.database.backupDao()

    val settings: StateFlow<AppSettings> = app.settings.settings

    val sleep: StateFlow<SleepSettings> = app.settings.sleep

    /** Nul tant que la base n'a pas répondu. */
    val criteria: StateFlow<List<CriterionEntity>?> =
        criterionDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    var step by mutableStateOf<BackupStep?>(null)
        private set

    fun setReminder(reminder: ReminderSettings) {
        app.settings.save(settings.value.copy(reminder = reminder))
        app.reminders.scheduleNext()
    }

    /** « Aujourd'hui » peut changer tout de suite. Rien de ce qui est noté ne bouge. */
    fun setDayEnd(end: DayEnd) {
        app.settings.save(settings.value.copy(dayEnd = end))
        app.reminders.scheduleNext()
        app.categoryReminders.sync(CategoryReminders.Sync.NEXT)
        app.widgets.refresh()
    }

    fun setThresholds(thresholds: MemorableThresholds) {
        app.settings.save(settings.value.copy(thresholds = thresholds))
        app.widgets.refresh()
    }

    fun addCriterion(name: String) = launch { criterionDao.add(name) }

    fun renameCriterion(id: Long, name: String) = launch {
        criterionDao.rename(id, name.trim())
        app.widgets.refresh()
    }

    fun archiveCriterion(id: Long) = launch {
        criterionDao.archive(id)
        app.categoryReminders.sync(CategoryReminders.Sync.MISSING_ONLY)
    }

    var deletion by mutableStateOf<PendingDeletion?>(null)
        private set

    /** Compte ce qui serait effacé, puis demande confirmation. */
    fun askToDelete(category: CriterionEntity) = launch {
        val records = app.database.journalDao().observeAllRecords().first()
        deletion = PendingDeletion(category, DeletionImpact.of(records, category.id, app.database.periodDao().all()))
    }

    fun cancelDeletion() {
        deletion = null
    }

    fun confirmDeletion() {
        val id = deletion?.category?.id ?: return
        deletion = null
        launch {
            criterionDao.deleteForever(id)
            app.categoryReminders.forget(id)
            app.sleep.dismiss(app.now().toLocalDate(), listOf(id))
            app.widgets.refresh()
        }
    }

    fun restoreCriterion(id: Long) = launch {
        criterionDao.restore(id)
        app.categoryReminders.sync(CategoryReminders.Sync.MISSING_ONLY)
    }

    /** [time] nul : plus de rappel propre à cette catégorie. */
    fun setCategoryReminder(id: Long, time: LocalTime?) = launch {
        criterionDao.setReminder(id, time)
        app.categoryReminders.sync(CategoryReminders.Sync.NEXT)
    }

    /** Déplace un critère actif d'un cran vers le haut (-1) ou le bas (+1). */
    fun moveCriterion(id: Long, by: Int) {
        val ids = criteria.value.orEmpty().filter { !it.archived }.map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = from + by
        if (from < 0 || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        launch {
            criterionDao.reorder(ids)
            app.widgets.refresh()
        }
    }

    /** Demande d'abord s'il faut mettre les photos et les vidéos, s'il y en a. */
    fun prepareExport(onWithout: () -> Unit) = launch {
        val photos = app.photos.kept(videos = false)
        val videos = app.photos.kept(videos = true)
        if (photos.first + videos.first == 0) onWithout() else step = BackupStep.ChooseMedia(photos, videos)
    }

    private var work: Job? = null

    /** Montre où en est [step], sans redessiner à chaque petit morceau. */
    private fun counter(exporting: Boolean, total: Long?, job: Job): (Int) -> Unit {
        var done = 0L
        var shown = 0L
        return { bytes ->
            job.ensureActive()
            done += bytes
            if (done - shown >= SHOW_EVERY) {
                shown = done
                step = BackupStep.Working(exporting, done, total)
            }
        }
    }

    fun export(uri: Uri, photos: Boolean, videos: Boolean) {
        work = launch {
            val job = currentCoroutineContext().job
            step = try {
                val days = app.photos.export(photos, videos) { backup, fileOf, size ->
                    step = BackupStep.Working(exporting = true, 0, size)
                    // « wt » : sans lui, un ancien fichier plus long garderait sa fin.
                    val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Pas de flux")
                    if (photos || videos) {
                        BackupArchive.write(backup, stream, fileOf, app.photos::infoOf, counter(exporting = true, size, job))
                    } else {
                        stream.bufferedWriter().use { it.write(BackupFile.write(backup)) }
                    }
                }
                BackupStep.Exported(days)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // L'app qui range le fichier peut échouer de toutes les façons.
                BackupStep.Failed(BackupStep.Problem.EXPORT)
            }
        }
    }

    /** Arrête l'export ou la lecture en cours. Les données de l'app n'ont pas changé. */
    fun cancelWork() {
        val exporting = (step as? BackupStep.Working)?.exporting == true
        work?.cancel()
        step = if (exporting) BackupStep.Failed(BackupStep.Problem.EXPORT_CANCELLED) else null
    }

    /** Lit et vérifie le fichier, puis demande confirmation. */
    fun readImport(uri: Uri) {
        work = launch {
            val job = currentCoroutineContext().job
            val staging = withContext(Dispatchers.IO) { app.photos.newStaging() }
            step = BackupStep.Working(exporting = false, 0, null)
            step = try {
                val backup = withContext(Dispatchers.IO) {
                    val stream = app.contentResolver.openInputStream(uri) ?: throw IOException("Pas de flux")
                    val onBytes = counter(exporting = false, total = null, job)
                    stream.use { BackupArchive.read(it, staging, app.photos::isMedia, app.photos::hasRoom, onBytes) }
                }
                BackupStep.Confirm(backup, backupDao.countDays(), app.photos.kept(false).first, app.photos.kept(true).first, staging)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { discard(staging) }
                throw e
            } catch (e: Exception) {
                discard(staging)
                BackupStep.Failed(
                    when (e) {
                        is BackupException.TooRecent -> BackupStep.Problem.TOO_RECENT
                        is BackupException.NoSpace -> BackupStep.Problem.NO_SPACE
                        is BackupException.Invalid -> BackupStep.Problem.INVALID
                        else -> BackupStep.Problem.UNREADABLE
                    },
                )
            }
        }
    }

    private suspend fun discard(staging: File) = withContext(Dispatchers.IO) { staging.deleteRecursively() }

    fun confirmImport(confirmed: BackupStep.Confirm) = launch {
        val backup = confirmed.backup
        step = null
        step = try {
            val sleepCategory = app.sleep.category()?.name
            // Les moments et les périodes changent de numéro : une lecture en cours poserait ses tags au mauvais endroit.
            app.tagPass.halt()
            app.photos.replaceAll(backup, confirmed.staging)
            // Un même numéro peut désigner une autre catégorie : on la retrouve par son nom.
            val same = backup.content.criteria.find { !it.archived && it.name == sleepCategory }?.id
            app.settings.saveSleep(app.settings.sleep.value.copy(categoryId = same))
            app.settings.save(backup.settings)
            app.reminders.scheduleNext()
            app.categoryReminders.forgetSent()
            app.categoryReminders.sync(CategoryReminders.Sync.NEXT)
            app.quickNotes.clear()
            app.widgets.refresh()
            backup.content.days.filter { it.globalScore != null }.forEach { app.reminders.dismiss(it.date) }
            BackupStep.Imported(backup.content.days.size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            discard(confirmed.staging)
            BackupStep.Failed(BackupStep.Problem.IMPORT)
        }
    }

    fun closeStep() {
        (step as? BackupStep.Confirm)?.let { launch { discard(it.staging) } }
        step = null
    }

    private fun launch(action: suspend () -> Unit): Job = viewModelScope.launch { action() }

    private companion object {
        const val SHOW_EVERY = 1024L * 1024
    }
}

@Composable
fun settingsViewModel(): SettingsViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(factory = viewModelFactory { initializer { SettingsViewModel(app) } })
}
