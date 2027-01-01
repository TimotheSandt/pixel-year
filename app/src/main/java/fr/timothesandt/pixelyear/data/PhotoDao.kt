package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Ne connaît que les noms : les fichiers sont gérés par `photo/PhotoStore`, à appeler à la place. */
@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE date = :date ORDER BY id")
    fun observe(date: LocalDate): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos ORDER BY date, id")
    fun observeAll(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE moment_id = :moment ORDER BY id")
    fun observeMoment(moment: Long): Flow<List<PhotoEntity>>

    /** Les range dans [moment], ou seulement dans leur journée s'il est nul. Jamais dans le moment d'une autre journée. */
    @Query("UPDATE photos SET moment_id = :moment WHERE id IN (:ids) AND (:moment IS NULL OR date = (SELECT date FROM moments WHERE id = :moment))")
    suspend fun putIn(ids: List<Long>, moment: Long?)

    @Query("SELECT EXISTS (SELECT 1 FROM moments WHERE id = :moment AND date = :date)")
    suspend fun isMomentOf(date: LocalDate, moment: Long): Boolean

    /** Celles des journées de [from] à [to] inclus. */
    @Query("SELECT * FROM photos WHERE date BETWEEN :from AND :to ORDER BY date, id")
    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<PhotoEntity>>

    /** Photos et vidéos des journées et des périodes. */
    @Query("SELECT (SELECT COUNT(*) FROM photos) + (SELECT COUNT(*) FROM period_photos)")
    suspend fun count(): Int

    /** Tous les fichiers à garder, journées et périodes. Tout autre fichier est un reste à effacer. */
    @Query("SELECT file FROM photos UNION ALL SELECT file FROM period_photos")
    suspend fun files(): List<String>

    @Query("SELECT * FROM photos ORDER BY date, id")
    suspend fun all(): List<PhotoEntity>

    /** Une journée peut n'avoir que des photos : elle existe alors sans note. */
    @Transaction
    suspend fun add(photos: List<PhotoEntity>) {
        photos.map { it.date }.distinct().forEach { insertDayIfMissing(DayEntity(it)) }
        photos.forEach { insert(it) }
    }

    suspend fun add(photo: PhotoEntity) = add(listOf(photo))

    /** Une journée qui n'avait que ces photos disparaît avec elles. Toutes, ou aucune. */
    @Transaction
    suspend fun remove(photos: List<PhotoEntity>) {
        photos.forEach { delete(it.id) }
        photos.map { it.date }.distinct().forEach { deleteIfEmpty(it) }
    }

    suspend fun remove(photo: PhotoEntity) = remove(listOf(photo))

    /** La journée n'a-t-elle que des photos ? */
    @Query("SELECT EXISTS (SELECT 1 FROM days WHERE $ONLY_PHOTOS)")
    suspend fun hasOnlyPhotos(date: LocalDate): Boolean

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Insert
    suspend fun insert(photo: PhotoEntity)

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(DELETE_EMPTY_DAY)
    suspend fun deleteIfEmpty(date: LocalDate)
}

/** Rien d'autre que, peut-être, des photos. */
private const val ONLY_PHOTOS = """
    date = :date AND global_score IS NULL AND reason IS NULL AND manually_memorable = 0
    AND NOT EXISTS (SELECT 1 FROM criterion_scores WHERE date = :date)
    AND NOT EXISTS (SELECT 1 FROM moments WHERE date = :date)
    AND NOT EXISTS (SELECT 1 FROM automatic_refusals WHERE date = :date)
    AND NOT EXISTS (SELECT 1 FROM day_tags WHERE date = :date)
    AND NOT EXISTS (SELECT 1 FROM day_places WHERE date = :date AND source = 'MANUAL')
"""

/** Une journée où il ne reste vraiment rien. */
internal const val DELETE_EMPTY_DAY =
    "DELETE FROM days WHERE $ONLY_PHOTOS AND NOT EXISTS (SELECT 1 FROM photos WHERE date = :date)"
