package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * L'app d'IA de la personne. Pixel Year ne lui parle pas : l'écran partage ou copie le texte, et la réponse revient par le
 * partage ([Reports.receive]) ou le presse-papiers. Il n'y a donc ni attente à montrer, ni demande à couper.
 */
class SharedAi(private val app: PixelYearApplication) : RecapAi {
    override val author = ReportAuthor.APP
    override val state: StateFlow<AiState> = MutableStateFlow(AiState.Idle())

    /** Retient la demande, pour reconnaître sa réponse. */
    override fun write(order: RecapOrder) = if (app.reports.writer.value == ReportWriter.NOBODY) Unit else app.reports.markAsked(order.topics.scopeKey, order.text.orEmpty(), order.keys, order.recap.fingerprint)
    override fun cancel() = Unit
}
