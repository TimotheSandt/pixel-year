package fr.timothesandt.pixelyear.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.domain.RecapScope
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Un écran ouvert depuis l'extérieur : notification ou widget. */
sealed interface Destination {
    data object Today : Destination
    data object Year : Destination
    data object Memorable : Destination

    /** Noter ou corriger une journée. */
    data class Rate(val date: LocalDate) : Destination

    /** Noter une catégorie précise d'une journée. */
    data class RateCategory(val date: LocalDate, val categoryId: Long) : Destination

    /** Relire une journée. */
    data class Read(val date: LocalDate) : Destination

    /** Montrer une période dans son année. */
    data class Period(val id: Long) : Destination

    /** Relire le récap d'une IA, ou la réponse qui vient d'arriver. */
    data class Report(val about: RecapScope) : Destination

    /** Jouer un récap. Jamais « depuis le début » : il peut partir à une IA, et ne se lance que dans l'app. */
    data class Recap(val about: RecapScope) : Destination

    /** Tous les récaps. */
    data object Recaps : Destination

    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
        // Android ne compare pas les extras : l'action distingue les liens entre eux.
        .setAction("$PREFIX$text")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun pendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, intent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private val text: String
        get() = when (this) {
            Today -> "today"
            Year -> "year"
            Memorable -> "memorable"
            is Rate -> "rate/$date"
            is RateCategory -> "category/$date/$categoryId"
            is Read -> "read/$date"
            is Period -> "period/$id"
            is Report -> "report/${about.key}"
            Recaps -> "recaps"
            is Recap -> "recap/${about.key}"
        }

    companion object {
        private const val PREFIX = "fr.timothesandt.pixelyear.OPEN/"

        /** L'activité est ouverte aux autres apps : tout ce qui n'est pas reconnu est ignoré. */
        fun of(intent: Intent): Destination? {
            val action = intent.action ?: return null
            if (!action.startsWith(PREFIX)) return null
            val parts = action.removePrefix(PREFIX).split("/")
            if (parts[0] == "period") return parts.getOrNull(1)?.toLongOrNull()?.let(::Period)
            if (parts[0] == "report") return parts.getOrNull(1)?.let(RecapScope::of)?.let(::Report)
            if (parts[0] == "recap") return parts.getOrNull(1)?.let(RecapScope::of)?.takeIf { it != RecapScope.All }?.let(::Recap)
            val date = try {
                parts.getOrNull(1)?.let(LocalDate::parse)
            } catch (_: DateTimeParseException) {
                null
            }
            return when (parts[0]) {
                "today" -> Today
                "year" -> Year
                "memorable" -> Memorable
                "recaps" -> Recaps
                "rate" -> date?.let(::Rate)
                "read" -> date?.let(::Read)
                "category" -> parts.getOrNull(2)?.toLongOrNull()?.let { id -> date?.let { RateCategory(it, id) } }
                else -> null
            }
        }
    }
}
