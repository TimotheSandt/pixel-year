package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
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

/** Un critère n'est jamais supprimé : archivé, il garde son historique. */
@Entity(tableName = "criteria")
data class CriterionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val archived: Boolean = false,
)

/** Note propre d'un critère pour un jour. Sans ligne ici, le critère suit la note globale. */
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
) {
    init {
        Score.requireValid(score)
    }
}

/** Une note prise dans la journée. [criterionId] nul : le moment vise la note globale. */
@Entity(
    tableName = "moments",
    foreignKeys = [
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CriterionEntity::class, ["id"], ["criterion_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("date", "time"), Index("criterion_id")],
)
data class MomentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val time: LocalTime,
    val score: Int,
    val reason: String? = null,
    @ColumnInfo(name = "criterion_id") val criterionId: Long? = null,
) {
    init {
        Score.requireValid(score)
    }
}
