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
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupException
import fr.timothesandt.pixelyear.data.BackupFile
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.DeletionImpact
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.reminder.CategoryReminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalTime

/** Une suppression à confirmer : rien n'est encore effacé. */
data class PendingDeletion(val category: CriterionEntity, val impact: DeletionImpact)

/** Où en est un export ou un import. */
sealed interface BackupStep {
    data class Exported(val days: Int) : BackupStep

    /** Fichier entièrement vérifié : rien n'est encore remplacé. */
    data class Confirm(val backup: Backup, val currentDays: Int) : BackupStep
    data class Imported(val days: Int) : BackupStep
    data class Failed(val problem: Problem) : BackupStep

    enum class Problem { EXPORT, UNREADABLE, INVALID, TOO_RECENT, IMPORT }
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

    fun export(uri: Uri) = launch {
        step = try {
            val content = backupDao.readAll()
            withContext(Dispatchers.IO) {
                val text = BackupFile.write(Backup(content, settings.value))
                // « wt » : sans lui, un ancien fichier plus long garderait sa fin.
                val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Pas de flux")
                stream.bufferedWriter().use { it.write(text) }
            }
            BackupStep.Exported(content.days.size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // L'app qui range le fichier peut échouer de toutes les façons.
            BackupStep.Failed(BackupStep.Problem.EXPORT)
        }
    }

    /** Lit et vérifie le fichier, puis demande confirmation. */
    fun readImport(uri: Uri) = launch {
        step = try {
            val backup = withContext(Dispatchers.IO) {
                val stream = app.contentResolver.openInputStream(uri) ?: throw IOException("Pas de flux")
                BackupFile.read(stream.use { it.readLimited() })
            }
            BackupStep.Confirm(backup, backupDao.countDays())
        } catch (e: CancellationException) {
            throw e
        } catch (_: BackupException.TooRecent) {
            BackupStep.Failed(BackupStep.Problem.TOO_RECENT)
        } catch (_: BackupException.Invalid) {
            BackupStep.Failed(BackupStep.Problem.INVALID)
        } catch (_: Exception) {
            BackupStep.Failed(BackupStep.Problem.UNREADABLE)
        }
    }

    fun confirmImport(backup: Backup) = launch {
        step = null
        step = try {
            val sleepCategory = app.sleep.category()?.name
            backupDao.replaceAll(backup.content)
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
            BackupStep.Failed(BackupStep.Problem.IMPORT)
        }
    }

    fun closeStep() {
        step = null
    }

    private fun launch(action: suspend () -> Unit) {
        viewModelScope.launch { action() }
    }

    /** Refuse un fichier démesuré, choisi par erreur, avant qu'il ne remplisse la mémoire. */
    private fun InputStream.readLimited(): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) return bytes.toString("UTF-8")
            bytes.write(buffer, 0, read)
            if (bytes.size() > MAX_BYTES) throw BackupException.Invalid("Fichier trop gros")
        }
    }

    private companion object {
        const val MAX_BYTES = 50 * 1024 * 1024
    }
}

@Composable
fun settingsViewModel(): SettingsViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(factory = viewModelFactory { initializer { SettingsViewModel(app) } })
}
