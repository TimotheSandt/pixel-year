package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Une copie faite avant que l'app garde les informations de l'original, et les jours où la chercher. */
data class IncompleteMedia(
    val file: String,
    @ColumnInfo(name = "duration_ms") val duration: Long?,
    @ColumnInfo(name = "from_day") val first: LocalDate,
    @ColumnInfo(name = "to_day") val last: LocalDate,
    /** Nul si on ne l'a pas encore cherchée. */
    val state: SearchState?,
    val candidates: String?,
    val reason: SearchReason? = null,
)

/** À appeler par `PhotoCompleter`. */
@Dao
interface MediaSearchDao {
    @Query(
        """
        SELECT found.*, state, candidates, reason FROM (
            SELECT file, duration_ms, date AS from_day, date AS to_day FROM photos WHERE to_complete = 1
            UNION ALL
            SELECT file, duration_ms, start AS from_day, last_day AS to_day FROM period_photos
            JOIN periods ON periods.id = period_id WHERE to_complete = 1
        ) AS found LEFT JOIN media_search ON media_search.file = found.file ORDER BY from_day DESC, found.file
        """,
    )
    fun observe(): Flow<List<IncompleteMedia>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(search: MediaSearchEntity)

    /** Les informations sont là : plus rien à chercher pour [file]. */
    @Query("UPDATE photos SET to_complete = 0 WHERE file = :file")
    suspend fun completeDay(file: String)

    @Query("UPDATE period_photos SET to_complete = 0 WHERE file = :file")
    suspend fun completePeriod(file: String)

    @Query("DELETE FROM media_search WHERE file = :file")
    suspend fun forget(file: String)

    /** Reprend celles qu'on n'a pas trouvées, sauf si c'est la personne qui a écarté les ressemblantes. */
    @Query("DELETE FROM media_search WHERE state = 'NOT_FOUND' AND COALESCE(reason, '') != 'REJECTED'")
    suspend fun retryNotFound()

    @Query("UPDATE media_search SET state = 'IGNORED' WHERE file = :file")
    suspend fun ignore(file: String)

    @Query("SELECT * FROM media_search WHERE file = :file")
    suspend fun find(file: String): MediaSearchEntity?

    /** Revient sur [completeDay] et [completePeriod]. */
    @Query("UPDATE photos SET to_complete = 1 WHERE file = :file")
    suspend fun reopenDay(file: String): Int

    @Query("UPDATE period_photos SET to_complete = 1 WHERE file = :file")
    suspend fun reopenPeriod(file: String): Int

    /** La copie change de fichier : la photo garde sa place et son ordre. */
    @Query("UPDATE photos SET file = :to WHERE file = :from")
    suspend fun renameDay(from: String, to: String)

    @Query("UPDATE period_photos SET file = :to WHERE file = :from")
    suspend fun renamePeriod(from: String, to: String)

    @Query("UPDATE media_search SET state = 'IGNORED' WHERE state = 'NOT_FOUND'")
    suspend fun ignoreNotFound()

    @Query("DELETE FROM media_search WHERE file NOT IN (SELECT file FROM photos UNION ALL SELECT file FROM period_photos)")
    suspend fun deleteOrphans()
}
