package com.stockregister.app.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.stockregister.app.BuildConfig
import com.stockregister.app.R
import com.stockregister.app.data.Location
import com.stockregister.app.data.MasterError
import com.stockregister.app.data.MasterResult
import com.stockregister.app.data.Setting
import com.stockregister.app.stock.Reconciler
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.stock.LocationDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Link(label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}

@Composable
fun SettingsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val settings by remember { graph.db.master().settings() }.collectAsState(emptyList())
    val theme = settings.firstOrNull { it.key == "theme" }?.value ?: "system"
    val language = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')
    var checkResult by remember { mutableStateOf<Int?>(null) }

    Page(stringResource(R.string.settings)) {
        SectionCard(stringResource(R.string.set_general)) {
            Picker(
                stringResource(R.string.set_language),
                listOf("" to stringResource(R.string.lang_system), "en" to "English", "hi" to "हिन्दी"),
                language,
                { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) },
            )
            Picker(
                stringResource(R.string.set_theme),
                listOf("system" to stringResource(R.string.theme_system), "light" to stringResource(R.string.theme_light),
                    "dark" to stringResource(R.string.theme_dark)),
                theme,
                { scope.launch { graph.db.master().putSetting(Setting("theme", it)) } },
            )
        }
        SectionCard(stringResource(R.string.set_stock)) {
            Link(stringResource(R.string.set_locations)) { nav.navigate("locations") }
            Link(stringResource(R.string.set_units)) { nav.navigate("units") }
            Link(stringResource(R.string.stock_count)) { nav.navigate("count") }
            Link(stringResource(R.string.history)) { nav.navigate("history") }
        }
        ReminderSection()
        SectionCard(stringResource(R.string.set_labels)) {
            Picker(
                stringResource(R.string.set_printer), listOf("TSPL" to "TSPL", "ESCPOS" to "ESC/POS"),
                settings.firstOrNull { it.key == "printer" }?.value ?: "TSPL",
                { scope.launch { graph.db.master().putSetting(Setting("printer", it)) } },
            )
        }
        SectionCard(stringResource(R.string.set_data)) {
            DataSection { label, click -> Link(label, click) }
            Link(stringResource(R.string.set_check)) { scope.launch { checkResult = withContext(Dispatchers.Default) { Reconciler.mismatches(graph.db) } } }
            checkResult?.let {
                Text(if (it == 0) stringResource(R.string.check_ok) else stringResource(R.string.check_bad, it))
            }
        }
        SectionCard(stringResource(R.string.set_about)) {
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME))
            Text(stringResource(R.string.about_offline))
            Link(stringResource(R.string.set_licences)) { nav.navigate("licences") }
        }
    }
}

@Composable
fun LocationsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<Location?>(null) }
    Page(stringResource(R.string.set_locations), onBack = { nav.popBackStack() }) {
        BigButton(stringResource(R.string.new_location), { editing = Location("", "") })
        locations.forEach { location -> Link(location.name) { editing = location } }
    }
    editing?.let { LocationDialog(it, onDismiss = { editing = null }) { editing = null } }
}

@Composable
fun UnitsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val units by remember { graph.db.master().units() }.collectAsState(emptyList())
    var code by remember { mutableStateOf("") }
    var decimals by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<MasterError?>(null) }
    Page(stringResource(R.string.set_units), onBack = { nav.popBackStack() }) {
        Field(code, { code = it; error = null }, stringResource(R.string.unit_code))
        Row {
            Checkbox(decimals, { decimals = it })
            Text(stringResource(R.string.unit_decimals), Modifier.padding(top = 12.dp))
        }
        ErrorText(error?.let { masterErrorText(it) })
        BigButton(stringResource(R.string.add), {
            scope.launch {
                when (val r = graph.master.addUnit(code, decimals)) {
                    is MasterResult.Saved -> code = ""
                    is MasterResult.Failed -> error = r.error
                }
            }
        })
        SectionCard {
            units.forEach { KeyValue(it.code, if (it.allowsDecimal) "0.000" else "0") }
        }
    }
}

@Composable
fun LicencesScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    val text = remember {
        listOf("licences/THIRD_PARTY.txt", "licences/OFL-NotoFonts.txt")
            .joinToString("\n\n") { context.assets.open(it).bufferedReader().use { reader -> reader.readText() } }
    }
    Page(stringResource(R.string.set_licences), onBack = { nav.popBackStack() }) {
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
