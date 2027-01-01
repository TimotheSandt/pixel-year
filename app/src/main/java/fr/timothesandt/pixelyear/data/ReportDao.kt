package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReportDao {
    @Query("SELECT * FROM year_reports WHERE year = :year")
    fun observe(year: Int): Flow<YearReportEntity?>

    /** Remplace celui de la même année. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(report: YearReportEntity)

    @Query("DELETE FROM year_reports WHERE year = :year")
    suspend fun delete(year: Int)
}
