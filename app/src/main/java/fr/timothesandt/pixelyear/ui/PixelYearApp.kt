package fr.timothesandt.pixelyear.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.DaySelection
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.ui.ai.AiScreen
import fr.timothesandt.pixelyear.ui.ai.AisScreen
import fr.timothesandt.pixelyear.ui.ai.ConsentScreen
import fr.timothesandt.pixelyear.ui.ai.SentScreen
import fr.timothesandt.pixelyear.ui.ai.ConnectionScreen
import fr.timothesandt.pixelyear.ui.ai.ModelScreen
import fr.timothesandt.pixelyear.ui.ai.NewConnectionScreen
import fr.timothesandt.pixelyear.ui.ai.ProvidersScreen
import fr.timothesandt.pixelyear.ui.ai.WriterScreen
import fr.timothesandt.pixelyear.ui.day.ClosingScreen
import fr.timothesandt.pixelyear.ui.day.DayDetailScreen
import fr.timothesandt.pixelyear.ui.day.DayEditorScreen
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.day.MomentEditorScreen
import fr.timothesandt.pixelyear.ui.day.TodayScreen
import fr.timothesandt.pixelyear.ui.day.dayViewModel
import fr.timothesandt.pixelyear.ui.day.momentViewModel
import fr.timothesandt.pixelyear.ui.map.MapBackgroundScreen
import fr.timothesandt.pixelyear.ui.map.MapLinks
import fr.timothesandt.pixelyear.ui.map.MapScreen
import fr.timothesandt.pixelyear.ui.map.PickPlaceScreen
import fr.timothesandt.pixelyear.ui.memorable.MemorableScreen
import fr.timothesandt.pixelyear.ui.period.PeriodListScreen
import fr.timothesandt.pixelyear.ui.period.PeriodScreen
import fr.timothesandt.pixelyear.ui.period.PeriodViewModel
import fr.timothesandt.pixelyear.ui.period.periodViewModel
import fr.timothesandt.pixelyear.ui.photo.CompletePhotosScreen
import fr.timothesandt.pixelyear.ui.photo.PeriodPhotoSource
import fr.timothesandt.pixelyear.ui.photo.PhotoGridScreen
import fr.timothesandt.pixelyear.ui.photo.PhotoPickScreen
import fr.timothesandt.pixelyear.ui.photo.PhotoScreen
import fr.timothesandt.pixelyear.ui.photo.PhotoSection
import fr.timothesandt.pixelyear.ui.photo.PhotoViewModel
import fr.timothesandt.pixelyear.ui.photo.PickOriginalScreen
import fr.timothesandt.pixelyear.ui.photo.dayPhotoViewModel
import fr.timothesandt.pixelyear.ui.photo.momentPhotoViewModel
import fr.timothesandt.pixelyear.ui.photo.photoViewModel
import fr.timothesandt.pixelyear.ui.place.AddressFilesScreen
import fr.timothesandt.pixelyear.ui.place.ApplyPlaceScreen
import fr.timothesandt.pixelyear.ui.recap.FreshRecapCard
import fr.timothesandt.pixelyear.ui.recap.RecapListScreen
import fr.timothesandt.pixelyear.ui.recap.RecapScreen
import fr.timothesandt.pixelyear.ui.report.ReportScreen
import fr.timothesandt.pixelyear.ui.story.StoryLinks
import fr.timothesandt.pixelyear.ui.story.StoryMode
import fr.timothesandt.pixelyear.ui.story.StoryScreen
import fr.timothesandt.pixelyear.ui.settings.SettingsScreen
import fr.timothesandt.pixelyear.ui.sleep.SleepDataScreen
import fr.timothesandt.pixelyear.ui.sleep.SleepScreen
import fr.timothesandt.pixelyear.ui.tag.TagListScreen
import fr.timothesandt.pixelyear.ui.tag.TagPassScreen
import fr.timothesandt.pixelyear.ui.tag.TagScreen
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import fr.timothesandt.pixelyear.ui.year.DaysToChange
import fr.timothesandt.pixelyear.ui.year.TagInYear
import fr.timothesandt.pixelyear.ui.year.YearScreen
import java.time.LocalDate

private enum class Tab(
    val route: String,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    TODAY("today", R.string.tab_today, R.drawable.ic_today),
    YEAR("year", R.string.tab_year, R.drawable.ic_year),
    MEMORABLE("memorable", R.string.tab_memorable, R.drawable.ic_memorable),
}

private const val DATE = "date"
private const val MOMENT = "moment"
private fun dayRoute(date: LocalDate) = "day/$date"
private fun detailRoute(date: LocalDate) = "detail/$date"
private fun momentRoute(date: LocalDate, id: Long) = "moment/$date/$id"
private fun momentPhotosRoute(date: LocalDate, id: Long) = "moment-photos/$date/$id"
private fun momentPhotoRoute(date: LocalDate, id: Long, index: Int) = "moment-photo/$date/$id/$index"
private fun closingRoute(date: LocalDate) = "closing/$date"
private const val PERIOD = "period"
private const val END = "end"
private fun periodRoute(id: Long, start: LocalDate, end: LocalDate = start) = "period/$id/$start/$end"
private const val PHOTO = "photo"
private fun photosRoute(date: LocalDate) = "photos/$date"
private fun photoRoute(date: LocalDate, index: Int) = "photo/$date/$index"
/** [select] : celle déjà choisie en arrivant. */
private fun allPhotosRoute(date: LocalDate, select: Int?) = "all-photos/$date/${select ?: NONE}"
private fun allFormPhotosRoute(select: Int?) = "all-form-photos/${select ?: NONE}"
private fun allPeriodPhotosRoute(period: PeriodRecord, select: Int?) =
    period.period.let { "all-period-photos/${it.id}/${it.start}/${it.end}/${select ?: NONE}" }
private const val NONE = -1
private const val FORM = "period/{$PERIOD}/{$DATE}/{$END}"
private const val FORM_PHOTOS = "form-photos"
private fun formPhotoRoute(index: Int) = "form-photo/$index"
private fun periodPhotoRoute(period: PeriodRecord, index: Int) =
    period.period.let { "period-photo/${it.id}/${it.start}/${it.end}/$index" }
private const val PERIODS = "periods"
private const val YEAR = "year"
private fun recapRoute(year: Int) = "recap/$year"
/** La page du récap : celle qui est dessous, ou une nouvelle à la place de cet écran. */
private fun NavController.showRecap(year: Int, from: NavBackStackEntry) {
    if (!popBackStack(recapRoute(year), inclusive = false)) navigate(recapRoute(year)) { popUpTo(from.destination.id) { inclusive = true } }
}

private fun storiesRoute(about: RecapScope, mode: StoryMode = StoryMode.AUTO) = "stories/${about.key}/$mode"
private const val ABOUT = "about"
private fun aboutOf(entry: NavBackStackEntry): RecapScope = checkNotNull(RecapScope.of(checkNotNull(entry.arguments?.getString(ABOUT))))
private const val MODE = "mode"
private const val RECAPS = "recaps"
private const val CONSENT = "ais/consent"
private const val SENT = "ais/sent"
private fun reportRoute(about: RecapScope) = "report/${about.key}"
private const val MAP = "map"
private const val MAP_BACKGROUND = "map-background"
private fun pickPlaceRoute(target: PlaceTarget) = "place/${target.date}/${target.momentId ?: NONE}"
private const val LATITUDE = "latitude"
private const val LONGITUDE = "longitude"
private fun applyPlaceRoute(place: Place) = "apply-place/${place.latitude}/${place.longitude}"
private const val TAGS = "tags"
private const val TAG = "tag"
private const val TAG_ALL = "tag-all"
private fun tagRoute(id: Long) = "tag/$id"
private fun daysRoute(start: LocalDate, end: LocalDate) = "days/$start/$end"
private const val SETTINGS = "settings"
private const val SLEEP = "sleep"
private const val COMPLETE_PHOTOS = "complete-photos"
private const val AI = "ai"
private const val WRITER = "writer"
private const val AIS = "ais"
private const val PROVIDERS = "ais/providers"
private const val PROVIDER = "provider"
private const val CONNECTION = "connection"
private fun newConnectionRoute(provider: Provider) = "ais/new/${provider.name}"
private fun connectionRoute(connection: Connection) = "ais/connection/${connection.id}"
private fun modelRoute(connection: Connection) = "ais/model/${connection.id}"
private const val ADDRESSES = "addresses"
private const val FILE = "file"
private const val SEVERAL = "several"
private fun originalRoute(file: String, several: Boolean = false) = "original/$file/$several"
private const val SLEEP_DATA = "sleep/data"

/** [destination] vient d'une notification ou d'un widget ; [onOpened] confirme qu'elle a été suivie. */
@Composable
fun PixelYearApp(destination: Destination?, onOpened: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val today by remember { app.days }.collectAsStateWithLifecycle(app.today())
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Tab.TODAY.route
    // Catégorie visée par un rappel : la saisie de ce jour-là la montre, puis l'oublie.
    var focus by remember { mutableStateOf<Destination.RateCategory?>(null) }
    // Période à montrer dans l'année, puis oubliée.
    var shownPeriod by rememberSaveable { mutableStateOf<Long?>(null) }
    // Tag à montrer dans une année, puis oublié.
    var shownTag by remember { mutableStateOf<TagInYear?>(null) }
    var handed by remember { mutableStateOf<HandedDraft?>(null) }
    fun focusOn(date: LocalDate) = focus?.takeIf { it.date == date }?.categoryId

    // Un mois a pu finir depuis la dernière ouverture, ou finir maintenant.
    LaunchedEffect(today) { app.recaps.check() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // Les écrans ouverts depuis un onglet prennent toute la place.
            if (Tab.entries.any { it.route == currentRoute }) {
                Column {
                    FreshRecapCard({ navController.navigate(storiesRoute(it)) }) { navController.navigate(RECAPS) }
                    TabBar(currentRoute, navController::openTab)
                }
            }
        },
    ) { padding ->
        NavHost(
            navController,
            startDestination = Tab.TODAY.route,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            fun pickPlace(target: PlaceTarget) = navController.navigate(pickPlaceRoute(target))
            fun applyPlace(place: Place) = navController.navigate(applyPlaceRoute(place))
            composable(Tab.TODAY.route) {
                TodayScreen(
                    today = today,
                    onOpenMoment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onOpenDay = { navController.navigate(dayRoute(it)) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, today)) },
                    onOpenPeriodPhoto = { period, index -> navController.navigate(periodPhotoRoute(period, index)) },
                    onSelectPeriodPhoto = { period, index -> navController.navigate(allPeriodPhotosRoute(period, index)) },
                    photos = { DayPhotosOf(it, navController) },
                    onPickPlace = ::pickPlace,
                    onApplyPlace = ::applyPlace,
                    focusOn = ::focusOn,
                    onFocused = { focus = null },
                    // Celle d'une journée passée s'ouvre dans son propre écran.
                    handed = handed?.takeIf { it.date == today && it.moment == null },
                    onHandedTaken = { handed = null },
                    onCompletePhotos = { navController.navigate(COMPLETE_PHOTOS) },
                )
            }
            // Une journée notée se relit d'abord ; les autres s'ouvrent directement pour être notées.
            fun open(date: LocalDate, rated: Boolean) = navController.navigate(if (rated) detailRoute(date) else dayRoute(date))
            composable(Tab.YEAR.route) {
                YearScreen(
                    today = today,
                    onOpen = ::open,
                    onOpenPeriod = { navController.navigate(periodRoute(it.period.id, it.period.start)) },
                    onNewPeriod = { start, end -> navController.navigate(periodRoute(0, start, end)) },
                    onListPeriods = { navController.navigate(PERIODS) },
                    onListTags = { navController.navigate(TAGS) },
                    onOpenTag = { navController.navigate(tagRoute(it)) },
                    onOpenRecap = { navController.navigate(storiesRoute(it)) },
                    onListRecaps = { navController.navigate(RECAPS) },
                    onOpenMap = { navController.navigate(MAP) },
                    show = shownPeriod,
                    showTag = shownTag,
                    onShown = {
                        shownPeriod = null
                        shownTag = null
                    },
                )
            }
            composable(Tab.MEMORABLE.route) {
                MemorableScreen(
                    today = today,
                    onOpen = ::open,
                    onOpenMoment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    onOpenPeriod = {
                        shownPeriod = it
                        navController.showTab(Tab.YEAR)
                    },
                    onSettings = { navController.navigate(SETTINGS) },
                )
            }
            composable(PERIODS) { entry ->
                PeriodListScreen(
                    today = today,
                    // L'année est juste dessous : elle garde la vue choisie.
                    onShow = {
                        shownPeriod = it
                        navController.closeScreen(entry)
                    },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable(RECAPS) { entry -> RecapListScreen(today, { navController.navigate(storiesRoute(it)) }) { navController.closeScreen(entry) } }
            composable("recap/{$YEAR}") { entry ->
                RecapScreen(
                    year = checkNotNull(entry.arguments?.getString(YEAR)).toInt(),
                    today = today,
                    onOpenDay = ::open,
                    onOpenPeriod = { navController.navigate(periodRoute(it.period.id, it.period.start)) },
                    onOpenTag = { navController.navigate(tagRoute(it)) },
                    onStories = { navController.navigate(storiesRoute(RecapScope.Year(checkNotNull(entry.arguments?.getString(YEAR)).toInt()))) },
                    onReport = { navController.navigate(reportRoute(RecapScope.Year(checkNotNull(entry.arguments?.getString(YEAR)).toInt()))) },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("stories/{$ABOUT}/{$MODE}") { entry ->
                val about = aboutOf(entry)
                StoryScreen(
                    about, today, StoryMode.valueOf(checkNotNull(entry.arguments?.getString(MODE))),
                    StoryLinks(
                        onOpenDay = ::open,
                        onPage = (about as? RecapScope.Year)?.let { { navController.showRecap(it.year, entry) } },
                        onEdit = { navController.navigate(reportRoute(about)) },
                        onSetUp = { navController.navigate(AIS) },
                        onPreparePhone = { navController.navigate(WRITER) },
                        onClose = { navController.closeScreen(entry) },
                    ),
                )
            }
            composable("report/{$ABOUT}") { entry ->
                val about = aboutOf(entry)
                ReportScreen(
                    about, today,
                    onPrepare = { navController.navigate(WRITER) },
                    onSetUp = { navController.navigate(AIS) },
                    onRecap = (about as? RecapScope.Year)?.let { { navController.showRecap(it.year, entry) } },
                    onBack = { navController.closeScreen(entry) },
                    // Les stories d'où l'on vient, ou de nouvelles.
                    onKept = { navController.navigate(storiesRoute(about, StoryMode.AI)) { popUpTo(storiesRoute(about)) { inclusive = true } } },
                )
            }
            composable(MAP) { entry ->
                val links = MapLinks(
                    day = ::open,
                    moment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    period = { navController.navigate(periodRoute(it.period.id, it.period.start)) },
                    media = { media ->
                        val (period, date) = media.period to media.date
                        if (period != null) navController.navigate(periodPhotoRoute(period, media.index)) else if (date != null) navController.navigate(photoRoute(date, media.index))
                    },
                    apply = ::applyPlace,
                    background = { navController.navigate(MAP_BACKGROUND) },
                )
                MapScreen(today, links) { navController.closeScreen(entry) }
            }
            composable(MAP_BACKGROUND) { entry -> MapBackgroundScreen { navController.closeScreen(entry) } }
            composable("place/{$DATE}/{$MOMENT}") { entry ->
                val moment = checkNotNull(entry.arguments?.getString(MOMENT)).toLong().takeIf { it != NONE.toLong() }
                PickPlaceScreen(PlaceTarget(entry.date(), moment)) { navController.closeScreen(entry) }
            }
            composable("apply-place/{$LATITUDE}/{$LONGITUDE}") { entry ->
                val (latitude, longitude) = listOf(LATITUDE, LONGITUDE).map { checkNotNull(entry.arguments?.getString(it)).toDouble() }
                ApplyPlaceScreen(Place(latitude, longitude), today) { navController.closeScreen(entry) }
            }
            composable(TAGS) { entry -> TagListScreen({ navController.navigate(tagRoute(it)) }, { navController.navigate(TAG_ALL) }) { navController.closeScreen(entry) } }
            composable(TAG_ALL) { entry -> TagPassScreen({ navController.navigate(AI) { launchSingleTop = true } }) { navController.closeScreen(entry) } }
            composable("tag/{$TAG}") { entry ->
                TagScreen(
                    id = checkNotNull(entry.arguments?.getString(TAG)).toLong(),
                    today = today,
                    onOpenDay = ::open,
                    onOpenPeriod = { navController.navigate(periodRoute(it.period.id, it.period.start)) },
                    onShowInYear = {
                        shownTag = TagInYear(checkNotNull(entry.arguments?.getString(TAG)).toLong(), it)
                        navController.showTab(Tab.YEAR)
                    },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable(SETTINGS) { entry ->
                SettingsScreen(
                    onOpenSleep = { navController.navigate(SLEEP) },
                    onOpenAi = { navController.navigate(AI) },
                    onOpenAis = { navController.navigate(AIS) },
                    onOpenAddresses = { navController.navigate(ADDRESSES) },
                    onCompletePhotos = { navController.navigate(COMPLETE_PHOTOS) },
                ) { navController.closeScreen(entry) }
            }
            composable(COMPLETE_PHOTOS) { entry ->
                CompletePhotosScreen(today, { navController.navigate(originalRoute(it, several = true)) }) { navController.closeScreen(entry) }
            }
            composable("original/{$FILE}/{$SEVERAL}") { entry ->
                val several = entry.arguments?.getString(SEVERAL).toBoolean()
                PickOriginalScreen(checkNotNull(entry.arguments?.getString(FILE)), several, today) { navController.closeScreen(entry) }
            }
            composable(AI) { entry -> AiScreen({ navController.navigate(TAG_ALL) { launchSingleTop = true } }) { navController.closeScreen(entry) } }
            composable(WRITER) { entry -> WriterScreen { navController.closeScreen(entry) } }
            composable(AIS) { entry ->
                AisScreen(
                    onConsent = { navController.navigate(CONSENT) },
                    onSent = { navController.navigate(SENT) },
                    onOpenPhone = { navController.navigate(WRITER) },
                    onAdd = { navController.navigate(PROVIDERS) },
                    onOpen = { navController.navigate(connectionRoute(it)) },
                    onPickModel = { navController.navigate(modelRoute(it)) },
                ) { navController.closeScreen(entry) }
            }
            composable(PROVIDERS) { entry -> ProvidersScreen({ navController.navigate(newConnectionRoute(it)) }) { navController.closeScreen(entry) } }
            composable("ais/new/{$PROVIDER}") { entry ->
                // La connexion ajoutée remplace le formulaire : revenir ramène à la liste.
                NewConnectionScreen(
                    Provider.valueOf(checkNotNull(entry.arguments?.getString(PROVIDER))),
                    { navController.navigate(connectionRoute(it)) { popUpTo(PROVIDERS) { inclusive = true } } },
                ) { navController.closeScreen(entry) }
            }
            composable(CONSENT) { entry -> ConsentScreen(today) { navController.closeScreen(entry) } }
            composable(SENT) { entry -> SentScreen { navController.closeScreen(entry) } }
            composable("ais/connection/{$CONNECTION}") { entry ->
                ConnectionScreen(checkNotNull(entry.arguments?.getString(CONNECTION)), { navController.navigate(modelRoute(it)) }, { navController.navigate(CONSENT) }) { navController.closeScreen(entry) }
            }
            composable("ais/model/{$CONNECTION}") { entry -> ModelScreen(checkNotNull(entry.arguments?.getString(CONNECTION))) { navController.closeScreen(entry) } }
            composable(ADDRESSES) { entry -> AddressFilesScreen { navController.closeScreen(entry) } }
            composable(SLEEP) { entry ->
                SleepScreen(onOpenData = { navController.navigate(SLEEP_DATA) }) { navController.closeScreen(entry) }
            }
            composable(SLEEP_DATA) { entry -> SleepDataScreen { navController.closeScreen(entry) } }
            composable("detail/{$DATE}") { entry ->
                DayDetailScreen(
                    model = dayViewModel(entry.date()),
                    onEdit = { navController.navigate(dayRoute(entry.date())) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, entry.date())) },
                    onOpenPeriodPhoto = { period, index -> navController.navigate(periodPhotoRoute(period, index)) },
                    onSelectPeriodPhoto = { period, index -> navController.navigate(allPeriodPhotosRoute(period, index)) },
                    photos = { DayPhotosOf(entry.date(), navController) },
                    onOpenTag = { navController.navigate(tagRoute(it)) },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("day/{$DATE}") { entry ->
                DayEditorScreen(
                    model = dayViewModel(entry.date()),
                    onOpenMoment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, entry.date())) },
                    onOpenPeriodPhoto = { period, index -> navController.navigate(periodPhotoRoute(period, index)) },
                    onSelectPeriodPhoto = { period, index -> navController.navigate(allPeriodPhotosRoute(period, index)) },
                    photos = { DayPhotosOf(it, navController) },
                    onPickPlace = ::pickPlace,
                    onApplyPlace = ::applyPlace,
                    focusCategory = focusOn(entry.date()),
                    onFocused = { focus = null },
                    handed = handed?.takeIf { it.date != today && it.moment == null },
                    onHandedTaken = { handed = null },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("moment/{$DATE}/{$MOMENT}") { entry ->
                val id = checkNotNull(entry.arguments?.getString(MOMENT)).toLong()
                MomentEditorScreen(
                    model = momentViewModel(entry.date(), id),
                    onPickPlace = ::pickPlace,
                    photos = { MomentPhotosOf(entry.date(), id, navController) },
                    onAddPhotos = { saved ->
                        // Fermé pendant l'enregistrement : ne rien rouvrir par-dessus l'écran où l'on est revenu.
                        if (navController.currentBackStackEntry?.id != entry.id) return@MomentEditorScreen
                        // Le moment enregistré remplace la saisie vide, et attend sous le choix des photos.
                        navController.navigate(momentRoute(entry.date(), saved)) { popUpTo(entry.destination.id) { inclusive = true } }
                        navController.navigate(momentPhotosRoute(entry.date(), saved))
                    },
                    handed = handed?.takeIf { it.moment != null },
                    onHandedTaken = { handed = null },
                ) { navController.closeScreen(entry) }
            }
            composable("moment-photos/{$DATE}/{$MOMENT}") { entry ->
                PhotoPickScreen(momentPhotoViewModel(entry.date(), entry.moment()), entry.date().fullLabel()) { navController.closeScreen(entry) }
            }
            composable("moment-photo/{$DATE}/{$MOMENT}/{$PHOTO}") { entry ->
                PhotoScreen(momentPhotoViewModel(entry.date(), entry.moment()), entry.date().fullLabel(), entry.index(), { navController.navigate(originalRoute(it)) }) {
                    navController.closeScreen(entry)
                }
            }
            composable("all-moment-photos/{$DATE}/{$MOMENT}/{$PHOTO}") { entry ->
                PhotoGridScreen(
                    momentPhotoViewModel(entry.date(), entry.moment()), entry.date().fullLabel(), entry.selected(),
                    { navController.navigate(momentPhotoRoute(entry.date(), entry.moment(), it)) },
                ) { navController.closeScreen(entry) }
            }
            composable(FORM) { entry ->
                val form = periodViewModel(entry.period(), entry.date(), entry.end())
                PeriodScreen(
                    model = form,
                    today = today,
                    onChangeDays = { start, end -> navController.navigate(daysRoute(start, end)) },
                    photos = {
                        form.WithPhotos(today) { model, _ ->
                            PhotoSection(
                                model = model,
                                onAdd = { navController.navigate(FORM_PHOTOS) },
                                onOpen = { navController.navigate(formPhotoRoute(it)) },
                                onAll = { navController.navigate(allFormPhotosRoute(it)) },
                            )
                        }
                    },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("photos/{$DATE}") { entry ->
                PhotoPickScreen(dayPhotoViewModel(entry.date()), entry.date().fullLabel()) { navController.closeScreen(entry) }
            }
            composable("photo/{$DATE}/{$PHOTO}") { entry ->
                PhotoScreen(dayPhotoViewModel(entry.date()), entry.date().fullLabel(), entry.index(), { navController.navigate(originalRoute(it)) }) { navController.closeScreen(entry) }
            }
            composable("period-photo/{$PERIOD}/{$DATE}/{$END}/{$PHOTO}") { entry ->
                val model = photoViewModel("period") { PeriodPhotoSource(it, entry.period(), entry.date(), entry.end()) }
                PhotoScreen(model, rangeLabel(entry.date(), entry.end(), today.year), entry.index(), { navController.navigate(originalRoute(it)) }) { navController.closeScreen(entry) }
            }
            composable("all-photos/{$DATE}/{$PHOTO}") { entry ->
                PhotoGridScreen(dayPhotoViewModel(entry.date()), entry.date().fullLabel(), entry.selected(), { navController.navigate(photoRoute(entry.date(), it)) }) {
                    navController.closeScreen(entry)
                }
            }
            composable("all-period-photos/{$PERIOD}/{$DATE}/{$END}/{$PHOTO}") { entry ->
                val model = photoViewModel("period") { PeriodPhotoSource(it, entry.period(), entry.date(), entry.end()) }
                PhotoGridScreen(
                    model, rangeLabel(entry.date(), entry.end(), today.year), entry.selected(),
                    { navController.navigate("period-photo/${entry.period()}/${entry.date()}/${entry.end()}/$it") },
                ) { navController.closeScreen(entry) }
            }
            // Photos d'une période en cours de saisie, qui attend dessous.
            composable(FORM_PHOTOS) { entry ->
                val form = navController.formBelow(entry) ?: return@composable
                form.WithPhotos(today) { model, title -> PhotoPickScreen(model, title) { navController.closeScreen(entry) } }
            }
            composable("form-photo/{$PHOTO}") { entry ->
                val form = navController.formBelow(entry) ?: return@composable
                form.WithPhotos(today) { model, title -> PhotoScreen(model, title, entry.index(), { navController.navigate(originalRoute(it)) }) { navController.closeScreen(entry) } }
            }
            composable("all-form-photos/{$PHOTO}") { entry ->
                val form = navController.formBelow(entry) ?: return@composable
                form.WithPhotos(today) { model, title ->
                    PhotoGridScreen(model, title, entry.selected(), { navController.navigate(formPhotoRoute(it)) }) { navController.closeScreen(entry) }
                }
            }
            // Les pixels de l'année, par-dessus la saisie d'une période qui attend ses nouveaux jours.
            composable("days/{$DATE}/{$END}") { entry ->
                val form = navController.formBelow(entry) ?: return@composable
                YearScreen(
                    today = today,
                    onOpen = { _, _ -> },
                    onOpenPeriod = {},
                    onNewPeriod = { _, _ -> },
                    onListPeriods = {},
                    onListTags = {},
                    onOpenTag = {},
                    onOpenRecap = {},
                    onListRecaps = {},
                    onOpenMap = {},
                    change = DaysToChange(DaySelection(entry.date(), entry.end())) { days ->
                        if (navController.currentBackStackEntry?.id == entry.id) {
                            days?.let { form.setDays(it.start, it.end) }
                            navController.popBackStack()
                        }
                    },
                )
            }
            composable("closing/{$DATE}") { entry ->
                // Même brouillon que l'écran d'où l'on vient : une raison déjà écrite suit.
                val opener = remember(entry) { navController.previousBackStackEntry ?: entry }
                ClosingScreen(dayViewModel(entry.date(), opener)) { navController.closeScreen(entry) }
            }
        }
    }

    LaunchedEffect(destination) {
        when (destination) {
            null -> return@LaunchedEffect
            Destination.Today -> navController.showTab(Tab.TODAY)
            Destination.Year -> navController.showTab(Tab.YEAR)
            Destination.Memorable -> navController.showTab(Tab.MEMORABLE)
            is Destination.Rate -> {
                val taken = app.handedDraft?.also { handed = it }
                app.handedDraft = null
                navController.rate(destination.date, today)
                if (taken?.moment != null) navController.navigate(momentRoute(taken.date, 0)) { launchSingleTop = true }
            }
            is Destination.RateCategory -> {
                focus = destination
                navController.rate(destination.date, today)
            }
            Destination.Recaps -> {
                navController.showTab(Tab.YEAR)
                navController.navigate(RECAPS) { launchSingleTop = true }
            }
            is Destination.Recap -> {
                // La carte dirait la même chose au retour.
                app.recaps.dismiss()
                navController.showTab(Tab.YEAR)
                navController.navigate(storiesRoute(destination.about)) { launchSingleTop = true }
            }
            is Destination.Report -> {
                navController.showTab(Tab.YEAR)
                navController.navigate(reportRoute(destination.about)) { launchSingleTop = true }
            }
            is Destination.Period -> {
                shownPeriod = destination.id
                navController.showTab(Tab.YEAR)
            }
            is Destination.Read -> {
                navController.showTab(Tab.MEMORABLE)
                navController.navigate(detailRoute(destination.date)) { launchSingleTop = true }
            }
        }
        onOpened()
    }
}

@Composable
private fun DayPhotosOf(date: LocalDate, navController: NavController) = PhotoSection(
    model = dayPhotoViewModel(date),
    onAdd = { navController.navigate(photosRoute(date)) },
    onOpen = { navController.navigate(photoRoute(date, it)) },
    onAll = { navController.navigate(allPhotosRoute(date, it)) },
)

@Composable
private fun MomentPhotosOf(date: LocalDate, id: Long, navController: NavController) = PhotoSection(
    model = momentPhotoViewModel(date, id),
    onAdd = { navController.navigate(momentPhotosRoute(date, id)) },
    onOpen = { navController.navigate(momentPhotoRoute(date, id, it)) },
    onAll = { navController.navigate("all-moment-photos/$date/$id/${it ?: NONE}") },
)

/** La saisie d'une période sur laquelle [entry] s'est ouvert, ou nul pendant sa fermeture. */
@Composable
private fun NavController.formBelow(entry: NavBackStackEntry): PeriodViewModel? {
    // Une image ouverte depuis la grille a deux écrans sous elle.
    val opener = remember(entry) { formEntry() } ?: return null
    return periodViewModel(opener.period(), opener.date(), opener.end(), opener)
}

/** Les photos de cette saisie et ses dates. Rien tant qu'elle n'est pas lue. */
@Composable
private fun PeriodViewModel.WithPhotos(today: LocalDate, content: @Composable (PhotoViewModel, title: String) -> Unit) {
    val current = form ?: return
    // Des jours changés entre-temps donnent d'autres propositions.
    val model = photoViewModel("form-${current.start}-${current.end}") { photoSource() }
    content(model, rangeLabel(current.start, current.end, today.year))
}

/** L'écran de saisie d'une période, sous les écrans ouverts depuis lui. */
private fun NavController.formEntry(): NavBackStackEntry? = try {
    getBackStackEntry(FORM)
} catch (_: IllegalArgumentException) {
    null
}

private fun NavBackStackEntry.moment(): Long = checkNotNull(arguments?.getString(MOMENT)).toLong()
private fun NavBackStackEntry.index(): Int = checkNotNull(arguments?.getString(PHOTO)).toInt()
private fun NavBackStackEntry.selected(): Int? = index().takeIf { it != NONE }
private fun NavBackStackEntry.date(): LocalDate = LocalDate.parse(checkNotNull(arguments?.getString(DATE)))
private fun NavBackStackEntry.end(): LocalDate = LocalDate.parse(checkNotNull(arguments?.getString(END)))
private fun NavBackStackEntry.period(): Long = checkNotNull(arguments?.getString(PERIOD)).toLong()

/** Ferme [entry] s'il est encore affiché : un double appui ne doit pas fermer l'écran d'en dessous. */
private fun NavController.closeScreen(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

/**
 * Montre [tab] lui-même, pour un lien venu de l'extérieur. openTab() rendrait l'écran laissé ouvert
 * dans cet onglet, par exemple les réglages.
 */
private fun NavController.showTab(tab: Tab) {
    popBackStack(Tab.TODAY.route, inclusive = false)
    if (tab != Tab.TODAY) navigate(tab.route) { launchSingleTop = true }
}

/** Ouvre la saisie de [date] : l'onglet Aujourd'hui, ou l'écran d'une journée passée. */
private fun NavController.rate(date: LocalDate, today: LocalDate) {
    showTab(Tab.TODAY)
    // La nuit notée au réveil peut être celle d'un jour qui n'a pas encore commencé, si la journée finit tard.
    if (date != today) navigate(dayRoute(date)) { launchSingleTop = true }
}

/** Montre [tab] comme on l'avait laissé. */
private fun NavController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    // Aujourd'hui est la racine : toujours là, jamais à rétablir. Navigation range sous son nom l'état de
    // l'onglet qu'on quitte, et rouvrirait donc cet onglet-là quand un lien l'a montré en premier.
    restoreState = tab != Tab.TODAY
}

@Composable
private fun TabBar(currentRoute: String, onSelect: (Tab) -> Unit) {
    val colors = PixelYearTheme.colors
    // Trois onglets côte à côte : au-delà de 130 %, un texte agrandi serait coupé.
    val labelSize = MaterialTheme.typography.labelSmall.fontSize *
        (1.3f / LocalDensity.current.fontScale).coerceAtMost(1f)
    Column(Modifier.navigationBarsPadding()) {
        HorizontalDivider(color = colors.line)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Tab.entries.forEach { tab ->
                val selected = tab.route == currentRoute
                val color = if (selected) colors.text else colors.mutedText
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected, role = Role.Tab) { onSelect(tab) }
                        .heightIn(min = 68.dp)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Icon(painterResource(tab.icon), contentDescription = null, Modifier.size(22.dp), tint = color)
                    Text(
                        text = stringResource(tab.label),
                        color = color,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = labelSize,
                        maxLines = 1,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}
