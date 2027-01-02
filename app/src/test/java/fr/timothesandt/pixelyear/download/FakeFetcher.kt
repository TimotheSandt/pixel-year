package fr.timothesandt.pixelyear.download

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Le téléchargeur d'un téléphone, sans réseau. [now] : où en est chaque téléchargement. */
class FakeFetcher : Fetcher {
    data class Asked(val address: String, val name: String, val mobileData: Boolean)

    val asked = mutableListOf<Asked>()
    val removed = mutableListOf<Long>()
    val now = ConcurrentHashMap<Long, Fetched>()

    /** Ce que trouve un nouveau téléchargement ; nul : le téléphone n'en fait pas. */
    var first: (Int) -> Fetched? = { Fetched.Running(0, -1) }

    override fun start(address: String, name: String, mobileData: Boolean): Long? {
        val answer = first(asked.size) ?: return null
        asked += Asked(address, name, mobileData)
        return asked.size.toLong().also { now[it] = answer }
    }

    override fun look(id: Long): Fetched = now[id] ?: Fetched.Gone

    override fun remove(id: Long) {
        removed += id
        (now.remove(id) as? Fetched.Done)?.file?.delete()
    }

    fun finish(id: Long, file: File) {
        now[id] = Fetched.Done(file)
    }
}
