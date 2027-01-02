package fr.timothesandt.pixelyear.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.domain.DownloadRules
import java.io.File

/** Où en est un téléchargement confié au téléphone. */
sealed interface Fetched {
    /** [total] : négatif tant que le site ne l'a pas dit. */
    data class Running(val done: Long, val total: Long, val waiting: Waiting? = null) : Fetched
    data class Done(val file: File) : Fetched
    data class Failed(val why: DownloadFailure) : Fetched

    /** Le téléphone ne le connaît plus : annulé depuis ses propres réglages, par exemple. */
    data object Gone : Fetched
}

enum class Waiting { WIFI, NETWORK }

/** Remplacé dans les tests. */
interface Fetcher {
    /** [name] : ce que dira la notification. Rend le numéro du téléchargement, ou nul si le téléphone n'en fait pas. */
    fun start(address: String, name: String, mobileData: Boolean): Long?
    fun look(id: Long): Fetched

    /** L'arrête, et efface son fichier. */
    fun remove(id: Long)
}

/**
 * Le téléchargeur d'Android : il continue quand l'app se ferme, reprend après une coupure ou un redémarrage, et montre sa
 * propre notification. Seule cette classe s'en sert (`NetworkRulesTest`), et seulement pour les sites de [DownloadRules].
 */
class PhoneFetcher(private val context: Context) : Fetcher {
    private val manager: DownloadManager? = context.getSystemService(DownloadManager::class.java)
    private val folder: File? get() = context.getExternalFilesDir(FOLDER)

    override fun start(address: String, name: String, mobileData: Boolean): Long? {
        require(DownloadRules.isAllowed(address)) { "Adresse refusée" }
        if (folder == null) return null
        val request = DownloadManager.Request(address.toUri())
            .setTitle(name)
            // Sinon le téléphone donne son modèle au site.
            .addRequestHeader("User-Agent", "PixelYear")
            .setAllowedOverMetered(mobileData)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, FOLDER, "${System.nanoTime()}.part")
        return try {
            manager?.enqueue(request)
        } catch (_: IllegalArgumentException) {
            // Le téléchargeur du téléphone est désactivé.
            null
        } catch (_: SecurityException) {
            null
        }
    }

    override fun look(id: Long): Fetched = manager?.query(DownloadManager.Query().setFilterById(id))?.use { row ->
        if (!row.moveToFirst()) return Fetched.Gone
        fun number(column: String) = row.getLong(row.getColumnIndexOrThrow(column))
        val reason = number(DownloadManager.COLUMN_REASON).toInt()
        fun running(waiting: Waiting? = null) = Fetched.Running(number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES), waiting)
        when (number(DownloadManager.COLUMN_STATUS).toInt()) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                val address = row.getString(row.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))?.let(Uri::parse)
                address?.path?.let { Fetched.Done(File(it)) } ?: Fetched.Failed(DownloadFailure.INTERRUPTED)
            }
            DownloadManager.STATUS_FAILED -> Fetched.Failed(failure(reason))
            DownloadManager.STATUS_PAUSED -> running(if (reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI) Waiting.WIFI else Waiting.NETWORK)
            else -> running()
        }
    } ?: Fetched.Gone

    private fun failure(reason: Int): DownloadFailure = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE, DownloadManager.ERROR_DEVICE_NOT_FOUND, DownloadManager.ERROR_FILE_ERROR -> DownloadFailure.NO_ROOM
        // Un code de réponse du site, rangé tel quel par Android.
        in 400..599, DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> DownloadFailure.SITE
        else -> DownloadFailure.INTERRUPTED
    }

    override fun remove(id: Long) {
        manager?.remove(id)
    }

    private companion object {
        const val FOLDER = "downloads"
    }
}
