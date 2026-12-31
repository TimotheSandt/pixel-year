package fr.timothesandt.pixelyear.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import fr.timothesandt.pixelyear.ui.day.DayEditorScreen
import fr.timothesandt.pixelyear.ui.day.MomentsScreen
import fr.timothesandt.pixelyear.ui.day.TodayScreen
import fr.timothesandt.pixelyear.ui.day.dayViewModel
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

private enum class Tab(
    val route: String,
    @param:StringRes val label: Int,
    @param:StringRes val title: Int,
    @param:StringRes val upcoming: Int?,
    @param:DrawableRes val icon: Int,
) {
    TODAY("today", R.string.tab_today, R.string.tab_today, null, R.drawable.ic_today),
    YEAR("year", R.string.tab_year, R.string.tab_year, R.string.year_upcoming, R.drawable.ic_year),
    MEMORABLE(
        "memorable",
        R.string.tab_memorable,
        R.string.memorable_title,
        R.string.memorable_upcoming,
        R.drawable.ic_memorable,
    ),
}

private const val DATE = "date"
private fun dayRoute(date: LocalDate) = "day/$date"
private fun momentsRoute(date: LocalDate) = "moments/$date"
private fun closingRoute(date: LocalDate) = "closing/$date"

/** [dayToOpen] vient d'une notification ; [onDayOpened] confirme qu'elle a été suivie. */
@Composable
fun PixelYearApp(dayToOpen: LocalDate?, onDayOpened: () -> Unit) {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val now by app.minutes.collectAsStateWithLifecycle(app.now())
    val today = now.toLocalDate()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Tab.TODAY.route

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
                    onOpenMoments = { navController.navigate(momentsRoute(it)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onOpenDay = { navController.navigate(dayRoute(it)) },
                )
            }
            Tab.entries.forEach { tab ->
                if (tab.upcoming != null) composable(tab.route) { UpcomingScreen(tab.title, tab.upcoming) }
            }
            composable("day/{$DATE}") { entry ->
                DayEditorScreen(
                    model = dayViewModel(entry.date()),
                    onOpenMoments = { navController.navigate(momentsRoute(it)) },
                    onOpenClosing = { navController.navigate(closingRoute(it)) },
                    onBack = { navController.closeScreen(entry) },
                )
            }
            composable("moments/{$DATE}") { entry ->
                MomentsScreen(dayViewModel(entry.date())) { navController.closeScreen(entry) }
            }
            composable("closing/{$DATE}") { entry ->
                // Même brouillon que l'écran d'où l'on vient : une raison déjà écrite suit.
                val opener = remember(entry) { navController.previousBackStackEntry ?: entry }
                ClosingScreen(dayViewModel(entry.date(), opener)) { navController.closeScreen(entry) }
            }
        }
    }

    LaunchedEffect(dayToOpen) {
        if (dayToOpen == null) return@LaunchedEffect
        navController.openTab(Tab.TODAY)
        if (dayToOpen < today) navController.navigate(dayRoute(dayToOpen)) { launchSingleTop = true }
        onDayOpened()
    }
}

private fun NavBackStackEntry.date(): LocalDate = LocalDate.parse(checkNotNull(arguments?.getString(DATE)))

/** Ferme [entry] s'il est encore affiché : un double appui ne doit pas fermer l'écran d'en dessous. */
private fun NavController.closeScreen(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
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

/** Écran d'attente : dit ce qui viendra, sans rien simuler. */
@Composable
private fun UpcomingScreen(@StringRes title: Int, @StringRes upcoming: Int) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(stringResource(R.string.upcoming), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(upcoming),
            color = PixelYearTheme.colors.mutedText,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
