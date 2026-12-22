package com.stockregister.app.ui.history

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.collectAsLazyPagingItems
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import com.stockregister.app.data.LedgerRow
import com.stockregister.app.data.OpType
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.stock.PostResult
import com.stockregister.app.stock.ReturnRequest
import com.stockregister.app.stock.StockError
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import java.util.UUID

fun route(row: LedgerRow): String = listOfNotNull(row.fromName, row.toName).joinToString(" → ")

/** With [type], shows only that kind of entry, posted today. */
@Composable
fun HistoryScreen(itemId: String, type: String = "") {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val pager = remember(itemId) {
        val from = if (type.isEmpty()) "0000-01-01" else graph.today()
        val to = if (type.isEmpty()) "9999-12-31" else graph.today()
        Pager(PagingConfig(pageSize = 40)) { graph.db.stock().ledgerPage(from, to, itemId, "", "", "", type) }.flow
    }
    val rows = pager.collectAsLazyPagingItems()
    val title = when (type) {
        "RECEIVE" -> R.string.home_received_today
        "ISSUE" -> R.string.home_issued_today
        else -> R.string.history
    }
    Page(stringResource(title), onBack = { nav.popBackStack() }, scroll = false) {
        if (rows.itemCount == 0) Empty(stringResource(R.string.history_empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(rows.itemCount) { index ->
                val row = rows[index] ?: return@items
                Card({ nav.navigate("op/${row.movement.opId}") }, Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(opLabel(row.type)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(amount(row.movement.qtyMicro, row.baseUnit), fontWeight = FontWeight.Bold)
                        }
                        Text(row.itemName)
                        Text(listOf(row.localDate, route(row)).filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (row.reversed) Text(stringResource(R.string.reversed_tag), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** One operation with its lines; returns and reversal start here. */
@Composable
fun OpScreen(opId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    var version by remember { mutableStateOf(0) }
    val lines by produceState(emptyList<LedgerRow>(), opId, version) { value = graph.db.stock().ledgerForOp(opId) }
    var reversing by rememberSaveable { mutableStateOf(false) }
    var returning by rememberSaveable { mutableStateOf<String?>(null) }
    var reason by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<StockError?>(null) }
    var failed by remember { mutableStateOf(false) }
    val reverseOp = rememberSaveable { UUID.randomUUID().toString() }
    var returnOp by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    val reversedText = stringResource(R.string.done_reversed)
    val savedText = stringResource(R.string.done_saved)
    val first = lines.firstOrNull()

    fun handle(result: PostResult, message: String) {
        reversing = false
        returning = null
        when (result) {
            is PostResult.Rejected -> error = result.error
            is PostResult.Stale -> Unit
            is PostResult.Posted, is PostResult.AlreadyPosted -> {
                graph.message.value = message
                returnOp = UUID.randomUUID().toString()
                version++
            }
        }
    }

    Page(stringResource(R.string.entry), onBack = { nav.popBackStack() }) {
        if (first == null) return@Page
        SectionCard(stringResource(opLabel(first.type))) {
            KeyValue(stringResource(R.string.field_item), first.itemName)
            KeyValue(stringResource(R.string.field_received).takeIf { first.type == OpType.RECEIVE } ?: stringResource(R.string.entry), first.localDate)
            if (first.opReference.isNotEmpty()) KeyValue(stringResource(R.string.field_reference), first.opReference)
            if (first.party.isNotEmpty()) {
                KeyValue(stringResource(if (first.type == OpType.RECEIVE) R.string.field_supplier else R.string.field_recipient), first.party)
            }
            if (first.reason.isNotEmpty()) KeyValue(stringResource(R.string.field_reason), first.reason)
            if (first.reversed) Text(stringResource(R.string.reversed_tag), color = MaterialTheme.colorScheme.error)
        }
        lines.forEach { row ->
            SectionCard {
                KeyValue(stringResource(R.string.field_quantity), amount(row.movement.qtyMicro, row.baseUnit), highlight = true)
                if (route(row).isNotEmpty()) KeyValue(stringResource(R.string.field_location), route(row))
                if (row.batch.isNotEmpty()) KeyValue(stringResource(R.string.field_batch), row.batch)
                if (row.type == OpType.ISSUE && !row.reversed) {
                    OutlinedButton({ returning = row.movement.id; quantity = ""; error = null }) { Text(stringResource(R.string.return_stock)) }
                }
            }
        }
        ErrorText(error?.let { stockErrorText(it, first.baseUnit) } ?: if (failed) stringResource(R.string.err_save) else null)
        if (first.type != OpType.REVERSAL && !first.reversed) {
            OutlinedButton({ reversing = true; error = null }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.reverse))
            }
        }
    }

    if (reversing) {
        ConfirmDialog(stringResource(R.string.reverse), submit.busy, {
            submit.submit({ graph.stock.reverse(reverseOp, opId, reason) }, { failed = true; reversing = false }) { handle(it, reversedText) }
        }, { reversing = false }) {
            Field(reason, { reason = it }, stringResource(R.string.field_reason))
        }
    }
    returning?.let { movementId ->
        val row = lines.firstOrNull { it.movement.id == movementId } ?: return@let
        ConfirmDialog(stringResource(R.string.return_stock), submit.busy, {
            val value = Qty.parse(quantity)
            if (value == null || value <= 0) {
                error = StockError.InvalidQuantity
                returning = null
            } else {
                // Returns are entered in the base unit and held for inspection.
                val request = ReturnRequest(movementId, value, row.baseUnit, row.movement.fromLocationId ?: UNASSIGNED_LOCATION_ID)
                submit.submit({ graph.stock.returnIssued(returnOp, request) }, { failed = true; returning = null }) { handle(it, savedText) }
            }
        }, { returning = null }) {
            Field(quantity, { quantity = it }, "${stringResource(R.string.return_qty)} (${row.baseUnit})", number = true)
            Text(stringResource(R.string.status_quarantine))
        }
    }
}
