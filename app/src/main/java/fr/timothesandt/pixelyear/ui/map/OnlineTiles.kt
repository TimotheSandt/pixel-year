package fr.timothesandt.pixelyear.ui.map

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.online.MapCache
import fr.timothesandt.pixelyear.online.OnlineMap
import fr.timothesandt.pixelyear.online.OnlineMapState
import java.io.File
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager

/** Ce que MapLibre a le droit de faire d'Internet. Sans accord, rien : ni client, ni réseau. */
internal object OnlineTiles {
    /** À l'ouverture d'une carte, une panne passée est oubliée : un essai, pas plus. */
    @Composable
    fun state(): OnlineMapState {
        val online = (LocalContext.current.applicationContext as PixelYearApplication).onlineMap
        LaunchedEffect(online) {
            online.finishErasing()
            online.retry()
        }
        val state by online.state.collectAsStateWithLifecycle()
        return state
    }

    /** À appeler avant de donner un style à [map]. */
    fun connect(map: MapLibreMap, online: OnlineMap, state: OnlineMapState) {
        // Ses journaux nomment les zones regardées.
        HttpRequestUtil.setLogEnabled(false)
        HttpRequestUtil.setOkHttpClient(if (state.isLive) online.gate.client else NO_NETWORK)
        if (state.isLive) OfflineManager.getInstance(MapLibre.getApplicationContext()).setMaximumAmbientCacheSize(CACHE_LIMIT, null)
        // Aucune lecture en avance : seulement ce qui est à l'écran.
        map.prefetchZoomDelta = if (state.isLive) 0 else PREFETCH
        MapLibre.setConnected(state.isLive)
    }

    /** Celui de MapLibre. */
    private const val PREFETCH = 4

    /** En octets. Dit à l’écran (`online_map_cache`). */
    const val CACHE_LIMIT = 30_000_000L
}

/** Le fichier où MapLibre garde les carrés reçus. Il montre les zones regardées. */
internal class TileCache(private val context: Context) : MapCache {
    private fun files() = context.filesDir.listFiles { file: File -> file.name.startsWith(NAME) }.orEmpty()

    override fun size(): Long = files().sumOf { it.length() }

    override fun erase(onDone: (Boolean) -> Unit) {
        if (files().isEmpty()) return onDone(true)
        MapLibre.getInstance(context)
        MapLibre.setConnected(false)
        HttpRequestUtil.setOkHttpClient(NO_NETWORK)
        // Le fichier est refait à neuf : vider seulement laisserait des restes dedans.
        OfflineManager.getInstance(context).resetDatabase(
            object : OfflineManager.FileSourceCallback {
                override fun onSuccess() = onDone(true)
                override fun onError(message: String) = onDone(false)
            },
        )
    }

    private companion object {
        const val NAME = "mbgl-offline.db"
    }
}
