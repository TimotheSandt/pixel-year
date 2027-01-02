package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import fr.timothesandt.pixelyear.domain.PeriodRules
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.Score
import java.time.LocalDate
import java.time.LocalTime

/** Une journée, identifiée par sa date locale. [globalScore] est nul tant qu'elle n'est pas close. */
@Entity(tableName = "days")
data class DayEntity(
    @PrimaryKey val date: LocalDate,
    @ColumnInfo(name = "global_score") val globalScore: Int? = null,
    val reason: String? = null,
    @ColumnInfo(name = "manually_memorable") val manuallyMemorable: Boolean = false,
) {
    init {
        globalScore?.let(Score::requireValid)
    }
}

/** Archivé, un critère garde son historique ; le supprimer efface aussi ses notes. */
@Entity(tableName = "criteria")
data class CriterionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val archived: Boolean = false,
    /** Heure de son propre rappel ; nulle s'il n'en a pas. */
    @ColumnInfo(name = "reminder_time") val reminderTime: LocalTime? = null,
)

/** Note d'un critère pour un jour. Sans ligne ici, il n'est pas noté : la note globale ne le remplit jamais. */
@Entity(
    tableName = "criterion_scores",
    primaryKeys = ["date", "criterion_id"],
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CriterionEntity::class, ["id"], ["criterion_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("criterion_id")],
)
data class CriterionScoreEntity(
    val date: LocalDate,
    @ColumnInfo(name = "criterion_id") val criterionId: Long,
    val score: Int,
    /** Calculée d'après la nuit et pas choisie : elle cède la place à toute note de la personne. */
    @ColumnInfo(defaultValue = "0") val automatic: Boolean = false,
) {
    init {
        Score.requireValid(score)
    }
}

/** Note effacée par la personne : plus aucune note automatique ne doit revenir ce jour-là pour ce critère. */
@Entity(
    tableName = "automatic_refusals",
    primaryKeys = ["date", "criterion_id"],
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CriterionEntity::class, ["id"], ["criterion_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("criterion_id")],
)
data class AutomaticRefusalEntity(
    val date: LocalDate,
    @ColumnInfo(name = "criterion_id") val criterionId: Long,
)

/** Une note prise dans la journée. [globalScore] est facultatif si au moins un critère est noté. */
@Entity(
    tableName = "moments",
    foreignKeys = [ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("date", "time")],
)
data class MomentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val time: LocalTime,
    @ColumnInfo(name = "global_score") val globalScore: Int? = null,
    val reason: String? = null,
    /** Dans la nuit qui termine [date] : son heure est celle du lendemain au calendrier, et il vient après le soir. */
    @ColumnInfo(name = "after_midnight", defaultValue = "0") val afterMidnight: Boolean = false,
    /** Marqué d'une étoile. Ni lui ni sa journée ne rend l'autre mémorable. */
    @ColumnInfo(defaultValue = "0") val memorable: Boolean = false,
) {
    init {
        globalScore?.let(Score::requireValid)
    }
}

/** Note d'un critère pour un moment. */
@Entity(
    tableName = "moment_scores",
    primaryKeys = ["moment_id", "criterion_id"],
    foreignKeys = [
        ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CriterionEntity::class, ["id"], ["criterion_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("criterion_id")],
)
data class MomentScoreEntity(
    @ColumnInfo(name = "moment_id") val momentId: Long,
    @ColumnInfo(name = "criterion_id") val criterionId: Long,
    val score: Int,
) {
    init {
        Score.requireValid(score)
    }
}

/**
 * Plusieurs jours d'affilée, bornes comprises, avec une note globale, des notes de critères, un texte, ou
 * plusieurs à la fois. Jamais recopiée dans ses journées : la supprimer les rend à leur état d'avant.
 */
@Entity(tableName = "periods")
data class PeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: LocalDate,
    @ColumnInfo(name = "last_day") val end: LocalDate,
    val score: Int? = null,
    val text: String? = null,
    /** L'étoile. Une note haute ou basse ne rend jamais une période mémorable toute seule. */
    @ColumnInfo(name = "manually_memorable", defaultValue = "0") val manuallyMemorable: Boolean = false,
) {
    init {
        score?.let(Score::requireValid)
        require(PeriodRules.length(start, end) >= PeriodRules.SHORTEST) { "Période de moins de deux jours" }
    }
}

/** Note d'un critère pour une période. */
@Entity(
    tableName = "period_scores",
    primaryKeys = ["period_id", "criterion_id"],
    foreignKeys = [
        ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CriterionEntity::class, ["id"], ["criterion_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("criterion_id")],
)
data class PeriodScoreEntity(
    @ColumnInfo(name = "period_id") val periodId: Long,
    @ColumnInfo(name = "criterion_id") val criterionId: Long,
    val score: Int,
) {
    init {
        Score.requireValid(score)
    }
}

/** Une photo ou une vidéo ajoutée dans l'app. [file] est le nom de la copie privée, jamais un chemin. */
interface StoredPhoto {
    val id: Long
    val file: String

    /** Durée d'une vidéo en millisecondes ; nulle pour une photo. */
    val duration: Long?

    /** Ajoutée avant que l'app garde les informations de l'original. Jamais vrai pour une nouvelle. */
    val toComplete: Boolean
}

/** Une photo ajoutée à une journée, et peut-être à un de ses moments : elle se voit alors dans les deux. */
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        // Un moment supprimé laisse ses photos à la journée.
        ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("date"), Index("file", unique = true), Index("moment_id")],
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) override val id: Long = 0,
    val date: LocalDate,
    override val file: String,
    @ColumnInfo(name = "duration_ms") override val duration: Long? = null,
    @ColumnInfo(name = "to_complete", defaultValue = "0") override val toComplete: Boolean = false,
    /** Toujours un moment de [date]. */
    @ColumnInfo(name = "moment_id") val momentId: Long? = null,
) : StoredPhoto {
    init {
        requireMedia(this)
    }
}

/** Une photo ajoutée à une période, et non à l'un de ses jours. */
@Entity(
    tableName = "period_photos",
    foreignKeys = [ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("period_id"), Index("file", unique = true)],
)
data class PeriodPhotoEntity(
    @PrimaryKey(autoGenerate = true) override val id: Long = 0,
    @ColumnInfo(name = "period_id") val periodId: Long,
    override val file: String,
    @ColumnInfo(name = "duration_ms") override val duration: Long? = null,
    @ColumnInfo(name = "to_complete", defaultValue = "0") override val toComplete: Boolean = false,
) : StoredPhoto {
    init {
        requireMedia(this)
    }
}

private fun requireMedia(media: StoredPhoto) {
    val duration = media.duration
    val valid = if (duration == null) BackupArchive.isPhotoName(media.file) else BackupArchive.isVideoName(media.file) && duration >= 0
    require(valid) { "Nom de photo ou de vidéo refusé" }
}

/**
 * Ce que l'original de la copie [file] disait de lui, en JSON : voir `MediaInfo`. À part des photos, et lu seulement
 * pour celle qu'on regarde : il peut y en avoir des milliers.
 */
@Entity(tableName = "media_info")
data class MediaInfoEntity(@PrimaryKey val file: String, val fields: String)

/** Ce qui explique une recherche sans résultat. */
enum class SearchReason {
    /** La galerie visible est vide, ou rien n'y a pu être lu. */
    NO_PHOTO,

    /** Des photos, mais aucune de la même forme : recadrée, supprimée ou jamais venue de ce téléphone. */
    NO_SAME_SHAPE,

    /** Des photos de même forme, mais aucune ne montre la même chose. */
    NO_LOOKALIKE,

    /** L'app ne voit qu'une partie des photos. */
    PARTIAL_ACCESS,

    /** La copie gardée par l'app ne se lit plus. */
    UNREADABLE,

    /** La personne a dit qu'aucune des ressemblantes n'était la bonne. */
    REJECTED,
}

enum class SearchState {
    /** Des candidats ressemblent, aucun n'est certain. */
    TO_CHOOSE,
    NOT_FOUND,

    /** La personne ne veut plus qu'on la cherche. */
    IGNORED,
}

/** Où en est la recherche de l'original d'une copie [file] à compléter. Sans ligne, elle n'a pas encore été cherchée. */
@Entity(tableName = "media_search")
data class MediaSearchEntity(
    @PrimaryKey val file: String,
    val state: SearchState,
    /** Adresses des candidats dans la galerie, une par ligne. */
    val candidates: String = "",
    /** Pourquoi elle n'a pas été trouvée, si on le sait. */
    val reason: SearchReason? = null,
)

/** D'où vient le lieu d'une note. */
enum class PlaceSource {
    /** Mesuré en enregistrant la note. */
    AUTOMATIC,

    /** Repris d'une photo de la journée. */
    PHOTO,

    /** Choisi par la personne. */
    MANUAL,

    /** Retiré par la personne : plus rien d'automatique ne doit revenir. Sans coordonnées. */
    REMOVED,
}

/** Le lieu d'une note, de journée ou de moment. */
interface NotedPlace {
    val latitude: Double?
    val longitude: Double?

    /** Rayon de l'erreur, en mètres ; nul si on ne le sait pas. */
    val accuracy: Double?
    val source: PlaceSource
    val place: Place? get() = Place.of(latitude, longitude)
}

@Entity(
    tableName = "day_places",
    foreignKeys = [ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE)],
)
data class DayPlaceEntity(
    @PrimaryKey val date: LocalDate,
    override val latitude: Double?,
    override val longitude: Double?,
    override val accuracy: Double?,
    override val source: PlaceSource,
) : NotedPlace {
    init {
        requirePlace(this)
    }
}

@Entity(
    tableName = "moment_places",
    foreignKeys = [ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.CASCADE)],
)
data class MomentPlaceEntity(
    @PrimaryKey @ColumnInfo(name = "moment_id") val momentId: Long,
    override val latitude: Double?,
    override val longitude: Double?,
    override val accuracy: Double?,
    override val source: PlaceSource,
) : NotedPlace {
    init {
        requirePlace(this)
    }
}

/** Le lieu d'une photo ou d'une vidéo, tiré de ses informations pour pouvoir chercher par endroit. */
@Entity(tableName = "media_places")
data class MediaPlaceEntity(@PrimaryKey val file: String, val latitude: Double, val longitude: Double)

/** Un nom donné par la personne : il vaut pour tous les lieux autour de ce point (`PlaceRules.nameAt`). */
@Entity(tableName = "place_names")
data class PlaceNameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
) {
    init {
        require(name.isNotBlank() && name.length <= PlaceRules.LONGEST_NAME && Place.of(latitude, longitude) != null) { "Nom de lieu refusé" }
    }
}

/** D'où vient une adresse. */
enum class AddressSource {
    /** Le service d'adresses du téléphone, si la personne l'a permis. */
    PHONE,

    /** Un fichier d'adresses gardé sur le téléphone. */
    FILE,
}

/**
 * L'adresse trouvée pour un point ([spot], voir `PlaceRules.spot`). Le point reste la référence : le déplacer change de
 * ligne, donc d'adresse, et corriger l'adresse ne le déplace jamais.
 */
@Entity(tableName = "addresses")
data class AddressEntity(
    @PrimaryKey val spot: String,
    val text: String,
    val source: AddressSource,
    @ColumnInfo(name = "found_on") val foundOn: LocalDate,
) {
    init {
        require(text.isNotBlank() && text.length <= PlaceRules.LONGEST_ADDRESS && PlaceRules.isSpot(spot)) { "Adresse refusée" }
    }
}

/** Quelle IA a écrit un rapport. */
enum class ReportAuthor {
    /** Un modèle qui tourne sur le téléphone. */
    PHONE,

    /** Une autre app, à qui la personne a envoyé un texte et dont elle a rapporté la réponse. */
    APP,

    /** Un service en ligne, avec la clé de la personne. Lisible dès l'export 15, même là où l'app ne le propose pas encore. */
    API,
}

/**
 * Un récap écrit par une IA : d'un mois, d'une année ou depuis le début, selon [scope] (`RecapScope.key`). À part de celui que l'app
 * calcule : lui peut se tromper.
 */
@Entity(tableName = "recaps")
data class RecapEntity(
    @PrimaryKey val scope: String,
    val text: String,
    val author: ReportAuthor,
    @ColumnInfo(name = "written_on") val writtenOn: LocalDate,
    /** La personne l'a corrigé depuis. */
    val edited: Boolean = false,
) {
    init {
        require(text.isNotBlank() && text.length <= LONGEST) { "Rapport vide ou trop long" }
    }

    companion object {
        const val LONGEST = 20_000
    }
}

private fun requirePlace(noted: NotedPlace) = require((noted.place != null) == (noted.source != PlaceSource.REMOVED)) { "Lieu refusé" }
