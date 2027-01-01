package fr.timothesandt.pixelyear.place

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Duration
import kotlin.coroutines.resume

/** Où est le téléphone, mesuré une fois. [accuracy] en mètres. */
data class Fix(val place: Place, val accuracy: Double?)

/** Remplacé dans les tests. */
interface Locator {
    /** La personne laisse-t-elle l'app lire sa position, même approximative ? */
    fun isAllowed(): Boolean

    /** Une seule mesure, ou nul si le téléphone ne répond pas. */
    suspend fun current(): Fix?
}

/** La position d'après Android seul, sans les services de Google. Uniquement quand l'app est utilisée. */
class SystemLocator(private val context: Context) : Locator {
    // Pas avant d'en avoir besoin : l'application n'est pas encore prête quand cet objet est créé.
    private val manager by lazy { context.getSystemService(LocationManager::class.java) }

    override fun isAllowed(): Boolean = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // Vérifiée par isAllowed, et un refus entre-temps est rattrapé.
    override suspend fun current(): Fix? = try {
        val providers = ORDER.filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        // Une mesure toute récente, d'une autre app par exemple, évite d'en demander une.
        providers.mapNotNull(manager::getLastKnownLocation).filter { age(it) <= RECENT }.minByOrNull { it.accuracy }?.toFix()
            ?: first(providers)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Toutes à la fois, et la première qui répond : chacune peut se taire 30 secondes, à l'intérieur par exemple. */
    private suspend fun first(providers: List<String>): Fix? = coroutineScope {
        val answers = Channel<Fix?>(providers.size)
        val measures = providers.map { launch { answers.send(measure(it)) } }
        var found: Fix? = null
        for (i in providers.indices) {
            found = answers.receive()
            if (found != null) break
        }
        measures.forEach { it.cancel() }
        found
    }

    @SuppressLint("MissingPermission")
    private suspend fun measure(provider: String): Fix? = suspendCancellableCoroutine { waiting ->
        val signal = CancellationSignal()
        waiting.invokeOnCancellation { signal.cancel() }
        LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { found ->
            if (waiting.isActive) waiting.resume(found?.toFix())
        }
    }

    private fun age(location: Location): Duration =
        Duration.ofNanos(android.os.SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos)

    private fun Location.toFix(): Fix? =
        Place.of(latitude, longitude, if (hasAltitude()) altitude else null)?.let { Fix(it, if (hasAccuracy()) accuracy.toDouble() else null) }

    companion object {
        /** Demandées ensemble : Android laisse alors choisir une position approximative. */
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        private val RECENT = Duration.ofMinutes(5)
        private val ORDER = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        )
    }
}
