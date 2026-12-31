package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.Score
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface JournalDao {
    @Query("SELECT * FROM days WHERE date = :date")
    fun observeDay(date: LocalDate): Flow<DayEntity?>

    /** Journées de [from] à [to] inclus, closes ou non. */
    @Query("SELECT * FROM days WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeDays(from: LocalDate, to: LocalDate): Flow<List<DayEntity>>

    /** Toutes les journées, closes ou non. */
    @Query("SELECT * FROM days ORDER BY date")
    fun observeAllDays(): Flow<List<DayEntity>>

    @Query("SELECT MIN(date) FROM days")
    fun observeFirstDay(): Flow<LocalDate?>

    @Query("SELECT * FROM moments WHERE date = :date ORDER BY time, id")
    fun observeMoments(date: LocalDate): Flow<List<MomentEntity>>

    @Query("SELECT * FROM criterion_scores WHERE date = :date")
    fun observeCriterionScores(date: LocalDate): Flow<List<CriterionScoreEntity>>

    /** Clôt la journée, ou corrige une journée déjà close. */
    @Transaction
    suspend fun closeDay(date: LocalDate, globalScore: Int, reason: String?) {
        Score.requireValid(globalScore)
        insertDayIfMissing(DayEntity(date))
        updateGlobalScore(date, globalScore, reason)
    }

    /**
     * Clôt ou corrige la journée avec ses critères, en une seule fois.
     * Dans [criterionScores], une note nulle fait suivre au critère la note globale ;
     * un critère absent n'est pas modifié.
     */
    @Transaction
    suspend fun saveDay(date: LocalDate, globalScore: Int, reason: String?, criterionScores: Map<Long, Int?>) {
        closeDay(date, globalScore, reason)
        criterionScores.forEach { (criterionId, score) ->
            if (score == null) followGlobalScore(date, criterionId) else setCriterionScore(date, criterionId, score)
        }
    }

    @Transaction
    suspend fun setManuallyMemorable(date: LocalDate, memorable: Boolean) {
        insertDayIfMissing(DayEntity(date))
        updateManuallyMemorable(date, memorable)
    }

    /** Enregistre la note d'un critère si elle diffère de la note globale ; sinon il la suit. */
    @Transaction
    suspend fun setCriterionScore(date: LocalDate, criterionId: Long, chosen: Int) {
        insertDayIfMissing(DayEntity(date))
        val own = DayRules.ownCriterionScore(globalScoreOf(date), chosen)
        if (own == null) {
            followGlobalScore(date, criterionId)
        } else {
            upsertCriterionScore(CriterionScoreEntity(date, criterionId, own))
        }
    }

    /** Retire la note propre d'un critère : il suit de nouveau la note globale. */
    @Query("DELETE FROM criterion_scores WHERE date = :date AND criterion_id = :criterionId")
    suspend fun followGlobalScore(date: LocalDate, criterionId: Long)

    /** Ajoute un moment et renvoie son identifiant. La journée reste ouverte. */
    @Transaction
    suspend fun addMoment(moment: MomentEntity): Long {
        insertDayIfMissing(DayEntity(moment.date))
        return insertMoment(moment)
    }

    @Update
    suspend fun updateMoment(moment: MomentEntity)

    @Delete
    suspend fun deleteMoment(moment: MomentEntity)

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Query("SELECT global_score FROM days WHERE date = :date")
    suspend fun globalScoreOf(date: LocalDate): Int?

    @Query("UPDATE days SET global_score = :globalScore, reason = :reason WHERE date = :date")
    suspend fun updateGlobalScore(date: LocalDate, globalScore: Int, reason: String?)

    @Query("UPDATE days SET manually_memorable = :memorable WHERE date = :date")
    suspend fun updateManuallyMemorable(date: LocalDate, memorable: Boolean)

    @Upsert
    suspend fun upsertCriterionScore(score: CriterionScoreEntity)

    @Insert
    suspend fun insertMoment(moment: MomentEntity): Long
}
