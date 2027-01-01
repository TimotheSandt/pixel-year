package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import fr.timothesandt.pixelyear.domain.Score
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Une note posée en un toucher depuis le widget, et de quoi l'annuler. */
data class QuickNote(
    val date: LocalDate,
    val written: Int,
    /** Note globale d'avant ; nulle si la journée n'était pas close. */
    val previous: Int?,
    val existed: Boolean,
)

@Dao
interface JournalDao {
    @Query("SELECT * FROM days WHERE date = :date")
    fun observeDay(date: LocalDate): Flow<DayEntity?>

    @Transaction
    @Query("SELECT * FROM days WHERE date = :date")
    fun observeRecord(date: LocalDate): Flow<DayRecord?>

    /** Journées de [from] à [to] inclus, closes ou non. */
    @Transaction
    @Query("SELECT * FROM days WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeRecords(from: LocalDate, to: LocalDate): Flow<List<DayRecord>>

    /** Toutes les journées, closes ou non. */
    @Transaction
    @Query("SELECT * FROM days ORDER BY date")
    fun observeAllRecords(): Flow<List<DayRecord>>

    /** Journées qui ont leur propre note globale. */
    @Query("SELECT date FROM days WHERE global_score IS NOT NULL")
    fun observeNotedDays(): Flow<List<LocalDate>>

    @Query("SELECT MIN(date) FROM days")
    fun observeFirstDay(): Flow<LocalDate?>

    /**
     * Enregistre ou corrige la journée avec ses critères, en une seule fois.
     * Sans [globalScore], la note globale n'est pas touchée : la journée reste ouverte si elle l'était.
     * Dans [criterionScores], une note nulle efface celle du critère, pour de bon : aucune note automatique
     * ne la remplacera. Un critère absent n'est pas modifié.
     */
    @Transaction
    suspend fun saveDay(
        date: LocalDate,
        globalScore: Int?,
        reason: String?,
        criterionScores: Map<Long, Int?> = emptyMap(),
    ) {
        globalScore?.let(Score::requireValid)
        insertDayIfMissing(DayEntity(date))
        updateReason(date, reason)
        if (globalScore != null) updateGlobalScore(date, globalScore)
        criterionScores.forEach { (criterionId, score) ->
            if (score == null) {
                deleteCriterionScore(date, criterionId)
                refuseAutomatic(AutomaticRefusalEntity(date, criterionId))
            } else {
                upsertCriterionScore(CriterionScoreEntity(date, criterionId, score))
            }
        }
    }

    /**
     * Pose ou met à jour une note automatique. Renvoie faux, sans rien changer, si la personne
     * a déjà noté ce critère ce jour-là, dans un moment aussi, ou effacé sa note.
     */
    @Transaction
    suspend fun applyAutomatic(date: LocalDate, criterionId: Long, score: Int): Boolean {
        if (isDecided(date, criterionId)) return false
        insertDayIfMissing(DayEntity(date))
        upsertCriterionScore(CriterionScoreEntity(date, criterionId, score, automatic = true))
        return true
    }

    /** La personne garde la note automatique : elle devient la sienne. */
    @Query("UPDATE criterion_scores SET automatic = 0 WHERE date = :date AND criterion_id = :criterionId")
    suspend fun confirmAutomatic(date: LocalDate, criterionId: Long)

    /**
     * Note rapide : ne change que la note globale. Renvoie la note d'avant, avec [QuickNote.existed]
     * faux si rien n'était enregistré ce jour-là.
     */
    @Transaction
    suspend fun quickRate(date: LocalDate, score: Int): QuickNote {
        Score.requireValid(score)
        val before = findDay(date)
        insertDayIfMissing(DayEntity(date))
        replaceGlobalScore(date, score)
        return QuickNote(date, score, before?.globalScore, existed = before != null)
    }

    /** Remet la note globale d'avant [note], sauf si elle a changé depuis. Renvoie vrai si c'est fait. */
    @Transaction
    suspend fun undo(note: QuickNote): Boolean {
        if (findDay(note.date)?.globalScore != note.written) return false
        replaceGlobalScore(note.date, note.previous)
        if (!note.existed) deleteIfEmpty(note.date)
        return true
    }

    @Transaction
    suspend fun setManuallyMemorable(date: LocalDate, memorable: Boolean) {
        insertDayIfMissing(DayEntity(date))
        updateManuallyMemorable(date, memorable)
    }

    /**
     * Ajoute [moment], ou le remplace s'il a déjà un identifiant, avec exactement [scores] comme
     * notes de critères. Renvoie son identifiant. La journée n'est jamais close par un moment.
     */
    @Transaction
    suspend fun saveMoment(moment: MomentEntity, scores: Map<Long, Int> = emptyMap()): Long {
        require(moment.globalScore != null || scores.isNotEmpty()) { "Un moment doit avoir au moins une note" }
        insertDayIfMissing(DayEntity(moment.date))
        val id = if (moment.id == 0L) {
            insertMoment(moment)
        } else {
            require(updateMoment(moment) == 1) { "Moment ${moment.id} supprimé entre-temps" }
            deleteMomentScores(moment.id)
            moment.id
        }
        insertMomentScores(scores.map { (criterionId, score) -> MomentScoreEntity(id, criterionId, score) })
        return id
    }

    /**
     * [saveMoment], et rend à la journée la note globale d'avant [note], venue du widget : elle devient celle du moment.
     * Rien n'est rendu si la note de la journée a changé depuis.
     */
    @Transaction
    suspend fun saveMomentInsteadOf(note: QuickNote, moment: MomentEntity, scores: Map<Long, Int>): Long {
        if (findDay(note.date)?.globalScore == note.written) replaceGlobalScore(note.date, note.previous)
        return saveMoment(moment, scores)
    }

    @Query("DELETE FROM moments WHERE id = :id")
    suspend fun deleteMoment(id: Long)

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("SELECT * FROM days WHERE date = :date")
    suspend fun findDay(date: LocalDate): DayEntity?

    @Query("UPDATE days SET global_score = :score WHERE date = :date")
    suspend fun replaceGlobalScore(date: LocalDate, score: Int?)

    @Query(DELETE_EMPTY_DAY)
    suspend fun deleteIfEmpty(date: LocalDate)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Query("UPDATE days SET reason = :reason WHERE date = :date")
    suspend fun updateReason(date: LocalDate, reason: String?)

    @Query("UPDATE days SET global_score = :globalScore WHERE date = :date")
    suspend fun updateGlobalScore(date: LocalDate, globalScore: Int)

    @Query("UPDATE days SET manually_memorable = :memorable WHERE date = :date")
    suspend fun updateManuallyMemorable(date: LocalDate, memorable: Boolean)

    @Query(
        """
        SELECT EXISTS (SELECT 1 FROM criterion_scores WHERE date = :date AND criterion_id = :criterionId AND automatic = 0)
        OR EXISTS (SELECT 1 FROM automatic_refusals WHERE date = :date AND criterion_id = :criterionId)
        OR EXISTS (
            SELECT 1 FROM moment_scores JOIN moments ON moments.id = moment_id
            WHERE moments.date = :date AND criterion_id = :criterionId
        )
        """,
    )
    suspend fun isDecided(date: LocalDate, criterionId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun refuseAutomatic(refusal: AutomaticRefusalEntity)

    @Upsert
    suspend fun upsertCriterionScore(score: CriterionScoreEntity)

    @Query("DELETE FROM criterion_scores WHERE date = :date AND criterion_id = :criterionId")
    suspend fun deleteCriterionScore(date: LocalDate, criterionId: Long)

    @Insert
    suspend fun insertMoment(moment: MomentEntity): Long

    @Update
    suspend fun updateMoment(moment: MomentEntity): Int

    @Query("DELETE FROM moment_scores WHERE moment_id = :momentId")
    suspend fun deleteMomentScores(momentId: Long)

    @Insert
    suspend fun insertMomentScores(scores: List<MomentScoreEntity>)
}
