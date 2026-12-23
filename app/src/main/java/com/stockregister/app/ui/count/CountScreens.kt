package com.stockregister.app.ui.count

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stockregister.app.R
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.Resolution
import com.stockregister.app.stock.CountService
import androidx.compose.ui.platform.testTag
import com.stockregister.app.core.Qty
import com.stockregister.app.data.CountRow
import com.stockregister.app.data.Receipt
import com.stockregister.app.data.StockRow
import com.stockregister.app.data.StockStatus
import com.stockregister.app.data.CountSession
import com.stockregister.app.data.CountState
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.stock.CountResult
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.stock.ItemChooser
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

@Composable
fun CountHome() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())
    val drafts by remember { graph.db.counts().drafts() }.collectAsState(emptyList())
    var location by rememberSaveable { mutableStateOf(UNASSIGNED_LOCATION_ID) }
    Page(stringResource(R.string.stock_count), onBack = { nav.popBackStack() }) {
        Picker(stringResource(R.string.field_location), locations.map { it.id to it.name }, location, { location = it })
        BigButton(stringResource(R.string.count_start), {
            submit.submit({ graph.counts.start(location) }, {}) { nav.navigate("count/$it") }
        }, enabled = !submit.busy)
        drafts.forEach { draft ->
            val name = locations.firstOrNull { it.id == draft.locationId }?.name.orEmpty()
            OutlinedButton({ nav.navigate("count/${draft.id}") }, Modifier.fillMaxWidth()) {
                Text("${stringResource(R.string.count_resume)}: $name")
            }
        }
    }
}

@Composable
fun CountScreen(sessionId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    val opId = rememberSaveable { UUID.randomUUID().toString() }
    val scope = rememberCoroutineScope()
    /** Goes up when the stored lines changed by other means than typing here. */
    var version by remember { mutableIntStateOf(0) }
    // Saves run one after another and outlive this page, so the last digit typed is never lost.
    val saving = remember { Mutex() }
    val scan by graph.countScan.collectAsState()
    var only by rememberSaveable { mutableStateOf(listOf<String>()) }
    var info by rememberSaveable { mutableStateOf("") }
    val scanTexts = mapOf(
        "done" to stringResource(R.string.scan_counted), "again" to stringResource(R.string.scan_already),
        "none" to stringResource(R.string.scan_not_here), "type" to stringResource(R.string.scan_type_quantity),
    )
    LaunchedEffect(scan) {
        val text = scan ?: return@LaunchedEffect
        graph.countScan.value = null
        val match = (QrPayload.parse(text) as? QrPayload.Parsed.Valid)?.let { graph.labels.resolve(it) } as? Resolution.Match
        val result = match?.let { saving.withLock { graph.counts.scan(sessionId, it.label) } }
        only = when (result) {
            is CountService.Scan.EnterQuantity -> result.receiptIds.toList()
            is CountService.Scan.Counted -> listOf(result.receiptId)
            else -> emptyList()
        }
        info = when (result) {
            is CountService.Scan.Counted -> "done"
            CountService.Scan.AlreadyCounted -> "again"
            is CountService.Scan.EnterQuantity -> "type"
            else -> "none"
        }
        version++
    }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    var session by remember { mutableStateOf<CountSession?>(null) }
    var lines by remember { mutableStateOf<List<CountRow>?>(null) }
    LaunchedEffect(version) {
        saving.withLock {
            session = graph.db.counts().session(sessionId)
            lines = graph.db.counts().rows(sessionId)
        }
    }
    var finding by rememberSaveable { mutableStateOf(false) }
    var found by rememberSaveable { mutableStateOf<String?>(null) }
    val refreshed = stringResource(R.string.count_refreshed)
    val done = stringResource(R.string.count_done)
    val saveFailed = stringResource(R.string.err_save)

    fun type(row: CountRow, text: String) {
        // An unreadable entry counts as "not counted"; an older number must never stay behind it.
        val parsed = Qty.parse(text, row.precision)
        lines = lines?.map { if (it.key == row.key) it.copy(line = it.line.copy(countedMicro = parsed)) else it }
        graph.scope.launch {
            val ok = runCatching { saving.withLock { graph.counts.setCounted(row.line, parsed) } }.getOrDefault(false)
            if (!ok) graph.message.value = saveFailed
        }
    }

    Page(stringResource(R.string.stock_count), onBack = { nav.popBackStack() }, scroll = false) {
        val list = lines ?: return@Page Empty(stringResource(R.string.loading))
        val draft = session?.state == CountState.DRAFT
        val shown = if (only.isEmpty()) list else list.filter { it.line.receiptId in only }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (list.isEmpty()) Empty(stringResource(R.string.count_empty))
                    ErrorText(notice)
                    if (draft && list.isNotEmpty()) {
                        FilledTonalButton({ nav.navigate("countScan/$sessionId") }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(stringResource(R.string.count_scan))
                        }
                    }
                    if (draft) OutlinedButton({ finding = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("add_found")) {
                        Text(stringResource(R.string.count_add_found))
                    }
                    if (list.isNotEmpty()) {
                        Text(stringResource(R.string.count_progress, list.count { it.line.countedMicro != null }, list.size), style = MaterialTheme.typography.titleSmall)
                    }
                    scanTexts[info]?.let { Text(it, Modifier.testTag("scan_info"), style = MaterialTheme.typography.titleSmall) }
                    if (only.isNotEmpty()) TextButton({ only = emptyList(); info = "" }) { Text(stringResource(R.string.count_show_all)) }
                }
            }
            items(shown, key = { "$version/${it.key}" }) { row -> CountCard(row, draft) { type(row, it) } }
            if (draft) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton(stringResource(R.string.count_approve), { confirming = true }, enabled = !submit.busy)
                    TextButton({ discarding = true }, Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.count_discard), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (finding) ItemChooser({ finding = false }) { finding = false; found = it.id }
    found?.let { itemId ->
        FoundStockDialog(sessionId, itemId, session?.locationId.orEmpty(), { found = null }) { receiptId ->
            found = null
            scope.launch {
                if (saving.withLock { graph.counts.addFound(sessionId, receiptId) }) { only = listOf(receiptId); info = "type" }
                version++
            }
        }
    }
    if (discarding) {
        ConfirmDialog(stringResource(R.string.count_discard), false, {
            discarding = false
            graph.scope.launch { saving.withLock { graph.counts.cancel(sessionId) } }
            nav.popBackStack()
        }, { discarding = false }) { Text(stringResource(R.string.count_discard_text)) }
    }
    if (confirming) {
        val differing = lines.orEmpty().count { it.line.countedMicro != null && it.line.countedMicro != it.line.expectedMicro }
        val reason = stringResource(R.string.stock_count)
        ConfirmDialog(stringResource(R.string.count_approve), submit.busy, {
            submit.submit({ saving.withLock { graph.counts.approve(sessionId, opId, reason) } }, { confirming = false }) { result ->
                confirming = false
                when (result) {
                    CountResult.Refreshed -> { notice = refreshed; only = emptyList(); version++ }
                    is CountResult.Posted, CountResult.NotDraft -> {
                        graph.message.value = done
                        nav.popBackStack()
                    }
                }
            }
        }, { confirming = false }) {
            Text(stringResource(R.string.count_approve_text, differing))
        }
    }
}

/** Which delivery the found stock belongs to. Stock that is recorded elsewhere may only have been moved. */
@Composable
private fun FoundStockDialog(sessionId: String, itemId: String, locationId: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val data by produceState<Pair<List<Receipt>, List<StockRow>>?>(null, itemId) {
        value = graph.db.counts().addable(sessionId, itemId) to graph.db.stock().stock(itemId)
    }
    val (receipts, rows) = data ?: return
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.count_found_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(receipts, key = { it.id }) { r ->
                    val held = rows.filter { it.balance.receiptId == r.id && it.balance.locationId != locationId }.map { it.locationName }.distinct()
                    LinkRow(listOf(showDate(r.receivedDate), r.batch, r.expiryDate?.let { stringResource(R.string.exp_on, showDate(it)) }.orEmpty())
                        .filter { it.isNotEmpty() }.joinToString(" · "), Modifier.testTag("found_${r.id}")) { onPick(r.id) }
                    if (held.isNotEmpty()) {
                        Text(stringResource(R.string.count_found_elsewhere, held.joinToString()), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    Text(stringResource(R.string.count_found_new), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    TextButton({ onClose(); nav.navigate("receive?item=$itemId&location=$locationId") }) { Text(stringResource(R.string.receive)) }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

private val CountRow.key get() = "${line.receiptId}/${line.packetKey}/${line.status}"

@Composable
private fun CountCard(row: CountRow, enabled: Boolean, onType: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(row.line.countedMicro?.let(Qty::format).orEmpty()) }
    val status = when (row.line.status) {
        StockStatus.AVAILABLE -> null
        StockStatus.QUARANTINE -> stringResource(R.string.status_quarantine)
        StockStatus.DAMAGED -> stringResource(R.string.status_damaged)
    }
    SectionCard {
        Text(listOfNotNull(row.itemName, row.batch.ifEmpty { null }, row.packetSerial, status).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.count_expected, amount(row.line.expectedMicro, row.baseUnit)))
        Field(text, { if (enabled) { text = it; onType(it) } }, "${stringResource(R.string.count_counted)} (${row.baseUnit})", number = true,
            error = if (text.isNotBlank() && Qty.parse(text, row.precision) == null) stringResource(R.string.count_bad) else null, tag = "count")
        val counted = row.line.countedMicro
        if (counted == null) {
            Text(stringResource(R.string.count_not), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (counted != row.line.expectedMicro) {
            val diff = counted - row.line.expectedMicro
            val sign = if (diff < 0) "−" else "+"
            Text(stringResource(R.string.count_variance, sign + amount(kotlin.math.abs(diff), row.baseUnit)), color = MaterialTheme.colorScheme.error)
        }
    }
}
