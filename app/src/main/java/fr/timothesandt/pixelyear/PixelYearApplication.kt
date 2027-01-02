package fr.timothesandt.pixelyear

import android.app.Application
import fr.timothesandt.pixelyear.ai.LocalAi
import fr.timothesandt.pixelyear.ai.TagPass
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PixelYearDatabase
import fr.timothesandt.pixelyear.data.QuickNoteStore
import fr.timothesandt.pixelyear.data.SettingsStore
import fr.timothesandt.pixelyear.domain.KeywordTags
import fr.timothesandt.pixelyear.domain.TagSource
import fr.timothesandt.pixelyear.download.DownloadLists
import fr.timothesandt.pixelyear.download.Downloads
import fr.timothesandt.pixelyear.online.Connections
import fr.timothesandt.pixelyear.online.MapCache
import fr.timothesandt.pixelyear.online.OnlineMap
import fr.timothesandt.pixelyear.online.OnlineWriter
import fr.timothesandt.pixelyear.online.SentLog
import fr.timothesandt.pixelyear.photo.MediaStoreLibrary
import fr.timothesandt.pixelyear.photo.PhotoCompleter
import fr.timothesandt.pixelyear.photo.PhotoLibrary
import fr.timothesandt.pixelyear.photo.PhotoStore
import fr.timothesandt.pixelyear.photo.SystemVideoReader
import fr.timothesandt.pixelyear.photo.VideoReader
import fr.timothesandt.pixelyear.place.AddressFiles
import fr.timothesandt.pixelyear.place.AddressFinder
import fr.timothesandt.pixelyear.place.Locator
import fr.timothesandt.pixelyear.place.PhoneAddressFinder
import fr.timothesandt.pixelyear.place.Places
import fr.timothesandt.pixelyear.place.Regions
import fr.timothesandt.pixelyear.place.SystemLocator
import fr.timothesandt.pixelyear.reminder.CategoryReminders
import fr.timothesandt.pixelyear.reminder.Reminders
import fr.timothesandt.pixelyear.report.PhoneWriter
import fr.timothesandt.pixelyear.report.Recaps
import fr.timothesandt.pixelyear.report.Reports
import fr.timothesandt.pixelyear.report.SharedAi
import fr.timothesandt.pixelyear.sleep.HealthConnectSource
import fr.timothesandt.pixelyear.sleep.SleepSource
import fr.timothesandt.pixelyear.sleep.SleepWatch
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.map.MapLibreSurface
import fr.timothesandt.pixelyear.ui.map.MapSurface
import fr.timothesandt.pixelyear.ui.map.NoMapSurface
import fr.timothesandt.pixelyear.ui.map.TileCache
import fr.timothesandt.pixelyear.widget.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class PixelYearApplication : Application() {
    val database by lazy { PixelYearDatabase.open(this) }
    val quickNotes by lazy { QuickNoteStore(this) }
    val settings by lazy { SettingsStore(this) }
    val reminders by lazy { Reminders(this) }
    val categoryReminders by lazy { CategoryReminders(this) }
    val photos by lazy { PhotoStore(this) }
    val photoCompleter by lazy { PhotoCompleter(this) }
    val sleep by lazy { SleepWatch(this) }
    val places by lazy { Places(this) }
    val localAi by lazy { LocalAi(this) }
    val tagPass by lazy { TagPass(this) }
    val reports by lazy { Reports(this) }
    val recaps by lazy { Recaps(this) }
    val phoneWriter by lazy { PhoneWriter(this) }
    val sharedAi by lazy { SharedAi(this) }
    val connections by lazy { Connections(this) }
    val onlineWriter by lazy { OnlineWriter(this) }
    val sentLog by lazy { SentLog(this) }
    val onlineMap by lazy { OnlineMap(this) { mapCache } }

    /** Remplacé dans les tests : le vrai a besoin de code natif. */
    @Volatile
    var mapCache: MapCache = TileCache(this)
    val addressFiles by lazy { AddressFiles(this) }
    val regions by lazy { Regions(this) }
    val downloadLists by lazy { DownloadLists(this) }
    val downloads by lazy { Downloads(this) }

    /** La carte à l'écran. Remplacée dans les tests : la vraie a besoin de code natif. */
    @Volatile
    var mapSurface: MapSurface = if (NoMapSurface.isNeeded()) NoMapSurface else MapLibreSurface

    /** Remplacé dans les tests. */
    @Volatile
    var locator: Locator = SystemLocator(this)

    /** Remplacé dans les tests. Passer par [places], qui vérifie que la personne l'a permis. */
    @Volatile
    var addressFinder: AddressFinder = PhoneAddressFinder(this)
    val widgets by lazy { Widgets(this) }

    /** Remplacée dans les tests. */
    @Volatile
    var sleepSource: SleepSource = HealthConnectSource(this)

    /** Remplacée dans les tests. */
    @Volatile
    var photoLibrary: PhotoLibrary = MediaStoreLibrary(this)

    /** D'où viennent les tags proposés. Une autre source peut prendre cette place sans toucher aux écrans. */
    @Volatile
    var tagSource: TagSource = KeywordTags()

    /** Remplacée dans les tests. */
    @Volatile
    var videoReader: VideoReader = SystemVideoReader

    /**
     * Saisie que la petite fenêtre passe à l'app. En mémoire seulement : l'app est ouverte aux autres
     * applications, qui ne doivent pas pouvoir y glisser une note par le lien.
     */
    var handedDraft: HandedDraft? = null

    /** À appeler après toute écriture d'une période. */
    fun onPeriodChanged(period: PeriodEntity) {
        // La veille est maintenant notée : sa relance n'a plus lieu d'être.
        val yesterday = today().minusDays(1)
        if (period.score != null && yesterday in period.start..period.end) reminders.dismiss(yesterday)
        widgets.refresh()
    }

    /** Heure locale du téléphone. Remplacée dans les tests. */
    @Volatile
    var now: () -> LocalDateTime = { LocalDateTime.now() }

    /**
     * La journée en cours, selon l'heure de fin choisie. À utiliser partout où l'on veut dire « aujourd'hui » ;
     * [now] seul donne la date du calendrier.
     */
    fun today(): LocalDate = settings.settings.value.dayEnd.dayOf(now())

    /** [today], qui change tout seul à la fin de la journée, ou quand on la règle autrement. */
    val days: Flow<LocalDate> get() = combine(minutes, settings.settings) { now, current -> current.dayEnd.dayOf(now) }.distinctUntilChanged()

    /**
     * L'heure, à la minute. Relue chaque seconde plutôt que programmée pour minuit :
     * un changement d'heure ou de fuseau est ainsi vu tout de suite.
     */
    val minutes: Flow<LocalDateTime> = flow {
        while (true) {
            emit(now().truncatedTo(ChronoUnit.MINUTES))
            delay(1000)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Jour d'installation : avant lui, une journée sans note n'est pas un oubli. */
    val firstDay: LocalDate by lazy {
        val installed = packageManager.getPackageInfo(packageName, 0).firstInstallTime
        Instant.ofEpochMilli(installed).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}
