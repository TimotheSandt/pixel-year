package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReportDao {
    @Query("SELECT * FROM recaps WHERE scope = :scope")
    fun observe(scope: String): Flow<RecapEntity?>

    /** Remplace celui de la même portée. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(report: RecapEntity)

    @Query("DELETE FROM recaps WHERE scope = :scope")
    suspend fun delete(scope: String)
}
