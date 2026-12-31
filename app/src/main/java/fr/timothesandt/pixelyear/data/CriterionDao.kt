package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalTime

/** Pas de suppression : on archive, pour garder l'historique des notes. */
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

    /** Range les critères dans l'ordre de [ids]. */
    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { position, id -> setPosition(id, position) }
    }

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("UPDATE criteria SET archived = 0 WHERE id = :id")
    suspend fun unarchive(id: Long)

    @Insert
    suspend fun insert(criterion: CriterionEntity): Long

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM criteria")
    suspend fun nextPosition(): Int

    @Query("UPDATE criteria SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)
}
