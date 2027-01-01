package fr.timothesandt.pixelyear.report

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.CityDays
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Qui écrit le rapport d'une année. Le récap calculé par l'app, lui, est toujours là. */
enum class ReportWriter { NOBODY, PHONE, APP, ONLINE }

/**
 * Les rapports écrits par une IA. Avec « mon app d'IA », Pixel Year n'envoie rien : elle prépare un texte, la personne le
 * partage avec l'app de son choix, puis en rapporte la réponse.
 */
class Reports(private val app: PixelYearApplication) {
    private val preferences = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(ReportWriter.entries.find { it.name == preferences.getString(WRITER, null) } ?: ReportWriter.NOBODY)

    /** Personne au départ. Hors de l'export : ce choix ne vaut que pour ce téléphone. */
    val writer: StateFlow<ReportWriter> = current.asStateFlow()

    fun setWriter(writer: ReportWriter) {
        preferences.edit { putString(WRITER, writer.name) }
        current.value = writer
        // « Pixel Year » n'apparaît dans le partage des autres apps que si cela sert.
        app.packageManager.setComponentEnabledSetting(
            ComponentName(app.packageName, RECEIVER),
            if (writer == ReportWriter.APP) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }

    /** L'année du dernier texte confié : c'est d'elle que parle la réponse. */
    fun markAsked(year: Int) = preferences.edit { putInt(ASKED, year) }

    /** Un rapport arrivé pour [year], pas encore gardé. */
    data class Answer(val year: Int, val text: String, val author: ReportAuthor)

    private val arrived = MutableStateFlow<Answer?>(null)

    /**
     * Rapport partagé par une autre app ou fini par l'IA du téléphone, à relire : rien n'est enregistré sans la personne. Gardée ici jusqu'à sa décision,
     * et non par l'écran : il peut en exister deux à la fois, le temps d'une ouverture.
     */
    val incoming: StateFlow<Answer?> = arrived.asStateFlow()

    /** L'année à ouvrir, ou nul si ce texte n'était pas attendu : n'importe quelle app peut en envoyer un. */
    fun receive(text: String?): Int? {
        if (writer.value != ReportWriter.APP || text.isNullOrBlank()) return null
        val year = preferences.getInt(ASKED, app.today().year)
        arrived.value = Answer(year, text.trim().take(YearReportEntity.LONGEST), ReportAuthor.APP)
        return year
    }

    fun offer(answer: Answer) {
        arrived.value = answer
    }

    fun forgetIncoming() {
        arrived.value = null
    }

    /** Les villes où les journées de [year] se sont passées, de la plus fréquente à la moins fréquente. */
    suspend fun citiesOf(year: Int): List<CityDays> =
        app.database.placeDao().between(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
            .mapNotNull { day -> app.places.cityNear(Place(day.latitude, day.longitude))?.let { it.name to day.date } }
            .groupBy({ it.first }, { it.second }).map { (city, dates) -> CityDays(city, dates.distinct().size) }
            .sortedByDescending { it.days }.take(MOST_CITIES)

    private companion object {
        const val WRITER = "writer"
        const val ASKED = "asked"
        const val RECEIVER = "fr.timothesandt.pixelyear.ReceiveReport"
        const val MOST_CITIES = 12
    }
}
