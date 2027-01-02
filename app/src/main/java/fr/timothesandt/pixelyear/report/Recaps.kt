package fr.timothesandt.pixelyear.report

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.BatteryManager
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.data.yearSources
import fr.timothesandt.pixelyear.domain.RecapCalendar
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.inText
import fr.timothesandt.pixelyear.domain.lastDay
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.ui.Destination
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Les récaps qui se font tout seuls. Ceux de l'app n'ont rien à préparer : ils sont prêts dès que le mois ou l'année finit, et une
 * carte le dit une fois. Si une IA est autorisée, elle écrit alors le dernier mois et la dernière année, app ouverte : ni service,
 * ni travail en arrière-plan.
 */
class Recaps(private val app: PixelYearApplication) {
    private val preferences = app.getSharedPreferences("recaps", Context.MODE_PRIVATE)
    internal var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()

    private val waiting = MutableStateFlow<List<RecapScope>>(emptyList())

    /** Ceux qui viennent de finir et que la personne n'a ni ouverts ni écartés. */
    val fresh: StateFlow<List<RecapScope>> = waiting.asStateFlow()

    private val told = MutableStateFlow(preferences.getBoolean(NOTICE, true))

    /** Dire par une notification qu'un récap est prêt. Seulement si Android les permet déjà. */
    val notice: StateFlow<Boolean> = told.asStateFlow()

    fun setNotice(on: Boolean) {
        preferences.edit { putBoolean(NOTICE, on) }
        told.value = on
    }

    /** Le dernier jour déjà annoncé. La première fois, hier : à l'installation, tout le passé n'est pas une nouvelle. */
    private fun seen(today: LocalDate): LocalDate = preferences.getString(SEEN, null)?.let(LocalDate::parse)
        ?: today.minusDays(1).also { preferences.edit { putString(SEEN, it.toString()) } }

    /** À l'ouverture de l'app, et quand la journée change. */
    fun check(): Job = scope.launch {
        turn.withLock {
            val today = app.today()
            val finished = RecapCalendar.finished(seen(today), today)
            waiting.value = finished.filter { topics(it)?.isEnough == true }
            val since = app.reports.allowedSince(today)
            RecapCalendar.toWrite(waiting.value.filter { checkNotNull(it.lastDay) >= since }).forEach { write(it) }
        }
    }

    /** Ouverte ou fermée, la carte ne revient pas. */
    fun dismiss() {
        preferences.edit { putString(SEEN, app.today().minusDays(1).toString()) }
        waiting.value = emptyList()
    }

    private suspend fun write(about: RecapScope) {
        val topics = topics(about) ?: return
        val kept = app.database.reportDao().observe(about.key).first()
        // Un récap fait avant la fin est à refaire une fois finie, sauf si la personne l'a corrigé.
        if (kept?.edited == true || app.reports.writer.value == ReportWriter.PHONE && !hasPower()) return
        if (app.reports.ask(topics, alone = true) != Reports.Asked.STARTED) return
        combine(app.phoneWriter.state, app.onlineWriter.state) { phone, online -> phone is AiState.Writing || online is AiState.Writing }.first { !it }
        app.reports.incoming.value[about.key]?.let { app.reports.settle(it, topics) }
    }

    /** L'IA du téléphone chauffe et vide la batterie : pas sans qu'on l'ait demandé, sous 20 %. */
    private fun hasPower(): Boolean = app.getSystemService(BatteryManager::class.java).let { it.isCharging || it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) >= LOW_BATTERY }

    /** Après un rappel du soir ou du matin, sans alarme de plus. Une seule notification, même pour plusieurs récaps. */
    suspend fun announce() {
        val notifications = app.getSystemService(NotificationManager::class.java)
        if (!notice.value || !notifications.areNotificationsEnabled()) return
        val today = app.today()
        val last = preferences.getString(NOTIFIED, null)?.let(LocalDate::parse)
        val finished = RecapCalendar.finished(listOfNotNull(seen(today), last).max(), today).filter { topics(it)?.isEnough == true }
        if (finished.isEmpty()) return
        preferences.edit { putString(NOTIFIED, today.minusDays(1).toString()) }
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.recap_channel), NotificationManager.IMPORTANCE_LOW))
        notifications.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_year).setContentTitle(textOf(app, finished))
                .setContentIntent((finished.singleOrNull()?.let(Destination::Recap) ?: Destination.Recaps).pendingIntent(app)).setAutoCancel(true).build(),
        )
    }

    private fun sources(year: Int): Flow<YearSource> = app.database.let {
        yearSources(
            year, it.journalDao(), it.criterionDao(), it.periodDao(), app.settings.settings, it.tagDao().observeMediaTags(), it.tagDao().observeDayTags(),
            it.mediaInfoDao().observeTaggedInPeriods(), app::today,
        )
    }

    private suspend fun year(year: Int): YearRecap {
        val photos = app.database.photoDao().observeBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)).first()
        return YearRecap.of(sources(year).first().copy(today = app.today()), photos, app.places.daysByCity(year))
    }

    /** Une année finie, lue comme telle : aucun de ses jours n'est à venir. */
    private suspend fun scoredIn(year: Int): List<ScoredDay> = sources(year).first().copy(today = minOf(app.today(), LocalDate.of(year, 12, 31))).data(null).days.values.toList().scored()

    private suspend fun years(): IntRange {
        val first = sources(app.today().year).first().data(null).firstYear ?: app.today().year
        return first..app.today().year
    }

    /** Ce dont [about] peut parler. Nul s'il n'y a rien du tout. */
    suspend fun topics(about: RecapScope): StoryTopics? = withContext(Dispatchers.Default) {
        when (about) {
            is RecapScope.Year -> StoryTopics.of(year(about.year), app.settings.sleep.value.categoryId, scoredIn(about.year - 1))
            is RecapScope.Month -> StoryTopics.of(about.month, year(about.month.year), if (about.month.monthValue == 1) scoredIn(about.month.year - 1) else emptyList())
            RecapScope.All -> StoryTopics.of(years().map { year(it) })
        }
    }

    /** Un signal à chaque changement du journal, et un pour commencer. */
    val changes: Flow<Unit> get() = app.database.invalidationTracker.createFlow("days", "moments", "periods", "criterion_scores", "day_tags", "moment_tags", "media_tags", "photos", "day_places").map { }.conflate()

    /** Les mois et les années qui ont assez de jours notés pour un récap, du plus récent au plus ancien. */
    suspend fun ready(): List<RecapScope> = withContext(Dispatchers.Default) {
        years().reversed().flatMap { year ->
            val days = scoredIn(year)
            val months = days.groupingBy { YearMonth.from(it.date) }.eachCount().filterValues { it >= StoryRules.YEAR_DAYS }.keys.sorted()
            if (days.size < StoryRules.YEAR_DAYS) emptyList() else listOf(RecapScope.Year(year)) + months.map(RecapScope::Month)
        }
    }

    companion object {
        private const val SEEN = "seen"
        private const val NOTIFIED = "notified"
        private const val NOTICE = "notice"
        private const val CHANNEL = "recaps"
        private const val NOTIFICATION_ID = 40
        private const val LOW_BATTERY = 20

        /** « Ton récap de décembre est prêt ». Une année passe devant ses mois. */
        fun textOf(context: Context, ready: List<RecapScope>): String {
            val one = ready.singleOrNull() ?: ready.lastOrNull { it is RecapScope.Year }
            return when {
                one != null -> context.getString(R.string.recap_ready, one.inText)
                else -> context.getString(R.string.recaps_ready, "${ready.size}")
            }
        }
    }
}
