package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

/** Tout le contenu de la base. */
data class JournalContent(
    val criteria: List<CriterionEntity>,
    val days: List<DayEntity>,
    val criterionScores: List<CriterionScoreEntity>,
    val moments: List<MomentEntity>,
    val momentScores: List<MomentScoreEntity>,
    val refusals: List<AutomaticRefusalEntity> = emptyList(),
    val periods: List<PeriodEntity> = emptyList(),
    val periodScores: List<PeriodScoreEntity> = emptyList(),
    val photos: List<PhotoEntity> = emptyList(),
    val periodPhotos: List<PeriodPhotoEntity> = emptyList(),
) {
    /** Les fichiers de toutes les photos, journées et périodes. */
    val photoFiles: List<String> get() = photos.map { it.file } + periodPhotos.map { it.file }

    /** Ne garde que les photos acceptées par [keep]. Une période qui n'avait qu'elles disparaît : elle serait vide. */
    fun withPhotos(keep: (String) -> Boolean): JournalContent {
        val kept = copy(photos = photos.filter { keep(it.file) }, periodPhotos = periodPhotos.filter { keep(it.file) })
        val filled = kept.periodScores.map { it.periodId }.toSet() + kept.periodPhotos.map { it.periodId }
        return kept.copy(periods = periods.filter { it.score != null || !it.text.isNullOrBlank() || it.id in filled })
    }
}

@Dao
interface BackupDao {
    @Transaction
    suspend fun readAll() = JournalContent(
        allCriteria(), allDays(), allCriterionScores(), allMoments(), allMomentScores(), allRefusals(),
        allPeriods(), allPeriodScores(),
        allPhotos(), allPeriodPhotos(),
    )

    /** Remplace tout, ou rien si une ligne est refusée. */
    @Transaction
    suspend fun replaceAll(content: JournalContent) {
        // Les enfants d'abord : un critère encore utilisé ne peut pas être supprimé.
        deletePeriods()
        deleteMomentScores()
        deleteMoments()
        deleteCriterionScores()
        // Emporte aussi les refus de note automatique et les photos.
        deleteDays()
        deleteCriteria()
        insertCriteria(content.criteria)
        insertDays(content.days)
        insertCriterionScores(content.criterionScores)
        insertMoments(content.moments)
        insertMomentScores(content.momentScores)
        insertRefusals(content.refusals)
        insertPeriods(content.periods)
        insertPeriodScores(content.periodScores)
        insertPhotos(content.photos)
        insertPeriodPhotos(content.periodPhotos)
    }

    @Query("SELECT COUNT(*) FROM days")
    suspend fun countDays(): Int

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("SELECT * FROM criteria ORDER BY position, id")
    suspend fun allCriteria(): List<CriterionEntity>

    @Query("SELECT * FROM days ORDER BY date")
    suspend fun allDays(): List<DayEntity>

    @Query("SELECT * FROM criterion_scores ORDER BY date, criterion_id")
    suspend fun allCriterionScores(): List<CriterionScoreEntity>

    @Query("SELECT * FROM moments ORDER BY date, time, id")
    suspend fun allMoments(): List<MomentEntity>

    @Query("SELECT * FROM moment_scores ORDER BY moment_id, criterion_id")
    suspend fun allMomentScores(): List<MomentScoreEntity>

    @Query("SELECT * FROM automatic_refusals ORDER BY date, criterion_id")
    suspend fun allRefusals(): List<AutomaticRefusalEntity>

    @Insert
    suspend fun insertRefusals(refusals: List<AutomaticRefusalEntity>)

    @Query("SELECT * FROM period_scores ORDER BY period_id, criterion_id")
    suspend fun allPeriodScores(): List<PeriodScoreEntity>

    @Insert
    suspend fun insertPeriodScores(scores: List<PeriodScoreEntity>)

    @Query("SELECT * FROM period_photos ORDER BY period_id, id")
    suspend fun allPeriodPhotos(): List<PeriodPhotoEntity>

    @Insert
    suspend fun insertPeriodPhotos(photos: List<PeriodPhotoEntity>)

    @Query("SELECT * FROM photos ORDER BY date, id")
    suspend fun allPhotos(): List<PhotoEntity>

    @Insert
    suspend fun insertPhotos(photos: List<PhotoEntity>)

    @Query("SELECT * FROM periods ORDER BY start, id")
    suspend fun allPeriods(): List<PeriodEntity>

    @Insert
    suspend fun insertPeriods(periods: List<PeriodEntity>)

    /** Emporte aussi leurs notes de critères et leurs photos. */
    @Query("DELETE FROM periods")
    suspend fun deletePeriods()

    @Query("DELETE FROM moment_scores")
    suspend fun deleteMomentScores()

    @Query("DELETE FROM moments")
    suspend fun deleteMoments()

    @Query("DELETE FROM criterion_scores")
    suspend fun deleteCriterionScores()

    @Query("DELETE FROM days")
    suspend fun deleteDays()

    @Query("DELETE FROM criteria")
    suspend fun deleteCriteria()

    @Insert
    suspend fun insertCriteria(criteria: List<CriterionEntity>)

    @Insert
    suspend fun insertDays(days: List<DayEntity>)

    @Insert
    suspend fun insertCriterionScores(scores: List<CriterionScoreEntity>)

    @Insert
    suspend fun insertMoments(moments: List<MomentEntity>)

    @Insert
    suspend fun insertMomentScores(scores: List<MomentScoreEntity>)
}
