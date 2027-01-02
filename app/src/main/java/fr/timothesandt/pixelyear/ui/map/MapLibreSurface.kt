package fr.timothesandt.pixelyear.ui.map

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.DisplayMetrics
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.place.Region
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView as NativeMapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.io.IOException
import kotlin.math.roundToInt

/** Refuse toute demande avant la moindre connexion. */
internal val NO_NETWORK: OkHttpClient by lazy { OkHttpClient.Builder().addInterceptor { throw IOException("La carte n'utilise pas Internet") }.build() }

/** Les textes de la carte suivent ceux du téléphone, jusque-là : au-delà ils se cacheraient les uns les autres. */
internal const val MOST_TEXT = 1.6

/** La vraie carte, dessinée par MapLibre à partir de fichiers du téléphone. */
object MapLibreSurface : MapSurface {
    @Composable
    override fun Show(camera: MapCamera, picture: MapPicture, towns: List<Town>, regions: List<Region>, touch: MapTouch, modifier: Modifier) {
        val context = LocalContext.current
        val dark = isSystemInDarkTheme()
        val view = remember { create(context, camera.view, seaColor(dark)) }
        FollowLifecycle(view)
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var style by remember { mutableStateOf<Style?>(null) }
        // Tant qu'un déplacement demandé n'est pas parti, la position de la vue est encore l'ancienne.
        val followed = remember { intArrayOf(camera.moves) }
        val told by rememberUpdatedState(touch)
        val shown by rememberUpdatedState(picture)
        val pixelsPerDp = LocalDensity.current.density
        val brush = remember { PaintBrush(pixelsPerDp) }
        // Au-delà, les noms se cacheraient les uns les autres.
        val textScale = LocalDensity.current.fontScale.toDouble().coerceIn(1.0, MOST_TEXT)
        DisposableEffect(view) {
            var gone = false
            view.getMapAsync { ready ->
                if (gone) return@getMapAsync
                ready.addOnCameraMoveStartedListener { camera.moving = true }
                ready.addOnCameraMoveListener { brush.onMove(ready) }
                ready.addOnCameraIdleListener {
                    brush.onRest(ready)
                    camera.moving = false
                    if (followed[0] == camera.moves) ready.cameraPosition.toView()?.let(camera::onMoved)
                }
                ready.addOnMapClickListener { at ->
                    val point = ready.projection.toScreenLocation(at)
                    val quote = ready.queryRenderedFeatures(point, QUOTES).firstOrNull()?.getStringProperty(KEY)
                    if (quote != null) told.onQuote(quote) else told.onSpot(brush.touched(ready, shown.spots, point))
                    true
                }
                ready.addOnMapLongClickListener { at ->
                    at.wrap().let { told.onHold(Place(it.latitude, it.longitude)) }
                    true
                }
                map = ready
            }
            onDispose {
                gone = true
                camera.moving = false
            }
        }
        val online = OnlineTiles.state()
        LaunchedEffect(map, dark, regions, textScale, online) {
            style = null
            val ready = map ?: return@LaunchedEffect
            OnlineTiles.connect(ready, (context.applicationContext as PixelYearApplication).onlineMap, online)
            ready.setStyle(Style.Builder().fromJson(online.dress(mapStyle(dark, online.regions(regions), textScale), dark, textScale))) { style = it }
        }
        val drawn = remember(style) { mutableSetOf<String>() }
        LaunchedEffect(style, picture) {
            val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
            ready.source(SPOTS)?.setGeoJson(picture.toFeatures())
            val images = picture.quotes.flatMap { listOf(it.label, it.pointer) }
            images.forEach { if (ready.getImage(it.icon) == null) ready.addImage(it.icon, it.image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).apply { density = (pixelsPerDp * DisplayMetrics.DENSITY_DEFAULT).roundToInt() }) }
            ready.source(QUOTES)?.setGeoJson(picture.quotes.toQuoteFeatures())
            // Chaque zoom redessine ses pointes : sans cela, celles d'avant s'accumuleraient jusqu'à la fermeture de la carte.
            val wanted = images.map { it.icon }.toSet()
            (drawn - wanted).forEach(ready::removeImage)
            drawn.clear()
            drawn += wanted
        }
        // Peindre prend du temps : hors du fil de l'interface, et seulement la dernière demande.
        LaunchedEffect(map, style, picture.spots) { brush.paintAll(map ?: return@LaunchedEffect, style ?: return@LaunchedEffect, picture.spots) }
        LaunchedEffect(style, towns) { style?.source(TOWNS)?.setGeoJson(towns.toTownFeatures()) }
        LaunchedEffect(map, camera.moves) {
            val ready = map
            // La première position est déjà dans les options de la vue.
            if (ready != null && followed[0] != camera.moves) {
                followed[0] = camera.moves
                ready.animateCamera(CameraUpdateFactory.newLatLngZoom(camera.view.center.toLatLng(), camera.view.zoom), MOVE)
            }
        }
        AndroidView({ view }, modifier)
    }

    private fun create(context: Context, start: MapView, sea: Int): NativeMapView {
        MapLibre.getInstance(context)
        // Sans ceci, la bibliothèque demande l'état du réseau, que l'app n'a pas le droit de lire, et s'arrête net.
        MapLibre.setConnected(false)
        // Et si un style nommait un jour une adresse, elle ne partirait pas. Seul `OnlineTiles` ouvre ensuite, avec l'accord de la personne.
        HttpRequestUtil.setOkHttpClient(NO_NETWORK)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(start.center.toLatLng()).zoom(start.zoom).build())
            // Une vue comme les autres, qui suit les transitions et passe bien sous les panneaux.
            .textureMode(true)
            // En attendant le fond : sinon un écran beige, même en sombre.
            .foregroundLoadColor(sea)
            .logoEnabled(false)
            // Ses liens vers Internet sont remplacés par les mentions de l'écran.
            .attributionEnabled(false)
            .compassEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .maxZoomPreference(MOST_ZOOM)
        return NativeMapView(context, options).apply {
            onCreate(null)
            // Illisible au lecteur d'écran : la liste dit la même chose.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // La sienne est en anglais.
            contentDescription = null
        }
    }

    /** Fait vivre la vue avec l'écran, et la détruit avec lui. Sans cela, elle garderait sa mémoire et ses fils. */
    @Composable
    private fun FollowLifecycle(view: NativeMapView) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(view, lifecycle) {
            var (started, resumed) = false to false
            fun pause() {
                if (resumed) view.onPause()
                resumed = false
            }
            fun stop() {
                pause()
                if (started) view.onStop()
                started = false
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> if (!started) {
                        view.onStart()
                        started = true
                    }
                    Lifecycle.Event.ON_RESUME -> if (!resumed) {
                        view.onResume()
                        resumed = true
                    }
                    Lifecycle.Event.ON_PAUSE -> pause()
                    Lifecycle.Event.ON_STOP -> stop()
                    else -> Unit
                }
            }
            val memory = object : ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("Remplacé par onTrimMemory", ReplaceWith("onTrimMemory(level)"))
                override fun onLowMemory() = view.onLowMemory()
                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) view.onLowMemory()
                }
            }
            lifecycle.addObserver(observer)
            view.context.registerComponentCallbacks(memory)
            onDispose {
                lifecycle.removeObserver(observer)
                view.context.unregisterComponentCallbacks(memory)
                stop()
                view.onDestroy()
            }
        }
    }

    private fun Style.source(id: String): GeoJsonSource? = if (isFullyLoaded) getSourceAs(id) else null
    private fun Place.toLatLng() = LatLng(latitude, longitude)
    internal fun CameraPosition.toView(): MapView? = target?.wrap()?.let { MapView(Place(it.latitude, it.longitude), zoom) }

    private fun MapPicture.toFeatures() = FeatureCollection.fromFeatures(
        spots.map { spot ->
            val properties = JsonObject().apply {
                addProperty("days", spot.days)
                addProperty("usual", spot.usual)
                if (spot.name.isNotEmpty() && spot.side != null) {
                    addProperty("name", spot.name)
                    addProperty("side", spot.side.name)
                }
                if (spot.open) addProperty("open", true)
            }
            Feature.fromGeometry(spot.place.toPoint(), properties)
        } + listOfNotNull(held?.let { place -> Feature.fromGeometry(place.toPoint(), JsonObject().apply { addProperty("held", true) }) }),
    )

    /** La même image pour les mêmes mots : elle ne clignote pas quand la carte bouge. */
    private val MapImage.icon: String get() = "quote/${System.identityHashCode(image)}"

    private fun List<MapQuote>.toQuoteFeatures() = FeatureCollection.fromFeatures(
        flatMap { quote ->
            listOf(POINTERS to quote.pointer, QUOTES to quote.label).map { (layer, drawn) ->
                val properties = JsonObject().apply {
                    addProperty(KEY, quote.key)
                    addProperty("layer", layer)
                    addProperty("icon", drawn.icon)
                    add("offset", JsonArray().apply {
                        add(drawn.right)
                        add(drawn.down)
                    })
                }
                Feature.fromGeometry(quote.place.toPoint(), properties)
            }
        },
    )

    private fun Place.toPoint(): Point = Point.fromLngLat(longitude, latitude)

    private fun List<Town>.toTownFeatures() = FeatureCollection.fromFeatures(
        map { town ->
            val properties = JsonObject().apply {
                addProperty("name", town.name)
                addProperty("people", town.people)
            }
            Feature.fromGeometry(Point.fromLngLat(town.place.longitude, town.place.latitude), properties)
        },
    )

    private const val KEY = "key"
    private const val MOVE = 500
    private const val MOST_ZOOM = 18.0
}
