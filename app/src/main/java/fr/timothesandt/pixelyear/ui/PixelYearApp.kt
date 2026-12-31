package fr.timothesandt.pixelyear.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

private enum class Tab(
    val route: String,
    @param:StringRes val label: Int,
    @param:StringRes val title: Int,
    @param:StringRes val upcoming: Int,
    @param:DrawableRes val icon: Int,
) {
    TODAY("today", R.string.tab_today, R.string.tab_today, R.string.today_upcoming, R.drawable.ic_today),
    YEAR("year", R.string.tab_year, R.string.tab_year, R.string.year_upcoming, R.drawable.ic_year),
    MEMORABLE(
        "memorable",
        R.string.tab_memorable,
        R.string.memorable_title,
        R.string.memorable_upcoming,
        R.drawable.ic_memorable,
    ),
}

@Composable
fun PixelYearApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Tab.TODAY.route

    Scaffold(
        bottomBar = {
            TabBar(currentRoute) { tab ->
                navController.navigate(tab.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = Tab.TODAY.route, modifier = Modifier.padding(padding)) {
            Tab.entries.forEach { tab ->
                composable(tab.route) { UpcomingScreen(tab.title, tab.upcoming) }
            }
        }
    }
}

@Composable
private fun TabBar(currentRoute: String, onSelect: (Tab) -> Unit) {
    val colors = PixelYearTheme.colors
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
