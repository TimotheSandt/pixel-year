package fr.timothesandt.pixelyear.domain

/**
 * Choisir plusieurs éléments en glissant le doigt. Le geste part de [anchor] et prend tout jusqu'au doigt ;
 * revenir en arrière rend ce qu'il avait pris. Ce qui était choisi avant ([before]) ne bouge pas hors du passage.
 * Parti d'un élément déjà choisi, le geste retire au lieu d'ajouter.
 */
class RangeSelection private constructor(
    private val before: List<String>,
    private val order: List<String>,
    private val anchor: Int,
    private val adding: Boolean,
) {
    /** Ce qui est choisi quand le doigt est sur [key]. Nul si [key] n'est pas dans la liste. */
    fun to(key: String): List<String>? {
        val end = order.indexOf(key).takeIf { it >= 0 } ?: return null
        val range = order.subList(minOf(anchor, end), maxOf(anchor, end) + 1)
        return if (adding) before + (range - before.toSet()) else before - range.toSet()
    }

    companion object {
        /** [order] : tous les éléments, dans l'ordre de l'écran. Nul si [key] n'y est pas. */
        fun start(chosen: List<String>, order: List<String>, key: String): RangeSelection? =
            order.indexOf(key).takeIf { it >= 0 }?.let { RangeSelection(chosen, order, it, adding = key !in chosen) }
    }
}
