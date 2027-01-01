package fr.timothesandt.pixelyear.sleep

import fr.timothesandt.pixelyear.domain.SleepSession
import java.time.Instant

/** Ce que l'app peut lire du sommeil en ce moment. */
enum class SleepAccess {
    /** Pas de Santé Connect sur ce téléphone. */
    UNAVAILABLE,

    /** Santé Connect doit être installé ou mis à jour. */
    UPDATE_NEEDED,

    /** La personne n'a pas donné son accord, ou l'a retiré. */
    NOT_GRANTED,

    /** Lecture possible seulement quand l'app est ouverte : l'accord pour le reste a été refusé. */
    BACKGROUND_REFUSED,

    /** Même chose, mais ce téléphone ne permet pas de faire mieux. */
    BACKGROUND_UNSUPPORTED,

    /** Lecture possible aussi quand l'app est fermée. */
    FULL;

    val canRead: Boolean get() = this == FULL || this == BACKGROUND_REFUSED || this == BACKGROUND_UNSUPPORTED
}

/** D'où viennent les nuits. Remplacée dans les tests. */
interface SleepSource {
    suspend fun access(): SleepAccess

    /** Permissions à demander : toujours en lecture seule. */
    suspend fun permissions(): Set<String>

    /** Périodes de sommeil qui touchent l'intervalle, sans ordre garanti. */
    suspend fun sessions(from: Instant, to: Instant): List<SleepSession>

    /** Rend tous les accords. */
    suspend fun revoke()
}
