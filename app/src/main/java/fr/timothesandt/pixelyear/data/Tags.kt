package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
import androidx.room.DatabaseView
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import fr.timothesandt.pixelyear.domain.TagRules
import java.time.LocalDate

/** Un tag de la personne. [key] évite « Été » et « ete » côte à côte. */
@Entity(tableName = "tags", indices = [Index("key", unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val key: String = TagRules.key(name),
    /** Le passage qui l'a créé ; nul si c'est la personne, ou si elle l'a renommé depuis. */
    @ColumnInfo(name = "run_id") val run: Long? = null,
) {
    init {
        require(name.isNotEmpty() && name == TagRules.clean(name) && key == TagRules.key(name)) { "Nom de tag refusé" }
    }
}

/*
 * Où un tag est posé. Partout, `run_id` dit par qui : nul, c'est la personne ; sinon c'est ce passage de « Créer tous les tags »
 * (`TagRunEntity`). `from_text` : d'après ce qui est écrit à cet endroit. Un tag de photo ou de moment n'est jamais recopié
 * dans sa journée : `TaggedDayView` les réunit.
 */

@Entity(
    tableName = "day_tags",
    primaryKeys = ["date", "tag_id"],
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class DayTagEntity(
    val date: LocalDate,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "from_text", defaultValue = "0") val fromText: Boolean = false,
    @ColumnInfo(name = "run_id") val run: Long? = null,
)

@Entity(
    tableName = "moment_tags",
    primaryKeys = ["moment_id", "tag_id"],
    foreignKeys = [
        ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class MomentTagEntity(
    @ColumnInfo(name = "moment_id") val momentId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "from_text", defaultValue = "0") val fromText: Boolean = false,
    @ColumnInfo(name = "run_id") val run: Long? = null,
)

@Entity(
    tableName = "period_tags",
    primaryKeys = ["period_id", "tag_id"],
    foreignKeys = [
        ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class PeriodTagEntity(
    @ColumnInfo(name = "period_id") val periodId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "from_text", defaultValue = "0") val fromText: Boolean = false,
    @ColumnInfo(name = "run_id") val run: Long? = null,
)

/**
 * Les tags d'une photo ou d'une vidéo, de journée comme de période. Par nom de fichier, unique entre les deux, comme `media_info` :
 * sans lien, toute suppression de photo appelle [TagDao.deleteOrphanMedia] dans sa transaction.
 */
@Entity(
    tableName = "media_tags",
    primaryKeys = ["file", "tag_id"],
    foreignKeys = [ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tag_id")],
)
data class MediaTagEntity(
    val file: String,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "run_id") val run: Long? = null,
)

/**
 * LE point d'entrée « quels tags pour quel jour » : ceux de la journée, de ses moments et de ses photos, une fois chacun.
 * Ceux d'une période qui la couvre n'y sont pas : voir [YearSource.daysTagged].
 */
@DatabaseView(
    viewName = "tagged_days",
    value = "SELECT date, tag_id FROM day_tags " +
        "UNION SELECT moments.date, tag_id FROM moment_tags JOIN moments ON moments.id = moment_id " +
        "UNION SELECT photos.date, tag_id FROM media_tags JOIN photos ON photos.file = media_tags.file",
)
data class TaggedDayView(val date: LocalDate, @ColumnInfo(name = "tag_id") val tagId: Long)

/** Les tags des photos d'une période. Ils la font retrouver ; une photo ne compte que pour le jour où elle a été prise, voir [YearSource.daysTagged]. */
@DatabaseView(
    viewName = "period_media_tags",
    value = "SELECT DISTINCT period_id, tag_id FROM media_tags JOIN period_photos ON period_photos.file = media_tags.file",
)
data class PeriodMediaTagView(@ColumnInfo(name = "period_id") val periodId: Long, @ColumnInfo(name = "tag_id") val tagId: Long)

/**
 * Proposition dont la personne n'a pas voulu ce jour-là : voir [fr.timothesandt.pixelyear.domain.TagRefusal].
 * Sans lien vers la journée : un refus ne doit pas créer une journée où il n'y a rien, ni en garder une.
 */
@Entity(tableName = "day_tag_refusals", primaryKeys = ["date", "key", "evidence"])
data class DayTagRefusalEntity(val date: LocalDate, val key: String, val evidence: String)

@Entity(
    tableName = "moment_tag_refusals",
    primaryKeys = ["moment_id", "key", "evidence"],
    foreignKeys = [ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.CASCADE)],
)
data class MomentTagRefusalEntity(@ColumnInfo(name = "moment_id") val momentId: Long, val key: String, val evidence: String)

@Entity(
    tableName = "period_tag_refusals",
    primaryKeys = ["period_id", "key", "evidence"],
    foreignKeys = [ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE)],
)
data class PeriodTagRefusalEntity(@ColumnInfo(name = "period_id") val periodId: Long, val key: String, val evidence: String)

/** Par nom de fichier, comme [MediaTagEntity]. */
@Entity(tableName = "media_tag_refusals", primaryKeys = ["file", "key", "evidence"])
data class MediaTagRefusalEntity(val file: String, val key: String, val evidence: String)

/** Un endroit qui peut porter des tags. */
sealed interface TagTarget {
    /** Pour retenir qu'il a été lu. */
    val code: String

    data class Day(val date: LocalDate) : TagTarget {
        override val code get() = "day:$date"
    }

    data class Moment(val id: Long) : TagTarget {
        override val code get() = "moment:$id"
    }

    data class Period(val id: Long) : TagTarget {
        override val code get() = "period:$id"
    }

    data class Media(val file: String) : TagTarget {
        override val code get() = "media:$file"
    }
}

/** Un tag à l'endroit où il est posé, et d'où il vient. */
data class PlacedTag(
    @Embedded val tag: TagEntity,
    @ColumnInfo(name = "placed_from_text") val fromText: Boolean,
    /** Le passage qui l'a posé ; nul si c'est la personne. */
    @ColumnInfo(name = "placed_run") val run: Long?,
    /** Ce passage avait-il l'IA, ou seulement les mots-clés ? */
    @ColumnInfo(name = "placed_by_ai") val byAi: Boolean?,
)

/** Ce qu'effacer un tag retire. */
data class TagImpact(
    /** Journées qui le portent, elles-mêmes, par un moment ou par une photo. */
    val days: Int,
    val periods: Int,
    /** Périodes qui n'ont rien d'autre : elles disparaissent aussi. */
    val emptiedPeriods: Int,
) {
    companion object {
        fun of(days: List<DayRecord>, periods: List<PeriodRecord>, tagId: Long): TagImpact = TagImpact(
            days = days.count { it.hasTag(tagId) },
            periods = periods.count { it.isFoundBy(tagId) },
            emptiedPeriods = periods.count { period -> period.hasTag(tagId) && !period.copy(tags = period.tags.filter { it.id != tagId }).hasContent },
        )
    }
}

/** Une journée ou une période qui porte un tag. */
sealed interface Tagged {
    val date: LocalDate
}

data class TaggedDay(val day: DaySummary) : Tagged {
    override val date: LocalDate get() = day.date
}

data class TaggedPeriod(val record: PeriodRecord) : Tagged {
    override val date: LocalDate get() = record.period.end
}

/** Tout ce qui porte [tagId], du plus récent au plus ancien. Une période compte une fois, pas ses jours. */
fun tagged(days: List<DayRecord>, periods: List<PeriodRecord>, tagId: Long): List<Tagged> {
    val dates = days.filter { it.hasTag(tagId) }.map { it.day.date }.toSet()
    return (daySummaries(days, periods).filter { it.date in dates }.map(::TaggedDay) +
        periods.filter { it.isFoundBy(tagId) }.sortedByDescending { it.period.start }.map(::TaggedPeriod))
        .sortedByDescending { it.date }
}

/** Elle-même, par un moment ou par une photo. */
fun DayRecord.hasTag(tagId: Long): Boolean = tags.any { it.id == tagId }

/** Elle-même : ses jours le portent alors aussi. */
fun PeriodRecord.hasTag(tagId: Long): Boolean = tags.any { it.id == tagId }

/** Elle-même, ou par une de ses photos. */
fun PeriodRecord.isFoundBy(tagId: Long): Boolean = hasTag(tagId) || mediaTags.any { it.id == tagId }
fun List<TagEntity>.names(): List<String> = sortedBy { it.key }.map { it.name }
