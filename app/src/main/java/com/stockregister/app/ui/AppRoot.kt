package com.stockregister.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import com.stockregister.app.ui.components.DiscardDialog
import com.stockregister.app.ui.components.LocalUnsaved
import com.stockregister.app.ui.components.Unsaved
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
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.NavHostController
import androidx.navigation.navArgument
import com.stockregister.app.AppGraph
import com.stockregister.app.data.OpType
import com.stockregister.app.report.ReportType
import com.stockregister.app.ui.count.CountHome
import com.stockregister.app.ui.reports.ReportScreen
import com.stockregister.app.ui.reports.ReportsHome
import com.stockregister.app.ui.count.CountScreen
import com.stockregister.app.ui.qr.BulkScreen
import com.stockregister.app.ui.qr.LabelEditor
import com.stockregister.app.ui.qr.QrHome
import com.stockregister.app.ui.qr.TargetScreen
import com.stockregister.app.ui.scan.ResultScreen
import com.stockregister.app.ui.scan.ScanScreen
import com.stockregister.app.ui.settings.ImportScreen
import com.stockregister.app.ui.history.HistoryScreen
import com.stockregister.app.ui.history.OpScreen
import com.stockregister.app.ui.home.HomeScreen
import com.stockregister.app.ui.inventory.InventoryScreen
import com.stockregister.app.ui.inventory.ItemForm
import com.stockregister.app.ui.inventory.ItemScreen
import com.stockregister.app.ui.settings.LicencesScreen
import com.stockregister.app.ui.settings.LocationsScreen
import com.stockregister.app.ui.settings.SettingsScreen
import com.stockregister.app.ui.settings.UnitsScreen
import com.stockregister.app.ui.stock.MoveScreen
import com.stockregister.app.ui.stock.ReceiveScreen
import kotlinx.coroutines.launch

enum class Tab(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME("home", R.string.tab_home, R.drawable.ic_home),
    INVENTORY("inventory", R.string.tab_inventory, R.drawable.ic_inventory),
    SCAN("scan", R.string.tab_scan, R.drawable.ic_scan),
    QR("qr", R.string.tab_qr, R.drawable.ic_qr),
    REPORTS("reports", R.string.tab_reports, R.drawable.ic_reports),
    SETTINGS("settings", R.string.settings, R.drawable.ic_settings),
}

/**
 * Switches bottom tab. A tab that is already open returns to its first page. Otherwise its last state comes
 * back, unless [fresh] asks for the first page.
 */
fun NavHostController.openTab(tab: Tab, fresh: Boolean = false) {
    if (currentDestination?.route == tab.route) return
    // Home is always at the bottom of the stack; leaving through it still saves the tab being left.
    if (popBackStack(tab.route, inclusive = false, saveState = tab == Tab.HOME)) return
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = !fresh }
        launchSingleTop = true
        restoreState = !fresh
    }
}

@Composable
fun AppRoot(graph: AppGraph, onNavReady: (NavHostController) -> Unit = {}) {
    val nav = rememberNavController()
    LaunchedEffect(nav) { onNavReady(nav) }
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    // Pages opened from a tab keep that tab highlighted.
    var tabRoute by rememberSaveable { mutableStateOf(Tab.HOME.route) }
    LaunchedEffect(current) { if (Tab.entries.any { it.route == current }) tabRoute = current!! }
    val snackbar = remember { SnackbarHostState() }
    val message by graph.message.collectAsState()
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        graph.message.value = null
        graph.scope.launch { snackbar.showSnackbar(text) }
    }

    val unsaved = remember { Unsaved() }
    var leavingTo by remember { mutableStateOf<Tab?>(null) }
    fun open(tab: Tab) {
        tabRoute = tab.route
        nav.openTab(tab)
    }
    leavingTo?.let { tab ->
        DiscardDialog({
            leavingTo = null
            nav.popBackStack()
            open(tab)
        }) { leavingTo = null }
    }

    CompositionLocalProvider(LocalGraph provides graph, LocalNav provides nav, LocalUnsaved provides unsaved) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    // Six labels cannot grow without limit; the full name is still read aloud.
                    val density = LocalDensity.current
                    val labels = Density(density.density, density.fontScale.coerceAtMost(1f))
                    Tab.entries.forEach { tab ->
                        val name = stringResource(tab.label)
                        NavigationBarItem(
                            modifier = Modifier.testTag("tab_${tab.route}"),
                            selected = tabRoute == tab.route,
                            onClick = { if (unsaved.dirty) leavingTo = tab else open(tab) },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = {
                                CompositionLocalProvider(LocalDensity provides labels) {
                                    Text(
                                        name, Modifier.semantics { contentDescription = name }, maxLines = 1, softWrap = false,
                                        overflow = TextOverflow.Ellipsis, fontSize = 11.sp, letterSpacing = 0.sp, textAlign = TextAlign.Center,
                                    )
                                }
                            },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = Tab.HOME.route, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
                composable(Tab.HOME.route) { HomeScreen() }
                composable(Tab.INVENTORY.route) { InventoryScreen() }
                composable(Tab.SCAN.route) { ScanScreen() }
                composable(Tab.QR.route) { QrHome() }
                composable(Tab.REPORTS.route) { ReportsHome() }
                composable("report/{type}") { ReportScreen(ReportType.valueOf(it.arguments!!.getString("type")!!)) }
                composable(Tab.SETTINGS.route) { SettingsScreen() }
                composable("item/{id}") { ItemScreen(it.arguments!!.getString("id")!!) }
                composable(
                    "itemForm?id={id}&name={name}&unit={unit}",
                    listOf("id", "name", "unit").map { name -> navArgument(name) { nullable = true } },
                ) { ItemForm(it.arguments?.getString("id"), it.arguments?.getString("name"), it.arguments?.getString("unit")) }
                composable("result") { ResultScreen() }
                composable("targets/{id}") { TargetScreen(it.arguments!!.getString("id")!!) }
                composable("editor/{route}") { LabelEditor(it.arguments!!.getString("route")!!) }
                composable(
                    "receive?item={item}&batch={batch}&mfg={mfg}&expiry={expiry}&location={location}",
                    listOf("item", "batch", "mfg", "expiry", "location").map { name -> navArgument(name) { nullable = true } },
                ) {
                    val a = it.arguments
                    ReceiveScreen(a?.getString("item"), a?.getString("batch").orEmpty(), a?.getString("mfg").orEmpty(), a?.getString("expiry").orEmpty(),
                        a?.getString("location").orEmpty())
                }
                composable("move/{type}/{id}?scope={scope}", listOf(navArgument("scope") { defaultValue = "" })) {
                    MoveScreen(OpType.valueOf(it.arguments!!.getString("type")!!), it.arguments!!.getString("id")!!, it.arguments?.getString("scope").orEmpty())
                }
                composable("history?item={item}&type={type}", listOf("item", "type").map { name -> navArgument(name) { defaultValue = "" } }) {
                    HistoryScreen(it.arguments?.getString("item").orEmpty(), it.arguments?.getString("type").orEmpty())
                }
                composable("op/{id}") { OpScreen(it.arguments!!.getString("id")!!) }
                composable("count") { CountHome() }
                composable("countScan/{id}") { entry -> ScanScreen(countSession = entry.arguments!!.getString("id")!!) }
                composable("bulk") { BulkScreen() }
                composable("count/{id}") { CountScreen(it.arguments!!.getString("id")!!) }
                composable("locations") { LocationsScreen() }
                composable("units") { UnitsScreen() }
                composable("import") { ImportScreen() }
                composable("licences") { LicencesScreen() }
            }
        }
    }
}
