package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalTime

/** Archiver garde l'historique des notes ; [deleteForever] l'efface. */
@Dao
interface CriterionDao {
    @Query("SELECT * FROM criteria WHERE archived = 0 ORDER BY position, id")
    fun observeActive(): Flow<List<CriterionEntity>>

    /** Tous les critères, archivés compris : nécessaire pour relire les anciennes journées. */
    @Query("SELECT * FROM criteria ORDER BY position, id")
    fun observeAll(): Flow<List<CriterionEntity>>

    /** Ajoute un critère à la fin et renvoie son identifiant. */
    @Transaction
    suspend fun add(name: String): Long {
        require(name.isNotBlank()) { "Un critère doit avoir un nom" }
        return insert(CriterionEntity(name = name.trim(), position = nextPosition()))
    }

    @Query("UPDATE criteria SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    /** [time] nul : plus de rappel propre. */
    @Query("UPDATE criteria SET reminder_time = :time WHERE id = :id")
    suspend fun setReminder(id: Long, time: LocalTime?)

    @Query("UPDATE criteria SET archived = 1 WHERE id = :id")
    suspend fun archive(id: Long)

    /** Remet un critère archivé à la fin de la liste. */
    @Transaction
    suspend fun restore(id: Long) {
        setPosition(id, nextPosition())
        unarchive(id)
    }

    /**
     * Supprime un critère et toutes ses notes, sans retour possible. Un moment qui n'avait pas d'autre
     * note disparaît aussi, et une période sans autre note, ni texte, ni photo, ni tag. Note globale, raison et étoile des journées ne changent pas.
     */
    @Transaction
    suspend fun deleteForever(id: Long) {
        deleteMomentsOnlyNoting(id)
        deleteMomentScoresOf(id)
        deleteDayScoresOf(id)
        deletePeriodsOnlyNoting(id)
        deletePeriodScoresOf(id)
        delete(id)
    }

    /** Range les critères dans l'ordre de [ids]. */
    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { position, id -> setPosition(id, position) }
    }

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("UPDATE criteria SET archived = 0 WHERE id = :id")
    suspend fun unarchive(id: Long)

    @Query(
        """
        DELETE FROM moments WHERE global_score IS NULL
        AND id IN (SELECT moment_id FROM moment_scores WHERE criterion_id = :id)
        AND id NOT IN (SELECT moment_id FROM moment_scores WHERE criterion_id != :id)
        """,
    )
    suspend fun deleteMomentsOnlyNoting(id: Long)

    @Query(
        """
        DELETE FROM periods WHERE score IS NULL AND TRIM(COALESCE(text, '')) = ''
        AND id IN (SELECT period_id FROM period_scores WHERE criterion_id = :id)
        AND id NOT IN (SELECT period_id FROM period_scores WHERE criterion_id != :id)
        AND id NOT IN (SELECT period_id FROM period_photos)
        AND id NOT IN (SELECT period_id FROM period_tags)
        """,
    )
    suspend fun deletePeriodsOnlyNoting(id: Long)

    @Query("DELETE FROM period_scores WHERE criterion_id = :id")
    suspend fun deletePeriodScoresOf(id: Long)

    @Query("DELETE FROM moment_scores WHERE criterion_id = :id")
    suspend fun deleteMomentScoresOf(id: Long)

    @Query("DELETE FROM criterion_scores WHERE criterion_id = :id")
    suspend fun deleteDayScoresOf(id: Long)

    @Query("DELETE FROM criteria WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insert(criterion: CriterionEntity): Long

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM criteria")
    suspend fun nextPosition(): Int

    @Query("UPDATE criteria SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)
}
