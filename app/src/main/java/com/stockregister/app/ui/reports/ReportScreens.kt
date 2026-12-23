package com.stockregister.app.ui.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.data.Item
import com.stockregister.app.print.Output
import com.stockregister.app.report.*
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
private const val SHOWN = 100

fun writeXlsx(out: OutputStream, table: Table) = XlsxWriter.write(
    out, listOf(
        XlsxWriter.Sheet(table.title.replace(Regex("""[\[\]:*?/\\]"""), " "), table.columns.map { it.title }, table.rows.asSequence()),
        // Date range, filters and time on their own sheet, so the table keeps its header in row 1.
        XlsxWriter.Sheet("Info", listOf(table.title), table.subtitle.map { listOf(Cell.Text(it)) }.asSequence()),
    ),
)

/** Every report, in the groups and order of the Reports page. */
val reportGroups = listOf(
    R.string.rep_group_now to listOf(ReportType.STOCK, ReportType.BALANCES, ReportType.LOW, ReportType.EXPIRY),
    R.string.rep_group_moves to listOf(ReportType.RECEIPTS, ReportType.ISSUES, ReportType.TRANSFERS, ReportType.RETURNS, ReportType.DAMAGES),
    R.string.rep_group_checks to listOf(ReportType.COUNTS, ReportType.LEDGER),
)

@Composable
fun ReportsHome() {
    val nav = LocalNav.current
    Page(stringResource(R.string.tab_reports)) {
        reportGroups.forEach { (title, types) ->
            SectionCard(stringResource(title)) {
                types.forEach { type -> LinkRow(stringResource(type.title), Modifier.testTag("report_${type.name}")) { nav.navigate("report/${type.name}") } }
            }
        }
    }
}

/** One file type; its menu offers to save or to share the file. */
@Composable
private fun ExportButton(label: Int, save: Int, share: Int, tag: String, modifier: Modifier, enabled: Boolean, onSave: () -> Unit, onShare: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FilledTonalButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag), enabled = enabled) { Text(stringResource(label)) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(save)) }, { open = false; onSave() })
            DropdownMenuItem({ Text(stringResource(share)) }, { open = false; onShare() })
        }
    }
}

@Composable
fun ReportScreen(type: ReportType) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var itemId by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var batch by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf(false) }

    val item by produceState<Item?>(null, itemId) { value = graph.db.items().get(itemId) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val categories by remember { graph.db.items().categories() }.collectAsState(emptyList())
    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())
    val batches by produceState(emptyList<String>()) {
        value = graph.db.stock().batches()
    }
    val filter = ReportFilter(from, to, itemId, category, batch, location)
    val table by produceState<Table?>(null, filter) {
        value = withContext(Dispatchers.Default) { Reports(graph.db, context).build(type, filter, graph.today(), graph.soon()) }
    }

    var working by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.done_exported)
    val failed = stringResource(R.string.err_save)

    fun write(out: OutputStream, pdf: Boolean) = if (pdf) PdfTable.write(out, table!!) else writeXlsx(out, table!!)
    /** Where to save, as kind and address: the file picker can come back before the report is built again. */
    var saving by rememberSaveable { mutableStateOf<List<String>?>(null) }
    fun export(uri: android.net.Uri?, pdf: Boolean) { if (uri != null) saving = listOf(if (pdf) "pdf" else "xlsx", uri.toString()) }
    LaunchedEffect(saving, table != null) {
        val (kind, uri) = saving ?: return@LaunchedEffect
        if (table == null) return@LaunchedEffect
        // Not in this effect: it ends as soon as [saving] is cleared.
        scope.launch {
            working = true
            runCatching {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")!!.use { write(it, kind == "pdf") } }
            }.onSuccess { graph.message.value = saved }.onFailure { graph.message.value = failed }
            working = false
        }
        saving = null
    }
    fun share(pdf: Boolean) = scope.launch {
        working = true
        runCatching {
            val file = withContext(Dispatchers.IO) {
                Output.shareFile(context, "${type.name.lowercase()}.${if (pdf) "pdf" else "xlsx"}").also { f -> f.outputStream().use { write(it, pdf) } }
            }
            Output.share(context, file, if (pdf) "application/pdf" else XLSX_MIME)
        }.onFailure { graph.message.value = failed }
        working = false
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { export(it, true) }
    val saveXlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { export(it, false) }

    Page(stringResource(type.title), onBack = { nav.popBackStack() }) {
        TextButton({ open = !open }, Modifier.testTag("filters")) { Text(stringResource(R.string.filters)) }
        if (open) {
            if (type.dated) {
                DateField(stringResource(R.string.date_from), from, { from = it })
                DateField(stringResource(R.string.date_to), to, { to = it })
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedCard({ choosing = true }, Modifier.weight(1f)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.field_item), style = MaterialTheme.typography.labelMedium)
                        Text(if (itemId.isEmpty()) stringResource(R.string.all_items) else item?.name.orEmpty())
                    }
                }
                if (itemId.isNotEmpty()) TextButton({ itemId = "" }) { Text(stringResource(R.string.clear)) }
            }
            Picker(stringResource(R.string.field_category), listOf("" to stringResource(R.string.all_categories)) + categories.map { it to it }, category, { category = it })
            Picker(stringResource(R.string.field_batch), listOf("" to stringResource(R.string.all_batches)) + batches.map { it to it }, batch, { batch = it })
            Picker(stringResource(R.string.field_location), listOf("" to stringResource(R.string.all_locations)) + locations.map { it.id to it.name }, location, { location = it })
            if (filter != ReportFilter()) TextButton({ from = ""; to = ""; itemId = ""; category = ""; batch = ""; location = "" }) {
                Text(stringResource(R.string.clear_filters))
            }
        }
        val current = table ?: return@Page Empty(stringResource(R.string.loading))
        ButtonRow(
            { ExportButton(R.string.export_as_pdf, R.string.export_pdf, R.string.share_pdf, "export_pdf", it, !working,
                { savePdf.launch("${type.name.lowercase()}.pdf") }) { share(true) } },
            { ExportButton(R.string.export_as_excel, R.string.export_xlsx, R.string.share_xlsx, "export_excel", it, !working,
                { saveXlsx.launch("${type.name.lowercase()}.xlsx") }) { share(false) } },
        )
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        current.subtitle.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (current.rows.isEmpty()) Empty(stringResource(R.string.report_empty))
        if (current.rows.size > SHOWN) Text(stringResource(R.string.report_more, SHOWN, current.rows.size))
        current.rows.take(SHOWN).forEach { row ->
            SectionCard {
                row.forEachIndexed { i, cell ->
                    val value = when (cell) { is Cell.Text -> cell.value; is Cell.Number -> Qty.format(cell.micro) }
                    if (value.isNotEmpty()) KeyValue(current.columns[i].title, value)
                }
            }
        }
    }
    if (choosing) com.stockregister.app.ui.stock.ItemChooser({ choosing = false }) { itemId = it.id; choosing = false }
}
