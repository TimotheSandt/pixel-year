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
import fr.timothesandt.pixelyear.ui.day.ClosingScreen
import fr.timothesandt.pixelyear.ui.day.DayDetailScreen
import fr.timothesandt.pixelyear.ui.day.DayEditorScreen
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.day.MomentEditorScreen
import fr.timothesandt.pixelyear.ui.day.TodayScreen
import fr.timothesandt.pixelyear.ui.day.dayViewModel
import fr.timothesandt.pixelyear.ui.day.momentViewModel
import fr.timothesandt.pixelyear.ui.memorable.MemorableScreen
import fr.timothesandt.pixelyear.ui.period.PeriodScreen
import fr.timothesandt.pixelyear.ui.period.periodViewModel
import fr.timothesandt.pixelyear.ui.photo.DayPhotos
import fr.timothesandt.pixelyear.ui.photo.PhotoPickScreen
import fr.timothesandt.pixelyear.ui.photo.PhotoScreen
import fr.timothesandt.pixelyear.ui.photo.photoViewModel
import fr.timothesandt.pixelyear.ui.settings.SettingsScreen
import fr.timothesandt.pixelyear.ui.sleep.SleepDataScreen
import fr.timothesandt.pixelyear.ui.sleep.SleepScreen
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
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
private fun closingRoute(date: LocalDate) = "closing/$date"
private const val PERIOD = "period"
private const val END = "end"
private fun periodRoute(id: Long, start: LocalDate, end: LocalDate = start) = "period/$id/$start/$end"
private const val PHOTO = "photo"
private fun photosRoute(date: LocalDate) = "photos/$date"
private fun photoRoute(date: LocalDate, id: Long) = "photo/$date/$id"
private const val SETTINGS = "settings"
private const val SLEEP = "sleep"
private const val SLEEP_DATA = "sleep/data"

/** [destination] vient d'une notification ou d'un widget ; [onOpened] confirme qu'elle a été suivie. */
@Composable
fun PixelYearApp(destination: Destination?, onOpened: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val now by app.minutes.collectAsStateWithLifecycle(app.now())
    val today = now.toLocalDate()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Tab.TODAY.route
    // Catégorie visée par un rappel : la saisie de ce jour-là la montre, puis l'oublie.
    var focus by remember { mutableStateOf<Destination.RateCategory?>(null) }
    var handed by remember { mutableStateOf<HandedDraft?>(null) }
    fun focusOn(date: LocalDate) = focus?.takeIf { it.date == date }?.categoryId

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // Les écrans ouverts depuis un onglet prennent toute la place.
            if (Tab.entries.any { it.route == currentRoute }) TabBar(currentRoute, navController::openTab)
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
            composable(Tab.TODAY.route) {
                TodayScreen(
                    today = today,
                    onOpenMoment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onOpenDay = { navController.navigate(dayRoute(it)) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, today)) },
                    photos = { DayPhotosOf(it, navController) },
                    focusOn = ::focusOn,
                    onFocused = { focus = null },
                    // Celle d'une journée passée s'ouvre dans son propre écran.
                    handed = handed?.takeIf { it.date == today },
                    onHandedTaken = { handed = null },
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
                )
            }
            composable(Tab.MEMORABLE.route) {
                MemorableScreen(today, ::open, onSettings = { navController.navigate(SETTINGS) })
            }
            composable(SETTINGS) { entry ->
                SettingsScreen(onOpenSleep = { navController.navigate(SLEEP) }) { navController.closeScreen(entry) }
            }
            composable(SLEEP) { entry ->
                SleepScreen(onOpenData = { navController.navigate(SLEEP_DATA) }) { navController.closeScreen(entry) }
            }
            composable(SLEEP_DATA) { entry -> SleepDataScreen { navController.closeScreen(entry) } }
            composable("detail/{$DATE}") { entry ->
                DayDetailScreen(
                    model = dayViewModel(entry.date()),
                    onEdit = { navController.navigate(dayRoute(entry.date())) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, entry.date())) },
                    photos = { DayPhotosOf(entry.date(), navController) },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("day/{$DATE}") { entry ->
                DayEditorScreen(
                    model = dayViewModel(entry.date()),
                    onOpenMoment = { date, id -> navController.navigate(momentRoute(date, id)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onOpenPeriod = { navController.navigate(periodRoute(it, entry.date())) },
                    photos = { DayPhotosOf(it, navController) },
                    focusCategory = focusOn(entry.date()),
                    onFocused = { focus = null },
                    handed = handed?.takeIf { it.date != today },
                    onHandedTaken = { handed = null },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("moment/{$DATE}/{$MOMENT}") { entry ->
                val id = checkNotNull(entry.arguments?.getString(MOMENT)).toLong()
                MomentEditorScreen(momentViewModel(entry.date(), id)) { navController.closeScreen(entry) }
            }
            composable("period/{$PERIOD}/{$DATE}/{$END}") { entry ->
                val end = LocalDate.parse(checkNotNull(entry.arguments?.getString(END)))
                val id = checkNotNull(entry.arguments?.getString(PERIOD)).toLong()
                PeriodScreen(
                    model = periodViewModel(id, entry.date(), end),
                    today = today,
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("photos/{$DATE}") { entry ->
                PhotoPickScreen(photoViewModel(entry.date())) { navController.closeScreen(entry) }
            }
            composable("photo/{$DATE}/{$PHOTO}") { entry ->
                val id = checkNotNull(entry.arguments?.getString(PHOTO)).toLong()
                PhotoScreen(photoViewModel(entry.date()), id) { navController.closeScreen(entry) }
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
                app.handedDraft?.let { handed = it }
                app.handedDraft = null
                navController.rate(destination.date, today)
            }
            is Destination.RateCategory -> {
                focus = destination
                navController.rate(destination.date, today)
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
private fun DayPhotosOf(date: LocalDate, navController: NavController) = DayPhotos(
    model = photoViewModel(date),
    onAdd = { navController.navigate(photosRoute(date)) },
    onOpen = { navController.navigate(photoRoute(date, it.id)) },
)

private fun NavBackStackEntry.date(): LocalDate = LocalDate.parse(checkNotNull(arguments?.getString(DATE)))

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
    if (date < today) navigate(dayRoute(date)) { launchSingleTop = true }
}

private fun NavController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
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
