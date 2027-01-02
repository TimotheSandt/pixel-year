package fr.timothesandt.pixelyear.online

import android.content.Context
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException
import org.json.JSONObject

/** Un texte parti à un service. [spent] : nul si le service n'a rien dit, ou pas encore. [text] se lit à part. */
data class Sent(val id: String, val at: LocalDateTime, val service: String, val model: String, val about: String, val spent: Spent?)

/**
 * « Ce qui a été envoyé » : depuis qu'un récap peut partir sans relecture, c'est ici qu'on voit ce qui est sorti, mot pour mot. Sur
 * le téléphone seulement, hors de l'export, et effaçable. Jamais la clé.
 */
class SentLog(context: Context) {
    private val folder = File(context.filesDir, "sent")
    private val current = MutableStateFlow(read())

    init {
        // Un texte sans sa fiche ne se verrait nulle part.
        val known = current.value.map { it.id + TEXT }
        folder.listFiles().orEmpty().filter { it.name.endsWith(TEXT) && it.name !in known }.forEach { it.delete() }
    }

    /** Du plus récent au plus ancien. */
    val list: StateFlow<List<Sent>> = current.asStateFlow()

    /** Écrit avant le départ. Nul si le téléphone n'a pas pu : rien ne doit alors partir sans trace. */
    fun begin(at: LocalDateTime, connection: Connection, about: String, text: String): String? {
        val sent = Sent(UUID.randomUUID().toString(), at, connection.service, connection.model, about, null)
        return try {
            folder.mkdirs()
            File(folder, sent.id + TEXT).writeText(text)
            write(sent)
            sent.id
        } catch (_: IOException) {
            forget(sent.id)
            null
        }
    }

    /** La seconde demande du même récap : [turns], ce qui repart avec elle. Faux si le téléphone n'a pas pu l'écrire. */
    fun add(id: String, turns: List<String>): Boolean = try {
        File(folder, id + TEXT).appendText("\n\n— SECONDE DEMANDE —\n\n" + turns.joinToString("\n\n— — —\n\n"))
        true
    } catch (_: IOException) {
        false
    }

    fun finish(id: String, spent: Spent?) {
        val sent = current.value.find { it.id == id } ?: return
        try {
            write(sent.copy(spent = spent))
        } catch (_: IOException) {
            // Le texte envoyé reste là ; seul son coût manque.
        }
    }

    /** Rien n'est parti, finalement. */
    fun forget(id: String) {
        listOf(TEXT, ABOUT).forEach { File(folder, id + it).delete() }
        current.value = read()
    }

    fun text(id: String): String? = try {
        File(folder, File(id).name + TEXT).readText()
    } catch (_: IOException) {
        null
    }

    fun clear() {
        folder.deleteRecursively()
        current.value = read()
    }

    private fun write(sent: Sent) {
        val spent = sent.spent?.let { JSONObject().put("read", it.read).put("written", it.written).put("dollars", it.dollars).put("atLeast", it.atLeast).put("partial", it.partial).put("unread", it.unread) }
        File(folder, sent.id + ABOUT).writeText(
            JSONObject().put("at", sent.at.toString()).put("service", sent.service).put("model", sent.model).put("about", sent.about).put("spent", spent).toString(),
        )
        current.value = read()
    }

    private fun read(): List<Sent> = folder.listFiles().orEmpty().filter { it.name.endsWith(ABOUT) }.mapNotNull { file ->
        try {
            val kept = JSONObject(file.readText())
            val spent = kept.optJSONObject("spent")?.let { Spent(it.getInt("read"), it.getInt("written"), it.optDouble("dollars").takeIf(Double::isFinite), it.getBoolean("atLeast"), it.getBoolean("partial"), it.getBoolean("unread")) }
            Sent(file.name.removeSuffix(ABOUT), LocalDateTime.parse(kept.getString("at")), kept.getString("service"), kept.getString("model"), kept.getString("about"), spent)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }
    }.sortedByDescending { it.at }

    private companion object {
        const val TEXT = ".txt"
        const val ABOUT = ".json"
    }
}
