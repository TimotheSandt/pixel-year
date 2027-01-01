package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import fr.timothesandt.pixelyear.domain.MediaInfo
import org.json.JSONException
import org.json.JSONObject

/** Écrit et effacé par `PhotoStore`, avec les photos. */
@Dao
interface MediaInfoDao {
    @Query("SELECT fields FROM media_info WHERE file = :file")
    suspend fun fieldsOf(file: String): String?

    suspend fun find(file: String): MediaInfo? = fieldsOf(file)?.let(::decodeInfo)

    suspend fun save(file: String, info: MediaInfo) {
        put(MediaInfoEntity(file, info.encode()))
        info.place?.let { putPlace(MediaPlaceEntity(file, it.latitude, it.longitude)) }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPlace(place: MediaPlaceEntity)

    /** Photos et vidéos dont on n'a pas rangé le lieu, parce qu'elles n'en ont pas ou datent d'avant. */
    @Query("SELECT file FROM (SELECT file FROM photos UNION ALL SELECT file FROM period_photos) WHERE file NOT IN (SELECT file FROM media_places)")
    suspend fun withoutPlace(): List<String>

    @Query("DELETE FROM media_places WHERE file NOT IN (SELECT file FROM photos UNION ALL SELECT file FROM period_photos)")
    suspend fun deleteOrphanPlaces()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(info: MediaInfoEntity)

    @Query("DELETE FROM media_info WHERE file = :file")
    suspend fun delete(file: String)

    @Query("DELETE FROM media_places WHERE file = :file")
    suspend fun deletePlace(file: String)

    /** Celles des photos retirées : elles n'ont plus de raison d'être. */
    @Query("DELETE FROM media_info WHERE file NOT IN (SELECT file FROM photos UNION ALL SELECT file FROM period_photos)")
    suspend fun deleteOrphans()
}

fun MediaInfo.encode(): String = JSONObject(fields).toString()

/** Nul si ce n'est pas un objet JSON. Ce qui n'est pas du texte est ignoré. */
fun decodeInfo(text: String): MediaInfo? = try {
    JSONObject(text).let { json -> MediaInfo.of(json.keys().asSequence().associateWith { json.opt(it) as? String }) }
} catch (_: JSONException) {
    null
}
