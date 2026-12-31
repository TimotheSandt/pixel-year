package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Les périodes peuvent se superposer librement. */
@Dao
interface PeriodDao {
    @Transaction
    @Query("SELECT * FROM periods ORDER BY start, id")
    fun observeAll(): Flow<List<PeriodRecord>>

    @Transaction
    @Query("SELECT * FROM periods ORDER BY start, id")
    suspend fun all(): List<PeriodRecord>

    /**
     * Ajoute [period], ou la remplace si elle a déjà un identifiant, avec exactement [scores] comme
     * notes de catégories. Renvoie son identifiant.
     */
    @Transaction
    suspend fun save(period: PeriodEntity, scores: Map<Long, Int> = emptyMap()): Long {
        require(period.score != null || scores.isNotEmpty() || !period.text.isNullOrBlank()) { "Période sans note ni texte" }
        val id = if (period.id == 0L) {
            insert(period)
        } else {
            require(update(period) == 1) { "Période ${period.id} supprimée entre-temps" }
            deleteScores(period.id)
            period.id
        }
        insertScores(scores.map { (criterionId, score) -> PeriodScoreEntity(id, criterionId, score) })
        return id
    }

    /** Change seulement ses jours : notes, texte et étoile restent. */
    @Query("UPDATE periods SET start = :start, last_day = :end WHERE id = :id")
    suspend fun setDays(id: Long, start: LocalDate, end: LocalDate)

    @Query("UPDATE periods SET manually_memorable = :memorable WHERE id = :id")
    suspend fun setManuallyMemorable(id: Long, memorable: Boolean)

    @Query("SELECT * FROM periods WHERE id = :id")
    suspend fun find(id: Long): PeriodEntity?

    @Query("DELETE FROM periods WHERE id = :id")
    suspend fun delete(id: Long)

    // Briques de la transaction ci-dessus : ne pas les appeler directement.

    @Insert
    suspend fun insert(period: PeriodEntity): Long

    @Update
    suspend fun update(period: PeriodEntity): Int

    @Query("DELETE FROM period_scores WHERE period_id = :id")
    suspend fun deleteScores(id: Long)

    @Insert
    suspend fun insertScores(scores: List<PeriodScoreEntity>)
}
