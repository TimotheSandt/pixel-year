package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.domain.PhotoRules
import fr.timothesandt.pixelyear.domain.PhotoSuggestions
import fr.timothesandt.pixelyear.photo.PhotoAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Les photos d'une journée, et celles qu'on peut lui ajouter. */
class PhotoViewModel(val date: LocalDate, private val app: PixelYearApplication) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val photos: StateFlow<List<PhotoEntity>?> =
        app.database.photoDao().observe(date).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    var access by mutableStateOf(PhotoAccess.DENIED)
        private set

    /** Nul pendant la recherche. */
    var suggestions by mutableStateOf<PhotoSuggestions?>(null)
        private set

    /** Adresses cochées, dans l'ordre où elles l'ont été. */
    var chosen by mutableStateOf<List<String>>(emptyList())
        private set

    var adding by mutableStateOf(false)
        private set

    /** Photos qui n'ont pas pu être copiées la dernière fois. */
    var failed by mutableIntStateOf(0)
        private set

    /** Relit l'accès et cherche les photos à proposer. */
    fun refresh() {
        access = app.photoLibrary.access()
        if (access == PhotoAccess.DENIED) {
            suggestions = null
            return
        }
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val found = try {
                app.photoLibrary.between(
                    date.atStartOfDay(zone).toInstant(),
                    PhotoRules.lastDay(date).plusDays(1).atStartOfDay(zone).toInstant(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Accès retiré pendant la recherche.
                emptyList()
            }
            suggestions = PhotoRules.suggest(found, date, zone)
            // Une photo qui n'est plus visible ne doit pas rester cochée en secret.
            val visible = found.map { it.address }.toSet()
            chosen = chosen.filter { it in visible }
        }
    }

    fun toggle(address: String) {
        chosen = if (address in chosen) chosen - address else chosen + address
    }

    fun add(addresses: List<String>, onAdded: () -> Unit) {
        if (addresses.isEmpty() || adding) return
        adding = true
        viewModelScope.launch {
            failed = app.photos.add(date, addresses)
            adding = false
            chosen = emptyList()
            if (failed == 0) onAdded()
        }
    }

    fun remove(photo: PhotoEntity, onRemoved: () -> Unit) {
        viewModelScope.launch {
            app.photos.remove(photo)
            onRemoved()
        }
    }

    suspend fun load(photo: PhotoEntity, side: Int): Bitmap? = app.photos.load(photo, side)

    suspend fun thumbnail(address: String, side: Int): Bitmap? = app.photoLibrary.thumbnail(address, side)
}

@Composable
fun photoViewModel(date: LocalDate): PhotoViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(key = "photos-$date", factory = viewModelFactory { initializer { PhotoViewModel(date, app) } })
}
