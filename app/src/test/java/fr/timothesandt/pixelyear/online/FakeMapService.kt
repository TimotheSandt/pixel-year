package fr.timothesandt.pixelyear.online

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** À la place d'Internet pour la carte : retient chaque demande qui serait partie, et répond [status] et [body], ou échoue avec [error]. */
class FakeMapService(var status: Int = 200, var body: ByteArray = ByteArray(0), var error: IOException? = null) : Interceptor {
    constructor(body: String) : this(200, body.toByteArray())

    val requests = CopyOnWriteArrayList<Request>()

    override fun intercept(chain: Interceptor.Chain): Response {
        requests += chain.request()
        error?.let { throw it }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("X").body(body.toResponseBody()).build()
    }
}

/** Le fichier de MapLibre, sans code natif. */
class FakeMapCache(var bytes: Long = 5_000_000, var works: Boolean = true) : MapCache {
    var erased = 0
    override fun size(): Long = bytes
    override fun erase(onDone: (Boolean) -> Unit) {
        erased++
        if (works) bytes = 0
        onDone(works)
    }
}
