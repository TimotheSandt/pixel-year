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
     * notes de catégories. [morePhotos] : des photos la suivent dans la même transaction. Renvoie son identifiant.
     */
    @Transaction
    suspend fun save(period: PeriodEntity, scores: Map<Long, Int> = emptyMap(), morePhotos: Boolean = false): Long {
        val noted = period.score != null || scores.isNotEmpty() || !period.text.isNullOrBlank()
        // Ses photos ne suffisent que si elle existe déjà.
        require(noted || morePhotos || countPhotos(period.id) > 0) { "Période sans note ni texte" }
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

    /**
     * [save], et ajoute les copies [photos], dont la période n'est pas encore connue. À appeler par `PhotoStore`.
     * La copie a pu durer : une période supprimée entre-temps est recréée, une catégorie supprimée est oubliée.
     */
    @Transaction
    suspend fun saveWithPhotos(period: PeriodEntity, scores: Map<Long, Int>, photos: List<PeriodPhotoEntity>): Long {
        val categories = categoryIds().toSet()
        val current = if (find(period.id) == null) period.copy(id = 0) else period
        val id = save(current, scores.filterKeys { it in categories }, morePhotos = photos.isNotEmpty())
        insertPhotos(photos.map { it.copy(periodId = id) })
        return id
    }

    /** Retire une photo. Une période où il ne reste vraiment rien disparaît avec elle. */
    @Transaction
    suspend fun removePhoto(photo: PeriodPhotoEntity) {
        deletePhoto(photo.id)
        deleteIfEmpty(photo.periodId)
    }

    @Query("SELECT * FROM period_photos WHERE period_id = :id ORDER BY id")
    fun observePhotos(id: Long): Flow<List<PeriodPhotoEntity>>

    @Query("SELECT COUNT(*) FROM period_photos WHERE period_id = :id")
    suspend fun countPhotos(id: Long): Int

    /** Change seulement ses jours : notes, texte et étoile restent. */
    @Query("UPDATE periods SET start = :start, last_day = :end WHERE id = :id")
    suspend fun setDays(id: Long, start: LocalDate, end: LocalDate)

    @Query("UPDATE periods SET manually_memorable = :memorable WHERE id = :id")
    suspend fun setManuallyMemorable(id: Long, memorable: Boolean)

    @Query("SELECT * FROM periods WHERE id = :id")
    suspend fun find(id: Long): PeriodEntity?

    /** Laisse les fichiers de ses photos : passer par `PhotoStore.removePeriod`. */
    @Query("DELETE FROM periods WHERE id = :id")
    suspend fun delete(id: Long)

    // Briques de la transaction ci-dessus : ne pas les appeler directement.

    @Query("SELECT id FROM criteria")
    suspend fun categoryIds(): List<Long>

    @Insert
    suspend fun insert(period: PeriodEntity): Long

    @Update
    suspend fun update(period: PeriodEntity): Int

    @Query("DELETE FROM period_scores WHERE period_id = :id")
    suspend fun deleteScores(id: Long)

    @Insert
    suspend fun insertScores(scores: List<PeriodScoreEntity>)

    @Insert
    suspend fun insertPhotos(photos: List<PeriodPhotoEntity>)

    @Query("DELETE FROM period_photos WHERE id = :id")
    suspend fun deletePhoto(id: Long)

    @Query(
        """
        DELETE FROM periods WHERE id = :id AND score IS NULL AND TRIM(COALESCE(text, '')) = ''
        AND NOT EXISTS (SELECT 1 FROM period_scores WHERE period_id = :id)
        AND NOT EXISTS (SELECT 1 FROM period_photos WHERE period_id = :id)
        """,
    )
    suspend fun deleteIfEmpty(id: Long)
}
