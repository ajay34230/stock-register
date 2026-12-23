package com.stockregister.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.data.Setting
import com.stockregister.app.port.*
import com.stockregister.app.print.Output
import com.stockregister.app.sys.Reminders
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
const val RESTORE_RESULT = "restore_ok"

/** A restore replaces the database under the app, so the whole process starts again. */
private fun restart(context: Context, ok: Boolean) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        .putExtra(RESTORE_RESULT, ok)
    context.startActivity(intent)
    Runtime.getRuntime().exit(0)
}

private fun backupError(reason: BadBackup.Reason) = when (reason) {
    BadBackup.Reason.NOT_A_BACKUP -> R.string.bad_backup
    BadBackup.Reason.DAMAGED -> R.string.bad_damaged
    BadBackup.Reason.NEWER_VERSION -> R.string.bad_newer
    BadBackup.Reason.TOO_LARGE -> R.string.bad_large
    BadBackup.Reason.NO_SPACE -> R.string.bad_space
}

/** Backup, restore, Excel import and template entries. */
@Composable
fun DataSection(link: @Composable (String, () -> Unit) -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var staged by remember { mutableStateOf<BackupCounts?>(null) }
    var working by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.done_exported)
    val failed = stringResource(R.string.err_save)

    fun save(uri: Uri?, write: suspend (java.io.OutputStream) -> Unit) {
        if (uri == null) return
        scope.launch {
            working = true
            error = null
            runCatching { withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri, "wt")!!.use { write(it) } } }
                .onSuccess { graph.message.value = saved }
                .onFailure { if (it is BadBackup) error = backupError(it.reason) else graph.message.value = failed }
            working = false
        }
    }
    val backupTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        save(uri) { Backup(app).create(graph.db, it) }
    }
    val templateTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        save(uri) { Importer.writeTemplate(it) }
    }
    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            working = true
            error = null
            try {
                staged = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)!!.use { Backup(app).stage(it) } }
            } catch (e: BadBackup) {
                error = backupError(e.reason)
            } catch (e: Exception) {
                error = R.string.bad_backup
            }
            working = false
        }
    }

    link(stringResource(R.string.set_backup)) { backupTo.launch("stock-backup-${graph.today()}.zip") }
    Text(stringResource(R.string.backup_note), style = MaterialTheme.typography.bodySmall)
    link(stringResource(R.string.set_restore)) { restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) }
    link(stringResource(R.string.set_import)) { nav.navigate("import") }
    link(stringResource(R.string.set_template)) { templateTo.launch("stock-template.xlsx") }
    ErrorText(error?.let { stringResource(it) })
    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())

    staged?.let { counts ->
        var replacing by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!replacing) staged = null },
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                Text(
                    if (replacing) stringResource(R.string.restore_working)
                    else stringResource(R.string.restore_text, counts.items, counts.receipts, counts.movements, counts.photos),
                )
            },
            confirmButton = {
                Button({
                    replacing = true
                    Backup.restoring = true
                    graph.scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { Backup(app).apply(graph.db) }.getOrDefault(false) }
                        restart(app, ok)
                    }
                }, enabled = !replacing) { Text(stringResource(R.string.restore_do)) }
            },
            dismissButton = { TextButton({ staged = null }, enabled = !replacing) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun ReminderSection() {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val settings by remember { graph.db.master().settings() }.collectAsState(emptyList())
    fun value(key: String) = settings.firstOrNull { it.key == key }?.value
    val on = value(Reminders.ENABLED) == "on"
    val days = Reminders.days(value(Reminders.DAYS))
    var denied by remember { mutableStateOf(false) }
    val nothing = stringResource(R.string.rem_nothing)

    fun put(key: String, text: String) = scope.launch { graph.db.master().putSetting(Setting(key, text)) }
    fun enable(enabled: Boolean) {
        put(Reminders.ENABLED, if (enabled) "on" else "off")
        Reminders.schedule(app, enabled)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) enable(true) else denied = true
    }

    SectionCard(stringResource(R.string.set_reminders)) {
        Toggle(stringResource(R.string.rem_on), on) { wanted ->
            denied = false
            when {
                !wanted -> enable(false)
                Reminders.allowed(app) -> enable(true)
                Build.VERSION.SDK_INT >= 33 -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> denied = true
            }
        }
        if (denied) ErrorText(stringResource(R.string.rem_denied))
        if (on) {
            Text(stringResource(R.string.rem_expiry_days), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Reminders.choices.forEach { choice ->
                    FilterChip(choice in days, {
                        val next = if (choice in days) days - choice else days + choice
                        put(Reminders.DAYS, next.joinToString(","))
                    }, { Text(stringResource(R.string.rem_days, choice)) })
                }
            }
            Toggle(stringResource(R.string.rem_low), value(Reminders.LOW) != "off") { put(Reminders.LOW, if (it) "on" else "off") }
            TextButton({
                scope.launch {
                    val found = withContext(Dispatchers.IO) { Reminders.run(app, graph.db, graph.clock.today()) }
                    if (!found) graph.message.value = nothing
                }
            }) { Text(stringResource(R.string.rem_check_now)) }
        }
        Text(stringResource(R.string.rem_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    CheckRow(label, checked, onChange, Modifier.fillMaxWidth(), switch = true)
}

/** Keeps the chosen file while the phone is turned. */
private class ImportViewModel : ViewModel() {
    var picked by mutableStateOf<Picked?>(null)
    var mapping by mutableStateOf<Mapping>(emptyMap())
    var busy by mutableStateOf(false)
}

private class Picked(val sheets: Map<String, List<List<String>>>, val hash: String)

@Composable
fun ImportScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val importer = remember { Importer(graph.db, graph.master, graph.stock, graph.clock) }
    val state: ImportViewModel = viewModel { ImportViewModel() }
    val picked = state.picked
    val mapping = state.mapping
    var error by remember { mutableStateOf<Int?>(null) }
    var columns by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf(0) }
    val plan by produceState<ImportPlan?>(null, picked, mapping, version) {
        value = null
        picked?.let { value = withContext(Dispatchers.Default) { importer.plan(it.sheets, mapping, it.hash) } }
    }
    val done = stringResource(R.string.imp_done)
    val failed = stringResource(R.string.imp_failed)

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.viewModelScope.launch {
            error = null
            state.picked = null
            try {
                val file = withContext(Dispatchers.IO) {
                    val bytes = app.contentResolver.openInputStream(uri)!!.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > 10 * 1024 * 1024) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                        }
                        out.toByteArray()
                    }
                    Picked(XlsxReader.read(bytes.inputStream()), importer.hash(bytes))
                }
                state.mapping = Importer.autoMapping(file.sheets)
                state.picked = file
            } catch (e: BadSpreadsheet) {
                error = when (e.reason) {
                    BadSpreadsheet.Reason.FORMULA -> R.string.imp_formula
                    BadSpreadsheet.Reason.MACRO -> R.string.imp_macro
                    BadSpreadsheet.Reason.TOO_LARGE -> R.string.bad_large
                    else -> R.string.imp_bad_xlsx
                }
            } catch (e: Exception) {
                error = R.string.imp_bad_xlsx
            }
        }
    }

    Page(stringResource(R.string.set_import), onBack = { nav.popBackStack() }) {
        Text(stringResource(R.string.imp_note))
        BigButton(stringResource(R.string.imp_pick), { open.launch(arrayOf(XLSX, "application/octet-stream")) })
        ErrorText(error?.let { stringResource(it) })
        val file = picked ?: return@Page
        TextButton({ columns = !columns }) { Text(stringResource(R.string.imp_columns)) }
        if (columns) SectionCard {
            Field.entries.forEach { field ->
                val header = file.sheets[if (field.items) Importer.ITEMS else Importer.STOCK]?.firstOrNull().orEmpty()
                if (header.isNotEmpty()) Picker(
                    field.header,
                    listOf(-1 to stringResource(R.string.imp_not_in_file)) + header.mapIndexed { i, h -> i to h },
                    mapping[field] ?: -1,
                    { state.mapping = mapping + (field to it) },
                )
            }
        }
        val missing = listOf(Importer.ITEMS, Importer.STOCK).filter { it !in file.sheets }
        if (missing.isNotEmpty()) {
            val text = stringResource(R.string.imp_no_sheet, missing.joinToString(), file.sheets.keys.joinToString())
            if (missing.size == 2) return@Page ErrorText(text) else Text(text, style = MaterialTheme.typography.bodySmall)
        }
        val current = plan ?: return@Page Empty(stringResource(R.string.loading))
        SectionCard {
            Text(stringResource(R.string.imp_summary, current.newItems, current.newReceipts, current.duplicates))
        }
        if (current.errors.isNotEmpty()) SectionCard(stringResource(R.string.imp_errors, current.errors.size)) {
            current.errors.take(100).forEach {
                Text(stringResource(R.string.imp_row, it.sheet, it.row, stringResource(problemText(it.problem))), color = MaterialTheme.colorScheme.error)
            }
        }
        if (current.batchNotes.isNotEmpty()) SectionCard {
            Text(stringResource(R.string.warn_batch))
            Text(stringResource(R.string.imp_rows, current.batchNotes.take(100).joinToString()), style = MaterialTheme.typography.bodySmall)
        }
        BigButton(stringResource(R.string.imp_do), {
            state.busy = true
            state.viewModelScope.launch {
                val ok = runCatching { importer.execute(current) }.getOrDefault(false)
                graph.message.value = if (ok) done else failed
                state.busy = false
                version++
            }
        }, enabled = current.canImport && !state.busy, tag = "import")
    }
}

private fun problemText(problem: RowProblem) = when (problem) {
    RowProblem.MISSING_NAME -> R.string.p_missing_name
    RowProblem.MISSING_QUANTITY -> R.string.p_missing_quantity
    RowProblem.BAD_NUMBER -> R.string.p_bad_number
    RowProblem.BAD_DATE -> R.string.p_bad_date
    RowProblem.UNKNOWN_UNIT -> R.string.p_unknown_unit
    RowProblem.UNKNOWN_ITEM -> R.string.p_unknown_item
    RowProblem.AMBIGUOUS_ITEM -> R.string.p_ambiguous_item
    RowProblem.BAD_CONVERSION -> R.string.p_bad_conversion
    RowProblem.DUPLICATE_CODE -> R.string.p_duplicate_code
    RowProblem.EXPIRY_BEFORE_MFG -> R.string.p_expiry_before_mfg
}
