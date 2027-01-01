package fr.timothesandt.pixelyear.ui.photo

import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.photo.CopyFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Une photo ou une vidéo à l'écran : [stored] si l'app en a sa copie, sinon [key] est son adresse dans le téléphone.
 */
data class ShownPhoto(val key: String, val isVideo: Boolean, val stored: StoredPhoto? = null) {
    constructor(stored: StoredPhoto) : this(stored.file, stored.duration != null, stored)
}

/** Ce à quoi appartiennent des photos : une journée, une période, ou une période pas encore enregistrée. */
interface PhotoSource {
    val first: LocalDate
    val last: LocalDate
    val isPeriod: Boolean
    val photos: Flow<List<ShownPhoto>>

    /** Ajoute les photos et vidéos à ces [addresses]. Renvoie celles qui n'ont pas pu l'être. */
    suspend fun add(addresses: List<String>): Map<String, CopyFailure>
    suspend fun remove(photos: List<ShownPhoto>)

    /** La journée ou la période disparaîtrait-elle en perdant toutes ses photos ? */
    suspend fun hasOnlyPhotos(): Boolean
}

class DayPhotoSource(private val app: PixelYearApplication, date: LocalDate) : PhotoSource {
    override val first = date
    override val last = date
    override val isPeriod = false
    override val photos = app.database.photoDao().observe(date).map { all -> all.map { photo: PhotoEntity -> ShownPhoto(photo) } }
    override suspend fun add(addresses: List<String>) = app.photos.add(first, addresses)
    override suspend fun remove(photos: List<ShownPhoto>) = app.photos.remove(photos.mapNotNull { it.stored })
    override suspend fun hasOnlyPhotos() = app.database.photoDao().hasOnlyPhotos(first)
}

/** [first] et [last] ne servent qu'à proposer des photos. */
class PeriodPhotoSource(
    private val app: PixelYearApplication,
    private val id: Long,
    override val first: LocalDate,
    override val last: LocalDate,
) : PhotoSource {
    override val isPeriod = true
    override val photos = app.database.periodDao().observePhotos(id).map { all -> all.map { photo: PeriodPhotoEntity -> ShownPhoto(photo) } }
    override suspend fun add(addresses: List<String>) = app.photos.add(id, addresses)
    override suspend fun remove(photos: List<ShownPhoto>) = app.photos.remove(photos.mapNotNull { it.stored })
    override suspend fun hasOnlyPhotos() =
        app.database.periodDao().all().find { it.period.id == id }?.copy(photos = emptyList())?.hasContent == false
}
