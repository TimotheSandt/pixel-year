package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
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
) {
    init {
        require(name.isNotEmpty() && name == TagRules.clean(name) && key == TagRules.key(name)) { "Nom de tag refusé" }
    }
}

@Entity(
    tableName = "day_tags",
    primaryKeys = ["date", "tag_id"],
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class DayTagEntity(val date: LocalDate, @ColumnInfo(name = "tag_id") val tagId: Long)

@Entity(
    tableName = "period_tags",
    primaryKeys = ["period_id", "tag_id"],
    foreignKeys = [
        ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TagEntity::class, ["id"], ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class PeriodTagEntity(@ColumnInfo(name = "period_id") val periodId: Long, @ColumnInfo(name = "tag_id") val tagId: Long)

/** Proposition dont la personne n'a pas voulu ce jour-là : voir [fr.timothesandt.pixelyear.domain.TagRefusal]. */
@Entity(
    tableName = "day_tag_refusals",
    primaryKeys = ["date", "key", "evidence"],
    foreignKeys = [ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE)],
)
data class DayTagRefusalEntity(val date: LocalDate, val key: String, val evidence: String)

@Entity(
    tableName = "period_tag_refusals",
    primaryKeys = ["period_id", "key", "evidence"],
    foreignKeys = [ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE)],
)
data class PeriodTagRefusalEntity(@ColumnInfo(name = "period_id") val periodId: Long, val key: String, val evidence: String)

/** Ce qu'effacer un tag retire. */
data class TagImpact(
    val days: Int,
    val periods: Int,
    /** Périodes qui n'ont rien d'autre : elles disparaissent aussi. */
    val emptiedPeriods: Int,
) {
    companion object {
        fun of(days: List<DayRecord>, periods: List<PeriodRecord>, tagId: Long): TagImpact {
            val tagged = periods.filter { it.hasTag(tagId) }
            return TagImpact(
                days = days.count { it.hasTag(tagId) },
                periods = tagged.size,
                emptiedPeriods = tagged.count { period -> !period.copy(tags = period.tags.filter { it.id != tagId }).hasContent },
            )
        }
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
        periods.filter { it.hasTag(tagId) }.sortedByDescending { it.period.start }.map(::TaggedPeriod))
        .sortedByDescending { it.date }
}

fun DayRecord.hasTag(tagId: Long): Boolean = tags.any { it.id == tagId }
fun PeriodRecord.hasTag(tagId: Long): Boolean = tags.any { it.id == tagId }
fun List<TagEntity>.names(): List<String> = sortedBy { it.key }.map { it.name }
