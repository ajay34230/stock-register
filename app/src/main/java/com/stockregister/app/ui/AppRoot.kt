package com.stockregister.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.stockregister.app.R

enum class Tab(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME("home", R.string.tab_home, R.drawable.ic_home),
    INVENTORY("inventory", R.string.tab_inventory, R.drawable.ic_inventory),
    SCAN("scan", R.string.tab_scan, R.drawable.ic_scan),
    QR("qr", R.string.tab_qr, R.drawable.ic_qr),
    REPORTS("reports", R.string.tab_reports, R.drawable.ic_reports),
    SETTINGS("settings", R.string.settings, R.drawable.ic_settings),
}

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        modifier = Modifier.testTag("tab_${tab.route}"),
                        selected = current == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = {
                            Text(
                                stringResource(tab.label), maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis, fontSize = 11.sp, textAlign = TextAlign.Center,
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Tab.HOME.route, modifier = Modifier.padding(padding)) {
            Tab.entries.forEach { tab -> composable(tab.route) { Placeholder(tab) } }
        }
    }
}

/** Temporary body until each screen step (S4 to S10) replaces its route. */
@Composable
private fun Placeholder(tab: Tab) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(tab.label), style = MaterialTheme.typography.headlineSmall)
    }
}
