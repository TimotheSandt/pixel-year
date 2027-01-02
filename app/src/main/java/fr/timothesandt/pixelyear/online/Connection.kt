package fr.timothesandt.pixelyear.online

/** Ce qui manque à une connexion pour servir. */
enum class Missing { ADDRESS, KEY, MODEL }

/**
 * Un service relié par la personne. Il peut y en avoir plusieurs, même chez le même fournisseur.
 *
 * [address] : sans barre à la fin, toujours en HTTPS. [keyEnding] : voir [KeyVault.ending]. [ownPrice] : prix écrit par la
 * personne, [listedPrice] : prix donné par la liste du service. Les deux ne valent que pour [model].
 */
data class Connection(
    val id: String,
    val provider: Provider,
    val name: String,
    val address: String,
    val model: String,
    val keyEnding: String? = null,
    val ownPrice: Price? = null,
    val listedPrice: Price? = null,
) {
    val missing: Set<Missing>
        get() = buildSet {
            if (address.isEmpty()) add(Missing.ADDRESS)
            if (provider.needsKey && keyEnding == null) add(Missing.KEY)
            if (model.isEmpty()) add(Missing.MODEL)
        }

    /** Tout est là. Seul « Tester » dit si le service est d'accord. */
    val isReady: Boolean get() = missing.isEmpty()

    /** De quoi lire la liste des modèles. */
    val canList: Boolean get() = (missing - Missing.MODEL).isEmpty()

    val target: OnlineTarget get() = OnlineTarget(provider, address, model)

    /** Nul si personne ne le connaît. */
    val price: Price? get() = ownPrice ?: listedPrice ?: provider.priceOf(model)

    /** Le nom à dire dans une erreur : celui du service, et non « Ma deuxième clé ». */
    val service: String get() = provider.title ?: name

    /** Un autre modèle a un autre prix. */
    fun with(model: String, listedPrice: Price?) = if (model == this.model) copy(listedPrice = listedPrice ?: this.listedPrice) else copy(model = model, ownPrice = null, listedPrice = listedPrice)

    companion object {
        const val LONGEST_NAME = 40

        /** Un nom encore libre : « Claude », puis « Claude 2 ». Sans rien d'écrit, celui du service, sinon de sa machine. */
        fun nameFor(typed: String, provider: Provider, address: String, taken: List<String>): String {
            val wanted = typed.trim().take(LONGEST_NAME).ifEmpty { provider.title ?: OnlineTarget(provider, address, "").host }
            return (sequenceOf(wanted) + generateSequence(2) { it + 1 }.map { "$wanted $it" }).first { name -> taken.none { it.equals(name, ignoreCase = true) } }
        }
    }
}
