package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PeriodDao {
    @Query("SELECT * FROM periods ORDER BY start, id")
    fun observeAll(): Flow<List<PeriodEntity>>

    /**
     * Ajoute [period], ou la remplace si elle a déjà un identifiant. Refuse, sans rien écrire, si un jour
     * aurait alors deux notes de période, et renvoie celle qui gêne. Un texte seul peut tout chevaucher.
     */
    @Transaction
    suspend fun save(period: PeriodEntity): PeriodEntity? {
        val other = all().clashing(period)
        if (other == null) upsert(period)
        return other
    }

    @Query("DELETE FROM periods WHERE id = :id")
    suspend fun delete(id: Long)

    // Briques de la transaction ci-dessus : ne pas les appeler directement.

    @Query("SELECT * FROM periods ORDER BY start, id")
    suspend fun all(): List<PeriodEntity>

    @Upsert
    suspend fun upsert(period: PeriodEntity)
}

/** La période notée qui partage un jour avec [period], si celle-ci a une note aussi. */
fun List<PeriodEntity>.clashing(period: PeriodEntity): PeriodEntity? =
    if (period.score == null) null else find { it.id != period.id && it.score != null && it.overlaps(period) }
