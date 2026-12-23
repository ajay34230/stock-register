package com.stockregister.app.ui.stock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import com.stockregister.app.core.isExpired
import com.stockregister.app.data.Item
import com.stockregister.app.data.Location
import com.stockregister.app.data.MasterResult
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.stock.PostResult
import com.stockregister.app.stock.ReceiveRequest
import com.stockregister.app.stock.StockError
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.inventory.CustomFields
import com.stockregister.app.ui.inventory.likeEscape
import com.stockregister.app.ui.inventory.customValid
import com.stockregister.app.ui.inventory.writeCustom
import kotlinx.coroutines.launch
import java.util.UUID

/** Units that can be entered for an item: its own, compatible ones, and packets or boxes when their size is set. */
fun unitsFor(item: Item, all: List<String>): List<String> =
    all.filter { Units.factorMicro(it, item.baseUnit, item.packMicro, item.boxMicro) != null }

@Composable
fun ItemChooser(onDismiss: () -> Unit, onPick: (Item) -> Unit) {
    val graph = LocalGraph.current
    var q by remember { mutableStateOf("") }
    val nav = LocalNav.current
    val found by produceState<List<Item>?>(null, q) { value = graph.db.items().search(likeEscape(q)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.select_item)) },
        text = {
            Column {
                Field(q, { q = it }, stringResource(R.string.search_items))
                if (found?.isEmpty() == true) {
                    Text(stringResource(R.string.empty_inventory), Modifier.padding(vertical = 12.dp))
                    OutlinedButton({ onDismiss(); nav.navigate("itemForm") }) { Text(stringResource(R.string.add_item)) }
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(found.orEmpty(), key = { it.id }) {
                        Column(Modifier.fillMaxWidth().clickable { onPick(it) }.padding(vertical = 12.dp)) {
                            Text(it.name)
                            Text("${it.code} · ${it.baseUnit}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
fun NewLocationButton(onCreated: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Text(stringResource(R.string.new_location)) }
    if (open) LocationDialog(Location("", ""), onDismiss = { open = false }) { open = false; onCreated(it) }
}

@Composable
fun LocationDialog(start: Location, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf(listOf(start.name, start.store, start.room, start.rack, start.shelf, start.bin)) }
    fun set(at: Int, text: String) { typed = typed.toMutableList().also { it[at] = text } }
    val value = start.copy(name = typed[0], store = typed[1], room = typed[2], rack = typed[3], shelf = typed[4], bin = typed[5])
    var error by remember { mutableStateOf<com.stockregister.app.data.MasterError?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.field_location)) },
        text = {
            LazyColumn {
                item {
                    Field(value.name, { set(0, it) }, stringResource(R.string.loc_name), tag = "location_name")
                    Field(value.store, { set(1, it) }, stringResource(R.string.loc_store))
                    Field(value.room, { set(2, it) }, stringResource(R.string.loc_room))
                    Field(value.rack, { set(3, it) }, stringResource(R.string.loc_rack))
                    Field(value.shelf, { set(4, it) }, stringResource(R.string.loc_shelf))
                    Field(value.bin, { set(5, it) }, stringResource(R.string.loc_bin))
                    ErrorText(error?.let { masterErrorText(it) })
                }
            }
        },
        confirmButton = {
            Button({
                scope.launch {
                    when (val r = graph.master.saveLocation(value)) {
                        is MasterResult.Saved -> onSaved(r.id)
                        is MasterResult.Failed -> error = r.error
                    }
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Problems whose field sits under More details, which then opens. */
private val hiddenFieldErrors = setOf(StockError.PacketMismatch, StockError.DuplicatePacket, StockError.ExpiryBeforeMfg, StockError.InvalidDate)

/** The seeds come from another phone's label; the user still enters the quantity and confirms. */
@Composable
fun ReceiveScreen(startItemId: String?, seedBatch: String = "", seedMfg: String = "", seedExpiry: String = "", seedLocation: String = "") {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()

    // One id per form: repeated taps or a retry can post only once.
    val opId = rememberSaveable { UUID.randomUUID().toString() }
    var itemId by rememberSaveable { mutableStateOf(startItemId) }
    var item by remember { mutableStateOf<Item?>(null) }
    var choosing by rememberSaveable { mutableStateOf(startItemId == null) }
    var quantity by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("") }
    var received by rememberSaveable { mutableStateOf(graph.today()) }
    var location by rememberSaveable { mutableStateOf(seedLocation.ifEmpty { UNASSIGNED_LOCATION_ID }) }
    var expiry by rememberSaveable { mutableStateOf(seedExpiry) }
    var more by rememberSaveable { mutableStateOf(seedBatch.isNotEmpty() || seedMfg.isNotEmpty()) }
    var supplier by rememberSaveable { mutableStateOf("") }
    var reference by rememberSaveable { mutableStateOf("") }
    var batch by rememberSaveable { mutableStateOf(seedBatch) }
    var mfg by rememberSaveable { mutableStateOf(seedMfg) }
    var serials by rememberSaveable { mutableStateOf("") }
    var custom by rememberSaveable { mutableStateOf(listOf<String>()) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<StockError?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var customError by remember { mutableStateOf(false) }

    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())
    val units by remember { graph.db.master().units() }.collectAsState(emptyList())

    LaunchedEffect(itemId) {
        item = itemId?.let { graph.db.items().get(it) }
        item?.let { if (unit.isEmpty() || Units.factorMicro(unit, it.baseUnit, it.packMicro, it.boxMicro) == null) unit = it.baseUnit }
    }
    val current = item
    val entered = Qty.parse(quantity)
    val base = if (current != null && entered != null) {
        Units.factorMicro(unit, current.baseUnit, current.packMicro, current.boxMicro)?.let { Qty.convert(entered, it) }
    } else null
    val expired = expiry.isNotEmpty() && isExpired(expiry, graph.clock.today())
    val conflict by produceState(false, itemId, batch, mfg, expiry) {
        value = itemId != null && graph.master.batchConflict(itemId!!, batch, mfg.ifEmpty { null }, expiry.ifEmpty { null })
    }
    val onHand by produceState(0L, itemId) {
        value = itemId?.let { id -> graph.db.stock().stock(id).sumOf { it.balance.qtyMicro } } ?: 0L
    }

    val doneText = if (current != null && base != null) stringResource(R.string.done_received, amount(base, current.baseUnit)) else ""

    fun post() {
        val target = current ?: return
        val value = entered ?: return
        val request = ReceiveRequest(
            itemId = target.id, enteredMicro = value, unit = unit, locationId = location, receivedDate = received,
            supplier = supplier, reference = reference, batch = batch, mfgDate = mfg.ifEmpty { null },
            expiryDate = expiry.ifEmpty { null }, customJson = writeCustom(custom.chunked(2).map { it[0] to it[1] }),
            packetSerials = serials.lines(),
        )
        submit.submit({ graph.stock.receive(opId, request) }, { saveFailed = true; confirming = false }) { result ->
            confirming = false
            when (result) {
                is PostResult.Rejected -> {
                    error = result.error
                    if (result.error in hiddenFieldErrors) more = true
                }
                is PostResult.Stale -> Unit
                is PostResult.Posted, is PostResult.AlreadyPosted -> {
                    graph.message.value = doneText
                    nav.popBackStack()
                }
            }
        }
    }

    val dirty = listOf(quantity, supplier, reference, serials).any { it.isNotBlank() } || batch != seedBatch || mfg != seedMfg ||
        expiry != seedExpiry || custom.any { it.isNotBlank() }
    Page(stringResource(R.string.receive), onBack = { nav.popBackStack() }, dirty = dirty) {
        OutlinedCard(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth().testTag("choose_item")) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.field_item), style = MaterialTheme.typography.labelMedium)
                Text(current?.name ?: stringResource(R.string.select_item), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (current == null) {
            OutlinedButton({ nav.navigate("itemForm") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_item)) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(quantity, { quantity = it; error = null }, stringResource(R.string.field_quantity), Modifier.weight(1.4f), number = true, tag = "quantity")
                Picker(stringResource(R.string.field_unit), unitsFor(current, units.map { it.code }).map { it to it }, unit, { unit = it }, Modifier.weight(1f))
            }
            if (base != null && unit != current.baseUnit) Text("${stringResource(R.string.quantity_base)} ${amount(base, current.baseUnit)}")
            DateField(stringResource(R.string.field_received), received, { received = it }, optional = false)
            Picker(stringResource(R.string.field_location), locations.map { it.id to it.name }, location, { location = it })
            NewLocationButton { location = it }
            DateField(stringResource(R.string.field_expiry), expiry, { expiry = it })
            if (expired) Text(stringResource(R.string.warn_expired), color = MaterialTheme.colorScheme.error)
            if (conflict) Text(stringResource(R.string.warn_batch), color = MaterialTheme.colorScheme.error)

            MoreDetails(more) { more = !more }
            if (more) {
                Field(supplier, { supplier = it }, stringResource(R.string.field_supplier))
                Field(reference, { reference = it }, stringResource(R.string.field_reference))
                Field(batch, { batch = it }, stringResource(R.string.field_batch))
                DateField(stringResource(R.string.field_mfg), mfg, { mfg = it })
                // Typed IDs stay in sight when the unit changes, so that they are never dropped unseen.
                if (unit == Units.PACKET || serials.isNotBlank()) Field(serials, { serials = it }, stringResource(R.string.field_packet_ids), singleLine = false)
                CustomFields(custom) { custom = it }
            }
            ErrorText(error?.let { stockErrorText(it, current.baseUnit) } ?: if (customError) stringResource(R.string.err_custom) else if (saveFailed) stringResource(R.string.err_save) else null)
            BigButton(stringResource(R.string.save), {
                error = null
                saveFailed = false
                customError = !customValid(custom)
                if (entered == null || entered <= 0) error = StockError.InvalidQuantity
                else if (customError) more = true
                else if (serials.isNotBlank() && unit != Units.PACKET) { error = StockError.PacketMismatch; more = true }
                else if (base == null) error = StockError.TooPrecise
                else confirming = true
            }, tag = "save")
        }
    }

    if (choosing) ItemChooser({ choosing = false }) { itemId = it.id; unit = it.baseUnit; choosing = false }
    if (confirming && current != null && base != null) {
        ConfirmDialog(stringResource(R.string.confirm_title), submit.busy, ::post, { confirming = false }) {
            KeyValue(stringResource(R.string.field_item), current.name)
            KeyValue(stringResource(R.string.field_quantity), amount(base, current.baseUnit), highlight = true)
            KeyValue(stringResource(R.string.field_to), locations.firstOrNull { it.id == location }?.name.orEmpty())
            KeyValue(stringResource(R.string.resulting_balance), amount(onHand + base, current.baseUnit))
            if (expired) Text(stringResource(R.string.warn_expired), color = MaterialTheme.colorScheme.error)
            if (conflict) Text(stringResource(R.string.warn_batch), color = MaterialTheme.colorScheme.error)
        }
    }
}
