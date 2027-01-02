package fr.timothesandt.pixelyear.online

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Pourquoi la carte en ligne s'est arrêtée. */
enum class MapFailure { NO_NETWORK, TOO_MANY, DOWN, UNREADABLE }

/** [failure] nul : refusé par l'app elle-même, avant toute connexion. */
class MapGateException(val failure: MapFailure?) : IOException(if (failure == null) "La carte n'a pas le droit de demander cela" else "Carte en ligne arrêtée : $failure")

/**
 * La porte de la carte vers Internet, la seule après celle du rapport. Elle ne laisse passer que les adresses de
 * [MapService], en HTTPS, et seulement ce que [mayPass] permet à cet instant. Tout le reste est refusé avant la connexion,
 * même si un style ou une réponse nommait une autre adresse. [onFailure] : un service a échoué, il ne faut plus rien lui demander.
 */
class MapGate(private val mayPass: (MapService) -> Boolean, private val onFailure: (MapService, MapFailure) -> Unit) {
    /** Répond à la place d'Internet dans les tests. Après le contrôle : ce qui lui parvient serait parti. */
    @Volatile
    internal var answer: Interceptor? = null

    /** Remplacée dans les tests. */
    @Volatile
    internal var clock: () -> Long = System::nanoTime

    /** Donné à MapLibre, et à personne d'autre. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(::guard)
        .addInterceptor { chain -> answer?.intercept(chain) ?: chain.proceed(chain.request()) }
        // Une redirection mènerait ailleurs, sans repasser par le contrôle.
        .followRedirects(false)
        .followSslRedirects(false)
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = AT_ONCE })
        .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun guard(chain: Interceptor.Chain): Response {
        val asked = chain.request()
        val url = asked.url
        val service = MapService.entries.find { it.host == url.host }?.takeIf(mayPass) ?: throw MapGateException(null)
        if (!url.isHttps || url.port != 443 || asked.method != "GET" || !service.allows(url.encodedPath, url.query != null)) {
            // Le service a changé ses adresses : la personne doit le voir, pas chercher pourquoi la carte est vide.
            onFailure(service, MapFailure.DOWN)
            throw MapGateException(null)
        }
        // Une demande neuve : MapLibre annonce la version d'Android et le processeur.
        val request = Request.Builder().url(url).header("User-Agent", AGENT)
            .apply { KEPT.forEach { name -> asked.header(name)?.let { header(name, it) } } }.build()
        val start = clock()
        val reply = try {
            chain.proceed(request).use { bounded(it) }
        } catch (e: IOException) {
            val failure = (e as? MapGateException)?.failure ?: MapFailure.NO_NETWORK
            // Après un délai dépassé, OkHttp annule lui-même la demande : ce n'est pas la carte qui y a renoncé.
            // Son minuteur part un peu avant le nôtre, d'où la petite marge.
            val limit = chain.call().timeout().timeoutNanos()
            val isExpired = limit > 0 && clock() - start >= limit - minOf(limit / 10, TimeUnit.SECONDS.toNanos(1))
            if (isExpired || !chain.call().isCanceled()) onFailure(service, failure)
            // Toujours cette erreur : MapLibre réessaierait sans fin après celle d'un réseau absent.
            throw MapGateException(failure)
        }
        return reply
    }

    /** La réponse lue en entier, ou un échec si elle ne convient pas. */
    private fun bounded(reply: Response): Response {
        val isTile = reply.request.url.encodedPath.let { it.endsWith(".pbf") || it.endsWith(".jpg") }
        when (reply.code) {
            in 200..299, 304 -> Unit
            // Un carré qui n'existe pas, en pleine mer par exemple.
            404 -> if (!isTile) throw MapGateException(MapFailure.DOWN)
            429 -> throw MapGateException(MapFailure.TOO_MANY)
            else -> throw MapGateException(MapFailure.DOWN)
        }
        val body = reply.body ?: throw MapGateException(MapFailure.UNREADABLE)
        if (body.source().request(LARGEST + 1)) throw MapGateException(MapFailure.UNREADABLE)
        return reply.newBuilder().body(body.source().readByteArray().toResponseBody(body.contentType())).build()
    }

    /** Une seule demande, sans nouvel essai. */
    @Throws(MapGateException::class)
    suspend fun get(address: String): String = suspendCancellableCoroutine { waiting ->
        val call = client.newCall(Request.Builder().url(address).build())
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e as? MapGateException ?: MapGateException(MapFailure.NO_NETWORK))
                override fun onResponse(call: Call, response: Response) = waiting.resume(response.use { it.body?.string().orEmpty() })
            },
        )
    }

    /** Coupe ce qui est en route, et ferme les connexions : sinon elles se fermeraient d'elles-mêmes, 30 secondes plus tard. */
    fun cancelAll() {
        client.dispatcher.cancelAll()
        // Fermer écrit un dernier mot au service : jamais sur le fil de l'interface.
        client.dispatcher.executorService.execute(client.connectionPool::evictAll)
    }

    private companion object {
        const val AGENT = "PixelYear"

        /** De quoi savoir si un carré déjà gardé a changé. */
        val KEPT = listOf("If-None-Match", "If-Modified-Since")
        const val AT_ONCE = 4

        /** Au centre de Paris, un carré de rues pèse 1 Mo une fois ouvert. */
        const val LARGEST = 4_000_000L
    }
}
