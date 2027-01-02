package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Les services reliés par la personne, et celui qui écrit le rapport. Hors de la base et de l'export, comme les clés : cela ne
 * vaut que pour ce téléphone. Rien ici ne touche au réseau.
 */
class Connections(private val context: Context) {
    internal val vault = KeyVault(context)
    private val preferences = context.getSharedPreferences("connections", Context.MODE_PRIVATE)
    private val current: MutableStateFlow<List<Connection>>
    private val picked: MutableStateFlow<String?>

    init {
        if (!preferences.contains(LIST)) moveOldSetup()
        current = MutableStateFlow(read())
        picked = MutableStateFlow(preferences.getString(CHOSEN, null)?.takeIf { id -> current.value.any { it.id == id } })
    }

    /** Prévenu de tout changement de service, de serveur ou de choix : l'accord d'envoyer peut ne plus valoir. */
    internal var onChange: () -> Unit = {}

    val list: StateFlow<List<Connection>> = current.asStateFlow()

    /** Celle qui écrit le rapport quand la personne a choisi une IA en ligne. */
    val chosen: StateFlow<String?> = picked.asStateFlow()

    fun find(id: String?): Connection? = current.value.find { it.id == id }

    /**
     * [address] : déjà vérifiée par [OnlineFormat.address]. Le modèle conseillé est choisi d'avance. Nul si le téléphone n'a pas
     * pu chiffrer la clé : rien n'est alors gardé.
     */
    fun add(provider: Provider, name: String, address: String, key: String): Connection? {
        val at = provider.address ?: address
        val wanted = Connection(
            UUID.randomUUID().toString(), provider, Connection.nameFor(name, provider, at, current.value.map { it.name }), at,
            provider.suggested.firstOrNull()?.model.orEmpty(),
        )
        if (!keep(wanted, key)) return null
        write(current.value + wanted)
        return find(wanted.id)
    }

    /**
     * [key] vide : garder l'ancienne, sauf si l'adresse change de serveur, pour qu'une clé n'aille jamais ailleurs que là où la
     * personne l'a destinée. Faux si le téléphone n'a pas pu chiffrer la nouvelle : rien ne change alors.
     */
    fun edit(id: String, name: String, address: String, key: String): Boolean {
        val before = find(id) ?: return true
        val at = before.provider.address ?: address
        val after = before.copy(name = Connection.nameFor(name, before.provider, at, current.value.filter { it.id != id }.map { it.name }), address = at)
        if (!keep(after, key)) return false
        if (key.isBlank() && before.target.server != after.target.server) vault.delete(id)
        if (before.address != after.address) ModelLists.forget(context, id)
        write(current.value.map { if (it.id == id) after else it })
        return true
    }

    private fun keep(connection: Connection, key: String): Boolean = try {
        if (key.isNotBlank()) vault.save(connection.id, connection.target.server, key.trim())
        true
    } catch (_: KeyVaultException) {
        false
    }

    /** [listedPrice] : son prix dans la liste du service, s'il le donne. */
    fun setModel(id: String, model: String, listedPrice: Price? = null) = change(id) { it.with(model.trim(), listedPrice) }

    /** Nul : revenir au prix connu de l'app. */
    fun setPrice(id: String, price: Price?) = change(id) { it.copy(ownPrice = price) }

    fun choose(id: String) {
        if (find(id) == null) return
        preferences.edit { putString(CHOSEN, id) }
        picked.value = id
        onChange()
    }

    fun forgetKey(id: String) {
        vault.delete(id)
        refresh()
    }

    fun delete(id: String) {
        vault.delete(id)
        ModelLists.forget(context, id)
        write(current.value.filter { it.id != id })
        if (picked.value != id) return
        preferences.edit { remove(CHOSEN) }
        picked.value = null
        onChange()
    }

    /** Après un envoi, une clé devenue illisible peut avoir disparu. */
    internal fun refresh() {
        current.value = read()
        onChange()
    }

    private fun change(id: String, how: (Connection) -> Connection) = write(current.value.map { if (it.id == id) how(it) else it })

    private fun write(connections: List<Connection>) {
        preferences.edit(commit = true) { putString(LIST, connections.toJson()) }
        refresh()
    }

    private fun List<Connection>.toJson(): String = JSONArray().also { all ->
        forEach {
            all.put(
                JSONObject().put("id", it.id).put("provider", it.provider.name).put("name", it.name).put("address", it.address).put("model", it.model)
                    .put("own", it.ownPrice?.toJson()).put("listed", it.listedPrice?.toJson()),
            )
        }
    }.toString()

    private fun read(): List<Connection> = try {
        val all = JSONArray(preferences.getString(LIST, null) ?: "[]")
        (0 until all.length()).map(all::getJSONObject).mapNotNull { kept ->
            val provider = Provider.entries.find { it.name == kept.getString("provider") } ?: return@mapNotNull null
            val id = kept.getString("id")
            // L'adresse d'un service connu vient de l'app, jamais d'un fichier.
            val connection = Connection(id, provider, kept.getString("name"), provider.address ?: kept.getString("address"), kept.getString("model"), ownPrice = kept.price("own"), listedPrice = kept.price("listed"))
            connection.copy(keyEnding = vault.ending(id, connection.target.server))
        }
    } catch (_: JSONException) {
        emptyList()
    }

    /**
     * Le service réglé avant que l'app en accepte plusieurs. Son nom sert d'identifiant : sa clé chiffrée reste où elle est,
     * sans être relue, et reçoit seulement le nom de son serveur.
     */
    private fun moveOldSetup() {
        val old = context.getSharedPreferences("online", Context.MODE_PRIVATE)
        val moved = buildList {
            val claudeModel = old.getString(OLD_MODEL + OLD_CLAUDE, null)
            if (claudeModel != null || vault.contains(OLD_CLAUDE)) {
                add(Connection(OLD_CLAUDE, Provider.CLAUDE, "Claude", checkNotNull(Provider.CLAUDE.address), claudeModel ?: DEFAULT_OLD_MODEL))
            }
            old.getString(OLD_ADDRESS, null)?.let(OnlineFormat::address)?.let { address ->
                val provider = Provider.entries.find { it.format == WireFormat.OPENAI && it.address == address } ?: Provider.OTHER
                add(Connection(OLD_COMPATIBLE, provider, Connection.nameFor("", provider, address, map { it.name }), address, old.getString(OLD_MODEL + OLD_COMPATIBLE, null).orEmpty()))
            }
        }
        moved.forEach { vault.bind(it.id, it.target.server) }
        // Une clé sans adresse ne servirait plus, et rien ne permettrait de l'effacer.
        if (moved.none { it.id == OLD_COMPATIBLE }) vault.delete(OLD_COMPATIBLE)
        val service = old.getString(OLD_SERVICE, null) ?: OLD_CLAUDE
        preferences.edit(commit = true) {
            putString(LIST, moved.toJson())
            if (moved.any { it.id == service }) putString(CHOSEN, service)
        }
        old.edit { clear() }
    }

    private companion object {
        const val LIST = "list"
        const val CHOSEN = "chosen"
        const val OLD_CLAUDE = "CLAUDE"
        const val OLD_COMPATIBLE = "COMPATIBLE"
        const val OLD_SERVICE = "service"
        const val OLD_ADDRESS = "address"
        const val OLD_MODEL = "model_"
        const val DEFAULT_OLD_MODEL = "claude-opus-5-6"
    }
}

internal fun Price.toJson(): JSONObject = JSONObject().put("read", read).put("written", written)

internal fun JSONObject.price(field: String): Price? = optJSONObject(field)?.let { Price(it.getDouble("read"), it.getDouble("written")) }
