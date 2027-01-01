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
    val tags: List<TagEntity> = emptyList(),
    val dayTags: List<DayTagEntity> = emptyList(),
    val periodTags: List<PeriodTagEntity> = emptyList(),
    val dayTagRefusals: List<DayTagRefusalEntity> = emptyList(),
    val periodTagRefusals: List<PeriodTagRefusalEntity> = emptyList(),
    val dayPlaces: List<DayPlaceEntity> = emptyList(),
    val momentPlaces: List<MomentPlaceEntity> = emptyList(),
    val placeNames: List<PlaceNameEntity> = emptyList(),
    val addresses: List<AddressEntity> = emptyList(),
    val reports: List<YearReportEntity> = emptyList(),
    val momentTags: List<MomentTagEntity> = emptyList(),
    val mediaTags: List<MediaTagEntity> = emptyList(),
    val momentTagRefusals: List<MomentTagRefusalEntity> = emptyList(),
    val mediaTagRefusals: List<MediaTagRefusalEntity> = emptyList(),
    /** Sans ce qu'ils lisaient ni ce qu'ils proposaient : voir [BackupFile]. */
    val tagRuns: List<TagRunEntity> = emptyList(),
) {
    /** Les fichiers de toutes les photos, journées et périodes. */
    val photoFiles: List<String> get() = photos.map { it.file } + periodPhotos.map { it.file }

    /** Ne garde que les photos acceptées par [keep]. Une période qui n'avait qu'elles disparaît : elle serait vide. */
    fun withPhotos(keep: (String) -> Boolean): JournalContent {
        val kept = copy(
            photos = photos.filter { keep(it.file) },
            periodPhotos = periodPhotos.filter { keep(it.file) },
            mediaTags = mediaTags.filter { keep(it.file) },
            mediaTagRefusals = mediaTagRefusals.filter { keep(it.file) },
        )
        val filled = kept.periodScores.map { it.periodId }.toSet() + kept.periodPhotos.map { it.periodId } + periodTags.map { it.periodId }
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
        allTags(), allDayTags(), allPeriodTags(), allDayTagRefusals(), allPeriodTagRefusals(),
        allDayPlaces(), allMomentPlaces(), allPlaceNames(), allAddresses(), allReports(),
        allMomentTags(), allMediaTags(), allMomentTagRefusals(), allMediaTagRefusals(), allTagRuns(),
    )

    /** Remplace tout, ou rien si une ligne est refusée. */
    @Transaction
    suspend fun replaceAll(content: JournalContent) {
        // Les enfants d'abord : un critère encore utilisé ne peut pas être supprimé.
        deletePeriods()
        deleteMomentScores()
        deleteMoments()
        deleteCriterionScores()
        // Emporte aussi les refus de note automatique, les photos et les tags posés.
        deleteDays()
        deleteTags()
        deleteDayTagRefusals()
        deleteMediaTagRefusals()
        deleteTagRuns()
        deleteMediaInfo()
        deleteMediaSearch()
        deleteMediaPlaces()
        deletePlaceNames()
        deleteAddresses()
        deleteReports()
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
        insertTags(content.tags)
        insertDayTags(content.dayTags)
        insertPeriodTags(content.periodTags)
        insertDayTagRefusals(content.dayTagRefusals)
        insertPeriodTagRefusals(content.periodTagRefusals)
        insertDayPlaces(content.dayPlaces)
        insertMomentPlaces(content.momentPlaces)
        insertPlaceNames(content.placeNames)
        insertAddresses(content.addresses)
        insertReports(content.reports)
        insertMomentTags(content.momentTags)
        insertMediaTags(content.mediaTags)
        insertMomentTagRefusals(content.momentTagRefusals)
        insertMediaTagRefusals(content.mediaTagRefusals)
        insertTagRuns(content.tagRuns)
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

    @Query("SELECT * FROM tags ORDER BY id")
    suspend fun allTags(): List<TagEntity>

    @Query("SELECT * FROM day_tags ORDER BY date, tag_id")
    suspend fun allDayTags(): List<DayTagEntity>

    @Query("SELECT * FROM period_tags ORDER BY period_id, tag_id")
    suspend fun allPeriodTags(): List<PeriodTagEntity>

    @Query("SELECT * FROM day_tag_refusals ORDER BY date, `key`, evidence")
    suspend fun allDayTagRefusals(): List<DayTagRefusalEntity>

    @Query("SELECT * FROM period_tag_refusals ORDER BY period_id, `key`, evidence")
    suspend fun allPeriodTagRefusals(): List<PeriodTagRefusalEntity>

    @Insert
    suspend fun insertTags(tags: List<TagEntity>)

    @Insert
    suspend fun insertDayTags(tags: List<DayTagEntity>)

    @Insert
    suspend fun insertPeriodTags(tags: List<PeriodTagEntity>)

    @Insert
    suspend fun insertDayTagRefusals(refusals: List<DayTagRefusalEntity>)

    @Insert
    suspend fun insertPeriodTagRefusals(refusals: List<PeriodTagRefusalEntity>)

    @Query("SELECT * FROM moment_tags ORDER BY moment_id, tag_id")
    suspend fun allMomentTags(): List<MomentTagEntity>

    @Query("SELECT * FROM media_tags ORDER BY file, tag_id")
    suspend fun allMediaTags(): List<MediaTagEntity>

    @Query("SELECT * FROM moment_tag_refusals ORDER BY moment_id, `key`, evidence")
    suspend fun allMomentTagRefusals(): List<MomentTagRefusalEntity>

    @Query("SELECT * FROM media_tag_refusals ORDER BY file, `key`, evidence")
    suspend fun allMediaTagRefusals(): List<MediaTagRefusalEntity>

    @Query("SELECT * FROM tag_runs ORDER BY id")
    suspend fun allTagRuns(): List<TagRunEntity>

    @Insert
    suspend fun insertMomentTags(tags: List<MomentTagEntity>)

    @Insert
    suspend fun insertMediaTags(tags: List<MediaTagEntity>)

    @Insert
    suspend fun insertMomentTagRefusals(refusals: List<MomentTagRefusalEntity>)

    @Insert
    suspend fun insertMediaTagRefusals(refusals: List<MediaTagRefusalEntity>)

    @Insert
    suspend fun insertTagRuns(runs: List<TagRunEntity>)

    @Query("DELETE FROM media_tag_refusals")
    suspend fun deleteMediaTagRefusals()

    /** Emporte aussi ce qu'un passage en cours avait lu et ce qu'il proposait. */
    @Query("DELETE FROM tag_runs")
    suspend fun deleteTagRuns()

    /** Emporte aussi les tags posés, où qu'ils soient. */
    @Query("DELETE FROM tags")
    suspend fun deleteTags()

    @Query("SELECT * FROM day_places ORDER BY date")
    suspend fun allDayPlaces(): List<DayPlaceEntity>

    @Query("SELECT * FROM moment_places ORDER BY moment_id")
    suspend fun allMomentPlaces(): List<MomentPlaceEntity>

    @Insert
    suspend fun insertDayPlaces(places: List<DayPlaceEntity>)

    @Insert
    suspend fun insertMomentPlaces(places: List<MomentPlaceEntity>)

    @Query("SELECT * FROM place_names ORDER BY id")
    suspend fun allPlaceNames(): List<PlaceNameEntity>

    @Query("SELECT * FROM addresses ORDER BY spot")
    suspend fun allAddresses(): List<AddressEntity>

    @Insert
    suspend fun insertPlaceNames(names: List<PlaceNameEntity>)

    @Insert
    suspend fun insertAddresses(addresses: List<AddressEntity>)

    @Query("SELECT * FROM year_reports ORDER BY year")
    suspend fun allReports(): List<YearReportEntity>

    @Insert
    suspend fun insertReports(reports: List<YearReportEntity>)

    @Query("DELETE FROM year_reports")
    suspend fun deleteReports()

    @Query("DELETE FROM place_names")
    suspend fun deletePlaceNames()

    @Query("DELETE FROM addresses")
    suspend fun deleteAddresses()

    @Query("DELETE FROM media_places")
    suspend fun deleteMediaPlaces()

    @Query("DELETE FROM media_search")
    suspend fun deleteMediaSearch()

    @Query("DELETE FROM media_info")
    suspend fun deleteMediaInfo()

    @Query("DELETE FROM day_tag_refusals")
    suspend fun deleteDayTagRefusals()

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
