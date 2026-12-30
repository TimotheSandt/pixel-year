package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

data class Backup(val content: JournalContent, val settings: AppSettings)

/** Le fichier ne peut pas être importé. */
sealed class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Invalid(message: String, cause: Throwable? = null) : BackupException(message, cause)
    class TooRecent(version: Int) : BackupException("Version $version inconnue")
}

/** Le fichier d'export : du JSON versionné, lisible sans l'app. */
object BackupFile {
    const val VERSION = 1
    private const val FORMAT = "pixel-year"

    fun write(backup: Backup): String {
        val (content, settings) = backup
        val scores = content.criterionScores.groupBy { it.date }
        val moments = content.moments.groupBy { it.date }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put(
                "settings",
                JSONObject()
                    .put("reminderTime", settings.reminder.evening.toString())
                    .put("reminderFollowUp", settings.reminder.followUp)
                    .put("memorableHigh", settings.thresholds.high)
                    .put("memorableLow", settings.thresholds.low),
            )
            .put(
                "criteria",
                content.criteria.toJson {
                    JSONObject()
                        .put("id", it.id).put("name", it.name).put("position", it.position).put("archived", it.archived)
                },
            )
            .put(
                "days",
                content.days.toJson { day ->
                    JSONObject()
                        .put("date", day.date.toString())
                        .putOpt("score", day.globalScore)
                        .putOpt("reason", day.reason)
                        .put("memorable", day.manuallyMemorable)
                        .put(
                            "criteria",
                            scores[day.date].orEmpty().toJson {
                                JSONObject().put("criterion", it.criterionId).put("score", it.score)
                            },
                        )
                        .put(
                            "moments",
                            moments[day.date].orEmpty().toJson {
                                JSONObject()
                                    .put("time", it.time.toString())
                                    .put("score", it.score)
                                    .putOpt("reason", it.reason)
                                    .putOpt("criterion", it.criterionId)
                            },
                        )
                },
            )
            .toString(2)
    }

    /** Lit et vérifie tout le fichier. Rien n'est écrit dans la base ici. */
    fun read(text: String): Backup = try {
        parse(JSONObject(text))
    } catch (e: JSONException) {
        throw BackupException.Invalid("JSON illisible", e)
    } catch (e: DateTimeException) {
        throw BackupException.Invalid("Date ou heure illisible", e)
    } catch (e: IllegalArgumentException) {
        // Notes hors limites et seuils incohérents : refusés par les classes elles-mêmes.
        throw BackupException.Invalid(e.message ?: "Valeur refusée", e)
    }

    private fun parse(root: JSONObject): Backup {
        check(root.opt("format") == FORMAT) { "Ce n'est pas un export de Pixel Year" }
        val version = root.int("version")
        if (version > VERSION) throw BackupException.TooRecent(version)
        check(version == VERSION) { "Version $version invalide" }

        val criteria = root.getJSONArray("criteria").map {
            CriterionEntity(it.long("id"), it.text("name"), it.int("position"), it.bool("archived"))
        }
        val ids = criteria.map { it.id }.toSet()
        check(ids.size == criteria.size) { "Critère en double" }
        // 0 demanderait à la base d'inventer un identifiant.
        check(criteria.all { it.id > 0 && it.name.isNotBlank() }) { "Critère sans nom ou sans identifiant" }
        fun known(id: Long) = id.also { check(it in ids) { "Critère $it inconnu" } }

        val scores = mutableListOf<CriterionScoreEntity>()
        val moments = mutableListOf<MomentEntity>()
        val days = root.getJSONArray("days").map { day ->
            val date = LocalDate.parse(day.text("date"))
            scores += day.getJSONArray("criteria").map {
                CriterionScoreEntity(date, known(it.long("criterion")), it.int("score"))
            }
            moments += day.getJSONArray("moments").map {
                MomentEntity(
                    date = date,
                    time = LocalTime.parse(it.text("time")),
                    score = it.int("score"),
                    reason = it.optional("reason") { key -> text(key) },
                    criterionId = it.optional("criterion") { key -> known(long(key)) },
                )
            }
            DayEntity(
                date = date,
                globalScore = day.optional("score") { key -> int(key) },
                reason = day.optional("reason") { key -> text(key) },
                manuallyMemorable = day.bool("memorable"),
            )
        }
        check(days.distinctBy { it.date }.size == days.size) { "Journée en double" }
        check(scores.distinctBy { it.date to it.criterionId }.size == scores.size) { "Note de critère en double" }

        val settings = root.getJSONObject("settings")
        return Backup(
            JournalContent(criteria, days, scores, moments),
            AppSettings(
                ReminderSettings(LocalTime.parse(settings.text("reminderTime")), settings.bool("reminderFollowUp")),
                MemorableThresholds(settings.int("memorableHigh"), settings.int("memorableLow")),
            ),
        )
    }

    private fun check(valid: Boolean, message: () -> String) {
        if (!valid) throw BackupException.Invalid(message())
    }

    // org.json convertit sans prévenir (7,4 devient 7, "74" devient 74) : on exige le type exact.
    private fun JSONObject.int(key: String): Int =
        get(key) as? Int ?: throw BackupException.Invalid("« $key » doit être un entier")

    private fun JSONObject.long(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw BackupException.Invalid("« $key » doit être un entier")
    }

    private fun JSONObject.text(key: String): String =
        get(key) as? String ?: throw BackupException.Invalid("« $key » doit être un texte")

    private fun JSONObject.bool(key: String): Boolean =
        get(key) as? Boolean ?: throw BackupException.Invalid("« $key » doit être vrai ou faux")

    private fun <T> JSONObject.optional(key: String, read: JSONObject.(String) -> T): T? =
        if (isNull(key)) null else read(key)

    private fun <T> JSONArray.map(read: (JSONObject) -> T): List<T> = List(length()) { read(getJSONObject(it)) }

    private fun <T> List<T>.toJson(write: (T) -> JSONObject) = JSONArray().also { array -> forEach { array.put(write(it)) } }
}
