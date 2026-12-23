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
import com.stockregister.app.data.StockStatus
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.stock.PostResult
import com.stockregister.app.stock.ReturnRequest
import com.stockregister.app.stock.StockError
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.theme.cardBorder
import java.util.UUID

/** "Store A → Store B", with the status wherever stock is not simply available. */
@Composable
fun route(row: LedgerRow): String {
    @Composable
    fun side(name: String?, status: StockStatus?) = name?.let {
        when (status) {
            StockStatus.QUARANTINE -> "$it (${stringResource(R.string.status_quarantine)})"
            StockStatus.DAMAGED -> "$it (${stringResource(R.string.status_damaged)})"
            else -> it
        }
    }
    return listOfNotNull(side(row.fromName, row.movement.fromStatus), side(row.toName, row.movement.toStatus)).joinToString(" → ")
}

/** "+" when stock came in, "−" when it left, nothing when it only moved. */
fun signed(row: LedgerRow): String = when {
    row.movement.fromLocationId == null -> "+"
    row.movement.toLocationId == null -> "−"
    else -> ""
} + amount(row.movement.qtyMicro, row.baseUnit)

/** With [type], shows only that kind of entry, posted today. */
@Composable
fun HistoryScreen(itemId: String, type: String = "") {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val pager = remember(itemId) {
        Pager(PagingConfig(pageSize = 40)) {
            when {
                type.isNotEmpty() -> graph.db.stock().ledgerOn(graph.today(), OpType.valueOf(type))
                itemId.isNotEmpty() -> graph.db.stock().ledgerOfItem(itemId)
                else -> graph.db.stock().ledgerAll()
            }
        }.flow
    }
    val rows = pager.collectAsLazyPagingItems()
    val title = when (type) {
        "RECEIVE" -> R.string.home_received_today
        "ISSUE" -> R.string.home_issued_today
        else -> R.string.history
    }
    Page(stringResource(title), onBack = { nav.popBackStack() }, scroll = false) {
        ListState(rows, stringResource(R.string.history_empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(rows.itemCount) { index ->
                val row = rows[index] ?: return@items
                Card({ nav.navigate("op/${row.movement.opId}") }, Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), border = cardBorder()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(opLabel(row.type)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(signed(row), fontWeight = FontWeight.Bold)
                        }
                        Text(row.itemName)
                        Text(listOf(showDate(row.localDate), route(row), row.batch, row.packetSerial.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "),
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
    var returnedBy by rememberSaveable { mutableStateOf("") }
    var returnReason by rememberSaveable { mutableStateOf("") }
    var returnReference by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<StockError?>(null) }
    var failed by remember { mutableStateOf(false) }
    val reverseOp = rememberSaveable { UUID.randomUUID().toString() }
    var returnOp by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    val reversedText = stringResource(R.string.done_reversed)
    val savedText = stringResource(R.string.done_saved)
    val first = lines.firstOrNull()

    // After a problem the dialog stays open with its message, so nothing typed is lost.
    fun handle(result: PostResult, message: String) {
        when (result) {
            is PostResult.Rejected -> error = result.error
            is PostResult.Stale -> failed = true
            is PostResult.Posted, is PostResult.AlreadyPosted -> {
                reversing = false
                returning = null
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
            KeyValue(stringResource(R.string.field_received).takeIf { first.type == OpType.RECEIVE } ?: stringResource(R.string.col_date), showDate(first.localDate))
            if (first.opReference.isNotEmpty()) KeyValue(stringResource(R.string.field_reference), first.opReference)
            if (first.party.isNotEmpty()) {
                KeyValue(stringResource(when (first.type) {
                    OpType.RECEIVE -> R.string.field_supplier
                    OpType.RETURN -> R.string.returned_by
                    else -> R.string.field_recipient
                }), first.party)
            }
            if (first.reason.isNotEmpty()) KeyValue(stringResource(R.string.field_reason), first.reason)
            if (first.reversed) Text(stringResource(R.string.reversed_tag), color = MaterialTheme.colorScheme.error)
        }
        lines.forEach { row ->
            SectionCard {
                KeyValue(stringResource(R.string.field_quantity), signed(row), highlight = true)
                if (route(row).isNotEmpty()) KeyValue(stringResource(R.string.field_location), route(row))
                if (row.batch.isNotEmpty()) KeyValue(stringResource(R.string.field_batch), row.batch)
                row.packetSerial?.let { KeyValue(stringResource(R.string.field_packet), it) }
                if (row.type == OpType.ISSUE && !row.reversed) {
                    OutlinedButton({ returning = row.movement.id; quantity = ""; returnedBy = first.party; returnReason = ""; returnReference = ""; error = null; failed = false }) { Text(stringResource(R.string.return_stock)) }
                }
            }
        }
        if (first.type != OpType.REVERSAL && !first.reversed) {
            OutlinedButton({ reversing = true; error = null; failed = false }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.reverse))
            }
        }
    }

    @Composable
    fun Problem() = ErrorText(error?.let { stockErrorText(it, first?.baseUnit.orEmpty()) } ?: if (failed) stringResource(R.string.err_save) else null)

    if (reversing) {
        ConfirmDialog(stringResource(R.string.reverse), submit.busy, {
            error = null
            failed = false
            submit.submit({ graph.stock.reverse(reverseOp, opId, reason) }, { failed = true }) { handle(it, reversedText) }
        }, { reversing = false }) {
            Text(stringResource(R.string.reverse_text))
            lines.forEach { KeyValue(route(it), listOfNotNull(amount(it.movement.qtyMicro, it.baseUnit), it.packetSerial).joinToString(" · ")) }
            Field(reason, { reason = it }, stringResource(R.string.field_reason))
            Problem()
        }
    }
    returning?.let { movementId ->
        val row = lines.firstOrNull { it.movement.id == movementId } ?: return@let
        ConfirmDialog(stringResource(R.string.return_stock), submit.busy, {
            val value = Qty.parse(quantity)
            error = null
            failed = false
            if (value == null || value <= 0) error = StockError.InvalidQuantity else {
                // Returns are entered in the base unit and held for inspection.
                val request = ReturnRequest(movementId, value, row.baseUnit, row.movement.fromLocationId ?: UNASSIGNED_LOCATION_ID,
                    reference = returnReference, party = returnedBy, reason = returnReason)
                submit.submit({ graph.stock.returnIssued(returnOp, request) }, { failed = true }) { handle(it, savedText) }
            }
        }, { returning = null }) {
            Field(quantity, { quantity = it }, "${stringResource(R.string.return_qty)} (${row.baseUnit})", number = true)
            Field(returnReason, { returnReason = it }, stringResource(R.string.field_reason))
            Field(returnedBy, { returnedBy = it }, stringResource(R.string.returned_by))
            Field(returnReference, { returnReference = it }, stringResource(R.string.field_reference))
            listOfNotNull(row.fromName, row.batch.ifEmpty { null }, row.packetSerial).forEach { Text(it) }
            Text(stringResource(R.string.return_held))
            Problem()
        }
    }
}
