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

    /**
     * Le dernier jour traité sous ce nom. La première fois, hier : à l'installation, tout le passé n'est pas une nouvelle. Jamais
     * plus tard qu'hier : une horloge remise à l'heure ne doit pas faire taire l'app pour des années.
     */
    private fun last(name: String, today: LocalDate): LocalDate {
        val yesterday = today.minusDays(1)
        val kept = preferences.getString(name, null)?.let(LocalDate::parse)
        if (kept != null && kept <= yesterday) return kept
        preferences.edit { putString(name, yesterday.toString()) }
        return yesterday
    }

    private fun mark(name: String) = preferences.edit { putString(name, app.today().minusDays(1).toString()) }

    /** À l'ouverture de l'app, et quand la journée change. */
    fun check(): Job = scope.launch {
        turn.withLock {
            val today = app.today()
            val enough = enough(RecapCalendar.finished(last(SEEN, today), today))
            // Fermée pendant ce calcul, l'annonce ne doit pas revenir.
            synchronized(waiting) { waiting.value = enough.filter { checkNotNull(it.lastDay) > last(SEEN, today) && it.key !in opened } }
            val since = app.reports.allowedSince(today)
            val toWrite = RecapCalendar.toWrite(enough(RecapCalendar.finished(last(WRITTEN, today), today).filter { checkNotNull(it.lastDay) >= since }))
            // À part de l'annonce : la fermer n'empêche pas l'IA d'écrire, et une app tuée au milieu reprend le second.
            if (toWrite.map { write(it) }.all { it }) mark(WRITTEN)
        }
    }

    /** Ceux de [finished] qui ont assez de jours notés, sans calculer leur récap. */
    private suspend fun enough(finished: List<RecapScope>): List<RecapScope> {
        val years = mutableMapOf<Int, List<ScoredDay>>()
        return finished.filter { about ->
            val year = checkNotNull(about.lastDay).year
            val days = years[year] ?: scoredIn(year).also { years[year] = it }
            days.count { it.date in about } >= StoryRules.YEAR_DAYS
        }
    }

    private val opened: Set<String> get() = preferences.getStringSet(OPENED, null).orEmpty()

    /** Lu, d'où qu'il ait été ouvert : il n'y a plus à l'annoncer. */
    fun open(about: RecapScope) {
        if (!about.isOver(app.today()) || about.key in opened) return
        // Les plus récents suffisent : les autres sont déjà derrière le dernier jour annoncé.
        preferences.edit { putStringSet(OPENED, (opened + about.key).sortedDescending().take(MOST_OPENED).toSet()) }
        synchronized(waiting) { waiting.value = waiting.value - about }
    }

    /** Ouverte ou fermée, la carte ne revient pas. */
    fun dismiss() = synchronized(waiting) {
        mark(SEEN)
        waiting.value = emptyList()
    }

    /** Faux s'il faudra réessayer : batterie faible, ou demande pas prise. */
    private suspend fun write(about: RecapScope): Boolean {
        if (!app.reports.canWrite(about)) return true
        val kept = app.database.reportDao().observe(about.key).first()
        // Un récap fait avant la fin est à refaire une fois finie, sauf si la personne l'a corrigé.
        if (kept?.edited == true) return true
        if (app.reports.writer.value == ReportWriter.PHONE && !hasPower()) return false
        val topics = topics(about) ?: return true
        untilFree()
        val asked = app.reports.ask(topics, alone = true)
        if (asked != Reports.Asked.STARTED) return asked == Reports.Asked.EMPTY || app.reports.isTried(topics) || app.reports.writer.value == ReportWriter.APP
        untilFree()
        app.reports.incoming.value[about.key]?.let { app.reports.settle(it, topics) }
        return true
    }

    private suspend fun untilFree() {
        combine(app.phoneWriter.state, app.onlineWriter.state) { phone, online -> phone is AiState.Writing || online is AiState.Writing }.first { !it }
    }

    /** L'IA du téléphone chauffe et vide la batterie : pas sans qu'on l'ait demandé, sous 20 %. */
    private fun hasPower(): Boolean = app.getSystemService(BatteryManager::class.java).let { it.isCharging || it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) >= LOW_BATTERY }

    /** Après un rappel du soir ou du matin, sans alarme de plus. Une seule notification, même pour plusieurs récaps. */
    suspend fun announce() {
        val notifications = app.getSystemService(NotificationManager::class.java)
        if (!notice.value || !notifications.areNotificationsEnabled()) return
        val today = app.today()
        val finished = enough(RecapCalendar.finished(maxOf(last(SEEN, today), if (preferences.contains(NOTIFIED)) last(NOTIFIED, today) else LocalDate.MIN), today)).filter { it.key !in opened }
        mark(NOTIFIED)
        if (finished.isEmpty()) return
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

    /** [cities] : déjà cherchées sur toutes les années, pour qu'une ville y garde le même nom. */
    private suspend fun year(year: Int, cities: Map<String, Set<LocalDate>>? = null): YearRecap {
        val photos = app.database.photoDao().observeBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)).first()
        return YearRecap.of(sources(year).first().copy(today = app.today()), photos, cities ?: app.places.daysByCity(year))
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
            RecapScope.All -> {
                val (years, cities) = years().let { it to app.places.daysByCity(it) }
                StoryTopics.of(years.map { year -> year(year, cities.mapValues { (_, dates) -> dates.filter { it.year == year }.toSet() }.filterValues { it.isNotEmpty() }) })
            }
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
        private const val WRITTEN = "written"
        private const val OPENED = "opened"
        private const val MOST_OPENED = 30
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
