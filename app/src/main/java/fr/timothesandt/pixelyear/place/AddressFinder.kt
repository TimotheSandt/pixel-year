package fr.timothesandt.pixelyear.place

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/** Trouve l'adresse d'un point. Remplacé dans les tests. */
interface AddressFinder {
    fun isAvailable(): Boolean

    /** Nul si rien n'est trouvé ou si le service ne répond pas. */
    suspend fun find(place: Place): String?
}

/**
 * Le service d'adresses du téléphone. L'app n'a pas accès à Internet, mais lui si : il envoie les coordonnées à son
 * fournisseur. Ne l'appeler que par [Places.findAddress], qui vérifie que la personne l'a permis.
 */
class PhoneAddressFinder(private val context: Context) : AddressFinder {
    override fun isAvailable(): Boolean = Geocoder.isPresent()

    override suspend fun find(place: Place): String? = try {
        val geocoder = Geocoder(context, Locale.FRENCH)
        val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { waiting ->
                geocoder.getFromLocation(
                    place.latitude, place.longitude, 1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) = waiting.resume(addresses)
                        override fun onError(errorMessage: String?) = waiting.resume(emptyList())
                    },
                )
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(place.latitude, place.longitude, 1).orEmpty()
            }
        }
        found.firstOrNull()?.getAddressLine(0)?.trim()?.take(PlaceRules.LONGEST_ADDRESS)?.takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Pas de réseau, service absent ou surchargé.
        null
    }
}
