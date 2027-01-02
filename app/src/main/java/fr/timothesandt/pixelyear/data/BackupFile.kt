package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.domain.TagRefusal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class Backup(val content: JournalContent, val settings: AppSettings)

/** Le fichier ne peut pas être importé. */
sealed class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Invalid(message: String, cause: Throwable? = null) : BackupException(message, cause)
    class NoSpace : BackupException("Plus assez de place")
    class TooRecent(version: Int) : BackupException("Version $version inconnue")
}

/**
 * Le fichier d'export : du JSON versionné, lisible sans l'app.
 * Version 1 : un moment avait une note et une seule cible. Version 2 : une note globale facultative
 * et plusieurs critères. Version 3 : l'heure de rappel d'un critère.
 * Version 4 : notes automatiques, et critères effacés par la personne.
 * Version 5 : périodes de plusieurs jours. Version 6 : leurs notes de critères, et superpositions permises.
 * Version 7 : leur étoile. Version 8 : noms des photos, dont les images sont à côté dans une archive
 * ([BackupArchive]). Version 9 : photos des périodes. Version 10 : vidéos.
 * Version 11 : tags, et propositions refusées.
 * Version 12 : fin de la journée, et moments d'après minuit.
 * Version 13 : photos et vidéos ajoutées sans les informations de l'original. Ces informations sont à côté, dans l'archive.
 * Version 14 : lieu des journées et des moments, noms d'endroits et adresses trouvées.
 * Version 15 : rapports d'année écrits par une IA.
 * Version 16 : photos et vidéos rangées dans un moment de leur journée.
 * Version 17 : tags des moments, des photos et des vidéos, et par qui chaque tag a été posé. Un passage de « Créer tous les tags »
 * en cours, et ce qu'il proposait, ne sont pas exportés : on le relance.
 * Version 18 : moments mémorables.
 * Version 19 : récaps d'un mois ou de tout, à côté de ceux d'une année.
 * Toutes se lisent.
 */
object BackupFile {
    const val VERSION = 19
    private const val FORMAT = "pixel-year"

    fun write(backup: Backup): String {
        val (content, settings) = backup
        val scores = content.criterionScores.groupBy { it.date }
        val moments = content.moments.groupBy { it.date }
        val momentScores = content.momentScores.groupBy { it.momentId }
        val refusals = content.refusals.groupBy { it.date }
        val periodScores = content.periodScores.groupBy { it.periodId }
        val periodPhotos = content.periodPhotos.groupBy { it.periodId }
        val photos = content.photos.groupBy { it.date }
        val dayTags = content.dayTags.groupBy({ it.date }, { Placed(it.tagId, it.fromText, it.run) })
        val momentTags = content.momentTags.groupBy({ it.momentId }, { Placed(it.tagId, it.fromText, it.run) })
        val periodTags = content.periodTags.groupBy({ it.periodId }, { Placed(it.tagId, it.fromText, it.run) })
        val dayRefusals = content.dayTagRefusals.groupBy({ it.date }, { TagRefusal(it.key, it.evidence) })
        val momentRefusals = content.momentTagRefusals.groupBy({ it.momentId }, { TagRefusal(it.key, it.evidence) })
        val periodRefusals = content.periodTagRefusals.groupBy({ it.periodId }, { TagRefusal(it.key, it.evidence) })
        val dayPlaces = content.dayPlaces.associateBy { it.date }
        val momentPlaces = content.momentPlaces.associateBy { it.momentId }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put(
                "settings",
                JSONObject()
                    .put("reminderTime", settings.reminder.evening.toString())
                    .put("reminderFollowUp", settings.reminder.followUp)
                    .put("memorableHigh", settings.thresholds.high)
                    .put("memorableLow", settings.thresholds.low)
                    .put("dayEndHour", settings.dayEnd.hour),
            )
            .put(
                "criteria",
                content.criteria.toJson {
                    JSONObject()
                        .put("id", it.id).put("name", it.name).put("position", it.position).put("archived", it.archived)
                        .putOpt("reminderTime", it.reminderTime?.toString())
                },
            )
            .put("mediaToComplete", JSONArray((content.photos + content.periodPhotos).filter { it.toComplete }.map { it.file }))
            .put("placeNames", content.placeNames.toJson { JSONObject().put("name", it.name).put("latitude", it.latitude).put("longitude", it.longitude) })
            .put(
                "addresses",
                content.addresses.toJson {
                    JSONObject().put("spot", it.spot).put("text", it.text).put("source", it.source.name).put("foundOn", it.foundOn.toString())
                },
            )
            .put(
                "reports",
                content.reports.toJson {
                    JSONObject().put("scope", it.scope).put("text", it.text).put("author", it.author.name).put("writtenOn", it.writtenOn.toString()).put("edited", it.edited)
                },
            )
            .put("tags", content.tags.toJson { JSONObject().put("id", it.id).put("name", it.name).putOpt("run", it.run) })
            .put("tagRuns", content.tagRuns.toJson { JSONObject().put("id", it.id).put("started", it.started.toString()).put("withAi", it.withAi) })
            .put("mediaTags", content.mediaTags.toJson { JSONObject().put("file", it.file).put("tag", it.tagId).putOpt("run", it.run) })
            .put("refusedMediaTags", content.mediaTagRefusals.toJson { JSONObject().put("file", it.file).put("name", it.key).put("evidence", it.evidence) })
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
                                    .put("automatic", it.automatic)
                            },
                        )
                        .putMedia(photos[day.date].orEmpty())
                        .putPlace(dayPlaces[day.date])
                        .putTags(dayTags[day.date].orEmpty(), dayRefusals[day.date].orEmpty())
                        .put("erased", refusals[day.date].orEmpty().toJson { JSONObject().put("criterion", it.criterionId) })
                        .put(
                            "moments",
                            moments[day.date].orEmpty().toJson {
                                JSONObject()
                                    .put("time", it.time.toString())
                                    .put("afterMidnight", it.afterMidnight)
                                    .put("memorable", it.memorable)
                                    .putPlace(momentPlaces[it.id])
                                    .putOpt("score", it.globalScore)
                                    .putOpt("reason", it.reason)
                                    .putTags(momentTags[it.id].orEmpty(), momentRefusals[it.id].orEmpty())
                                    .put("media", JSONArray(photos[day.date].orEmpty().filter { photo -> photo.momentId == it.id }.map { photo -> photo.file }))
                                    .put(
                                        "criteria",
                                        momentScores[it.id].orEmpty().toJson { score ->
                                            JSONObject().put("criterion", score.criterionId).put("score", score.score)
                                        },
                                    )
                            },
                        )
                },
            )
            .put(
                "periods",
                content.periods.toJson {
                    JSONObject()
                        .put("start", it.start.toString()).put("end", it.end.toString())
                        .putOpt("score", it.score).putOpt("text", it.text)
                        .put("memorable", it.manuallyMemorable)
                        .putMedia(periodPhotos[it.id].orEmpty())
                        .putTags(periodTags[it.id].orEmpty(), periodRefusals[it.id].orEmpty())
                        .put(
                            "criteria",
                            periodScores[it.id].orEmpty().toJson { score ->
                                JSONObject().put("criterion", score.criterionId).put("score", score.score)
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
        check(version >= 1) { "Version $version invalide" }

        val criteria = root.getJSONArray("criteria").map {
            CriterionEntity(
                id = it.long("id"),
                name = it.text("name"),
                position = it.int("position"),
                archived = it.bool("archived"),
                reminderTime = it.optional("reminderTime") { key -> LocalTime.parse(text(key)) },
            )
        }
        val ids = criteria.map { it.id }.toSet()
        check(ids.size == criteria.size) { "Critère en double" }
        // 0 demanderait à la base d'inventer un identifiant.
        check(criteria.all { it.id > 0 && it.name.isNotBlank() }) { "Critère sans nom ou sans identifiant" }
        fun known(id: Long) = id.also { check(it in ids) { "Critère $it inconnu" } }

        // Avant la version 13, aucune copie n'avait les informations de son original.
        val incomplete = root.optional("mediaToComplete") { key -> getJSONArray(key) }
            ?.let { names -> List(names.length()) { names.get(it) as? String ?: "" } }.orEmpty().toSet()
        fun isToComplete(file: String) = version < 13 || file in incomplete
        val read = root.optional("tags") { key -> getJSONArray(key) }?.map { TagEntity(it.long("id"), it.text("name"), run = it.run()) }.orEmpty()
        val tagIds = read.map { it.id }.toSet()
        check(tagIds.size == read.size && read.distinctBy { it.key }.size == read.size) { "Tag en double" }
        check(read.all { it.id > 0 }) { "Tag sans identifiant" }
        // Un passage interrompu ne reprend pas ailleurs : ce qu'il avait lu n'est pas dans le fichier.
        val runs = root.optional("tagRuns") { key -> getJSONArray(key) }
            ?.map { TagRunEntity(it.long("id"), LocalDateTime.parse(it.text("started")), it.bool("withAi"), finished = true) }.orEmpty()
        val runIds = runs.map { it.id }.toSet()
        check(runIds.size == runs.size && runIds.all { it > 0 }) { "Passage en double ou sans identifiant" }
        fun knownTag(id: Long) = id.also { check(it in tagIds) { "Tag $it inconnu" } }
        fun knownRun(run: Long?) = run.also { check(it == null || it in runIds) { "Passage $it inconnu" } }
        // Créé par un passage annulé depuis : il est à la personne.
        val tags = read.map { if (it.run in runIds) it else it.copy(run = null) }
        fun JSONObject.tags(): List<Placed> = optional("tags") { key -> getJSONArray(key) }
            ?.map { Placed(knownTag(it.long("tag")), it.optional("fromText") { key -> bool(key) } == true, knownRun(it.run())) }.orEmpty()
            .also { all -> check(all.distinctBy { it.tag }.size == all.size) { "Tag posé deux fois" } }
        val dayTags = mutableListOf<DayTagEntity>()
        val periodTags = mutableListOf<PeriodTagEntity>()
        val momentTags = mutableListOf<MomentTagEntity>()
        val momentTagRefusals = mutableListOf<MomentTagRefusalEntity>()
        val dayRefusals = mutableListOf<DayTagRefusalEntity>()
        val periodRefusals = mutableListOf<PeriodTagRefusalEntity>()

        val dayPlaces = mutableListOf<DayPlaceEntity>()
        val momentPlaces = mutableListOf<MomentPlaceEntity>()
        val scores = mutableListOf<CriterionScoreEntity>()
        val moments = mutableListOf<MomentEntity>()
        val momentScores = mutableListOf<MomentScoreEntity>()
        val refusals = mutableListOf<AutomaticRefusalEntity>()
        val photos = mutableListOf<PhotoEntity>()
        val days = root.getJSONArray("days").map { day ->
            val date = LocalDate.parse(day.text("date"))
            scores += day.getJSONArray("criteria").map {
                CriterionScoreEntity(
                    date = date,
                    criterionId = known(it.long("criterion")),
                    score = it.int("score"),
                    automatic = it.optional("automatic") { key -> bool(key) } == true,
                )
            }
            val pictures = day.media().map { (name, duration) -> PhotoEntity(date = date, file = name, duration = duration, toComplete = isToComplete(name)) }
            day.place()?.let { (latitude, longitude, accuracy, source) -> dayPlaces += DayPlaceEntity(date, latitude, longitude, accuracy, source) }
            dayTags += day.tags().map { DayTagEntity(date, it.tag, it.fromText, it.run) }
            dayRefusals += day.refusedTags().map { DayTagRefusalEntity(date, it.key, it.evidence) }
            refusals += day.optional("erased") { key -> getJSONArray(key) }?.map {
                AutomaticRefusalEntity(date, known(it.long("criterion")))
            }.orEmpty()
            val inMoments = mutableMapOf<String, Long>()
            day.getJSONArray("moments").map {
                // Numérotés ici : les notes de critères doivent retrouver leur moment dans la base.
                val id = moments.size + 1L
                val target = if (version == 1) it.optional("criterion") { key -> known(long(key)) } else null
                val own = when {
                    target != null -> listOf(MomentScoreEntity(id, target, it.int("score")))
                    version == 1 -> emptyList()
                    else -> it.getJSONArray("criteria").map { score ->
                        MomentScoreEntity(id, known(score.long("criterion")), score.int("score"))
                    }
                }
                val moment = MomentEntity(
                    id = id,
                    date = date,
                    time = LocalTime.parse(it.text("time")),
                    globalScore = if (target != null) null else it.optional("score") { key -> int(key) },
                    reason = it.optional("reason") { key -> text(key) },
                    afterMidnight = it.optional("afterMidnight") { key -> bool(key) } == true,
                    memorable = it.optional("memorable") { key -> bool(key) } == true,
                )
                check(moment.globalScore != null || own.isNotEmpty()) { "Moment sans note" }
                moments += moment
                it.place()?.let { (latitude, longitude, accuracy, source) -> momentPlaces += MomentPlaceEntity(id, latitude, longitude, accuracy, source) }
                momentScores += own
                momentTags += it.tags().map { tag -> MomentTagEntity(id, tag.tag, tag.fromText, tag.run) }
                momentTagRefusals += it.refusedTags().map { refusal -> MomentTagRefusalEntity(id, refusal.key, refusal.evidence) }
                it.optional("media") { key -> getJSONArray(key) }?.let { names -> List(names.length(), names::getString) }.orEmpty().forEach { name ->
                    check(pictures.any { photo -> photo.file == name }) { "Photo d'un moment absente de sa journée" }
                    check(inMoments.put(name, id) == null) { "Photo dans deux moments" }
                }
            }
            photos += pictures.map { it.copy(momentId = inMoments[it.file]) }
            DayEntity(
                date = date,
                globalScore = day.optional("score") { key -> int(key) },
                reason = day.optional("reason") { key -> text(key) },
                manuallyMemorable = day.bool("memorable"),
            )
        }
        check(days.distinctBy { it.date }.size == days.size) { "Journée en double" }
        check(scores.distinctBy { it.date to it.criterionId }.size == scores.size) { "Note de critère en double" }
        check(refusals.distinct().size == refusals.size) { "Critère effacé deux fois" }
        check(momentScores.distinctBy { it.momentId to it.criterionId }.size == momentScores.size) {
            "Note de critère en double dans un moment"
        }

        val periodScores = mutableListOf<PeriodScoreEntity>()
        val periodPhotos = mutableListOf<PeriodPhotoEntity>()
        val periods = root.optional("periods") { key -> getJSONArray(key) }?.map { it }.orEmpty().mapIndexed { index, it ->
            val id = index + 1L
            val own = it.optional("criteria") { key -> getJSONArray(key) }?.map { score ->
                PeriodScoreEntity(id, known(score.long("criterion")), score.int("score"))
            }.orEmpty()
            check(own.distinctBy { score -> score.criterionId }.size == own.size) { "Note de critère en double dans une période" }
            periodScores += own
            val pictures = it.media().map { (name, duration) -> PeriodPhotoEntity(periodId = id, file = name, duration = duration, toComplete = isToComplete(name)) }
            periodPhotos += pictures
            val ownTags = it.tags()
            periodTags += ownTags.map { tag -> PeriodTagEntity(id, tag.tag, tag.fromText, tag.run) }
            periodRefusals += it.refusedTags().map { refusal -> PeriodTagRefusalEntity(id, refusal.key, refusal.evidence) }
            val period = PeriodEntity(
                id = id,
                start = LocalDate.parse(it.text("start")),
                end = LocalDate.parse(it.text("end")),
                score = it.optional("score") { key -> int(key) },
                text = it.optional("text") { key -> text(key) },
                manuallyMemorable = it.optional("memorable") { key -> bool(key) } ?: false,
            )
            check(period.score != null || own.isNotEmpty() || pictures.isNotEmpty() || ownTags.isNotEmpty() || !period.text.isNullOrBlank()) {
                "Période vide"
            }
            period
        }

        val files = photos.map { it.file } + periodPhotos.map { it.file }
        check(files.toSet().size == files.size) { "Photo en double" }
        val fileNames = files.toSet()
        fun knownFile(file: String) = file.also { check(it in fileNames) { "Tag d'une photo absente" } }
        val mediaTags = root.optional("mediaTags") { key -> getJSONArray(key) }
            ?.map { MediaTagEntity(knownFile(it.text("file")), knownTag(it.long("tag")), knownRun(it.run())) }.orEmpty()
        check(mediaTags.distinctBy { it.file to it.tagId }.size == mediaTags.size) { "Tag posé deux fois" }
        val mediaTagRefusals = root.optional("refusedMediaTags") { key -> getJSONArray(key) }
            ?.map { MediaTagRefusalEntity(knownFile(it.text("file")), it.text("name"), it.text("evidence")) }.orEmpty().distinct()

        val placeNames = root.optional("placeNames") { key -> getJSONArray(key) }?.map {
            PlaceNameEntity(name = it.text("name"), latitude = it.number("latitude"), longitude = it.number("longitude"))
        }.orEmpty()
        val addresses = root.optional("addresses") { key -> getJSONArray(key) }?.map {
            val source = it.text("source").let { name -> AddressSource.entries.find { source -> source.name == name } }
            AddressEntity(it.text("spot"), it.text("text"), source ?: throw BackupException.Invalid("Origine d'adresse inconnue"), LocalDate.parse(it.text("foundOn")))
        }.orEmpty()
        check(addresses.distinctBy { it.spot }.size == addresses.size) { "Adresse en double" }

        val reports = root.optional("reports") { key -> getJSONArray(key) }?.map {
            val author = it.text("author").let { name -> ReportAuthor.entries.find { author -> author.name == name } }
            RecapEntity(
                if (version < 19) "${it.int("year")}" else it.text("scope").also { key -> if (RecapScope.of(key) == null) throw BackupException.Invalid("Portée de récap inconnue") }, it.text("text"), author ?: throw BackupException.Invalid("Auteur de rapport inconnu"), LocalDate.parse(it.text("writtenOn")), it.bool("edited"),
            )
        }.orEmpty()
        check(reports.distinctBy { it.scope }.size == reports.size) { "Rapport en double" }

        val settings = root.getJSONObject("settings")
        return Backup(
            JournalContent(
                criteria, days, scores, moments, momentScores, refusals, periods, periodScores, photos, periodPhotos,
                tags, dayTags, periodTags, dayRefusals, periodRefusals, dayPlaces, momentPlaces, placeNames, addresses, reports,
                momentTags, mediaTags, momentTagRefusals, mediaTagRefusals, runs,
            ),
            AppSettings(
                ReminderSettings(LocalTime.parse(settings.text("reminderTime")), settings.bool("reminderFollowUp")),
                MemorableThresholds(settings.int("memorableHigh"), settings.int("memorableLow")),
                DayEnd(settings.optional("dayEndHour") { key -> int(key) } ?: 0),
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

    private fun JSONObject.putMedia(media: List<StoredPhoto>): JSONObject {
        val (photos, videos) = media.partition { it.duration == null }
        return put("photos", JSONArray(photos.map { it.file }))
            .put("videos", videos.toJson { JSONObject().put("file", it.file).put("duration", it.duration) })
    }

    /** Noms des fichiers, et durée des vidéos. */
    private fun JSONObject.media(): List<Pair<String, Long?>> {
        val photos = optional("photos") { key -> getJSONArray(key) }
            ?.let { names -> List(names.length()) { names.get(it) as? String ?: "" } }.orEmpty()
        val videos = optional("videos") { key -> getJSONArray(key) }?.map { it.text("file") to it.long("duration") }.orEmpty()
        return photos.map { it to null } + videos
    }

    /** Un tag posé quelque part, et par qui : voir [DayTagEntity]. */
    private data class Placed(val tag: Long, val fromText: Boolean, val run: Long?)

    private fun JSONObject.run(): Long? = optional("run") { key -> long(key) }

    private fun JSONObject.putTags(tags: List<Placed>, refusals: List<TagRefusal>): JSONObject =
        put("tags", tags.toJson { JSONObject().put("tag", it.tag).put("fromText", it.fromText).putOpt("run", it.run) })
            .put("refusedTags", refusals.toJson { JSONObject().put("name", it.key).put("evidence", it.evidence) })

    private fun JSONObject.putPlace(noted: NotedPlace?): JSONObject = if (noted == null) this else put(
        "place",
        JSONObject().putOpt("latitude", noted.latitude).putOpt("longitude", noted.longitude).putOpt("accuracy", noted.accuracy)
            .put("source", noted.source.name),
    )

    private data class ReadPlace(val latitude: Double?, val longitude: Double?, val accuracy: Double?, val source: PlaceSource)

    private fun JSONObject.place(): ReadPlace? = optional("place") { key -> getJSONObject(key) }?.run {
        val source = text("source").let { name -> PlaceSource.entries.find { it.name == name } } ?: throw BackupException.Invalid("Origine de lieu inconnue")
        ReadPlace(optional("latitude") { number(it) }, optional("longitude") { number(it) }, optional("accuracy") { number(it) }, source)
    }

    private fun JSONObject.number(key: String): Double =
        (get(key) as? Number)?.toDouble() ?: throw BackupException.Invalid("« $key » doit être un nombre")

    private fun JSONObject.refusedTags(): Set<TagRefusal> =
        optional("refusedTags") { key -> getJSONArray(key) }?.map { TagRefusal(it.text("name"), it.text("evidence")) }.orEmpty().toSet()

    private fun JSONObject.bool(key: String): Boolean =
        get(key) as? Boolean ?: throw BackupException.Invalid("« $key » doit être vrai ou faux")

    private fun <T> JSONObject.optional(key: String, read: JSONObject.(String) -> T): T? =
        if (isNull(key)) null else read(key)

    private fun <T> JSONArray.map(read: (JSONObject) -> T): List<T> = List(length()) { read(getJSONObject(it)) }

    private fun <T> List<T>.toJson(write: (T) -> JSONObject) = JSONArray().also { array -> forEach { array.put(write(it)) } }
}
