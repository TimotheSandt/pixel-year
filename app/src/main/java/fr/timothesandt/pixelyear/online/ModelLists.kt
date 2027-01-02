package fr.timothesandt.pixelyear.online

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

/** La liste des modèles d'une connexion, telle que le service l'a donnée à [readAt]. */
data class ModelList(val models: List<ListedModel>, val readAt: LocalDateTime) {
    fun isFresh(now: LocalDateTime): Boolean = Duration.between(readAt, now).let { !it.isNegative && it < KEPT }

    private companion object {
        val KEPT: Duration = Duration.ofHours(6)
    }
}

/** Ces listes, dans le cache du téléphone : Android peut les effacer, il suffit alors de les relire. */
object ModelLists {
    private fun file(context: Context, id: String) = File(File(context.cacheDir, "models"), "$id.json")

    fun read(context: Context, id: String): ModelList? = try {
        val kept = JSONObject(file(context, id).readText())
        val models = kept.getJSONArray("models")
        ModelList(
            (0 until models.length()).map(models::getJSONObject).map { ListedModel(it.getString("id"), it.getString("name"), it.price("price")) },
            LocalDateTime.parse(kept.getString("at")),
        )
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: DateTimeParseException) {
        null
    }

    /** Sans gravité si cela rate : la liste sera relue. */
    fun write(context: Context, id: String, list: ModelList) {
        val models = JSONArray().also { all -> list.models.forEach { all.put(JSONObject().put("id", it.id).put("name", it.name).put("price", it.price?.toJson())) } }
        try {
            file(context, id).apply { parentFile?.mkdirs() }.writeText(JSONObject().put("at", list.readAt.toString()).put("models", models).toString())
        } catch (_: IOException) {
            forget(context, id)
        }
    }

    fun forget(context: Context, id: String) {
        file(context, id).delete()
    }
}
