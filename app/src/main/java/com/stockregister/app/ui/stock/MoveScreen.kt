package com.stockregister.app.ui.stock

import androidx.compose.foundation.layout.*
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
import com.stockregister.app.data.OpType
import com.stockregister.app.data.StockRow
import com.stockregister.app.data.StockStatus
import com.stockregister.app.stock.*
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import java.time.LocalDate
import java.util.UUID

/** Which buckets an action may take from. */
fun sourcesFor(type: OpType, rows: List<StockRow>, today: LocalDate): List<StockRow> = rows.filter { row ->
    val status = row.balance.status
    val expired = isExpired(row.expiryDate, today)
    row.balance.qtyMicro > 0 && when (type) {
        OpType.ISSUE -> status == StockStatus.AVAILABLE && !expired
        OpType.QUARANTINE -> status == StockStatus.AVAILABLE
        OpType.DAMAGE -> status != StockStatus.DAMAGED
        OpType.RELEASE -> status != StockStatus.AVAILABLE && !expired
        OpType.DISPOSE -> status != StockStatus.AVAILABLE || expired
        else -> true
    }
}.sortedWith(Allocation.order)

private fun locationKey(row: StockRow) = "loc:${row.balance.locationId}"
internal fun rowKey(row: StockRow) =
    "row:${row.balance.receiptId}:${row.balance.locationId}:${row.balance.packetKey}:${row.balance.status}"

/** Rows covered by a source choice: "auto", "loc:<id>" or one "row:…" bucket. */
fun rowsFor(key: String, sources: List<StockRow>): List<StockRow> = when {
    key == "auto" -> sources
    key.startsWith("loc:") -> sources.filter { locationKey(it) == key }
    key.startsWith("scan:") -> sources.filter { inScope(it, key) }
    else -> sources.filter { rowKey(it) == key }
}

/**
 * What a choice may really take. When a transfer picks its own rows it leaves expired and held stock alone, and
 * stock that is already at the [destination]; such stock moves only when that exact row is chosen.
 */
fun usable(type: OpType, key: String, sources: List<StockRow>, destination: String, today: LocalDate): List<StockRow> {
    val rows = rowsFor(key, sources)
    if (type != OpType.TRANSFER || key.startsWith("row:")) return rows
    return Allocation.eligible(rows, today).filter { it.balance.locationId != destination }
}

/** Limits a form to the stock a scanned label stands for: "scan:receipt:…", "scan:packet:…", "scan:place:…" or "scan:batch:…". */
internal fun inScope(row: StockRow, scope: String): Boolean {
    val rest = scope.removePrefix("scan:")
    // Everything after the first colon is the value; a batch may hold colons itself.
    val value = rest.substringAfter(':')
    return when (rest.substringBefore(':')) {
        "receipt" -> row.balance.receiptId == value
        "packet" -> row.balance.packetKey == value
        "place" -> row.balance.locationId == value
        "batch" -> row.batch == value
        else -> false
    }
}

/** The only place stock at [from] can move to, or empty when there is a choice to make. */
fun defaultDestination(all: List<String>, from: Set<String>): String = (all - from).singleOrNull().orEmpty()

/** The split shown to the user before confirming, or null when the source cannot supply it. */
fun planFor(rows: List<StockRow>, item: Item, unit: String, entered: Long): List<Portion>? {
    if (entered <= 0) return null
    if (unit == Units.PACKET && item.baseUnit != Units.PACKET) return Allocation.splitPackets(rows, entered)
    val factor = Units.factorMicro(unit, item.baseUnit, item.packMicro, item.boxMicro) ?: return null
    val base = Qty.convert(entered, factor) ?: return null
    return Allocation.split(rows, base)
}

@Composable
private fun rowText(row: StockRow, unit: String): String = listOfNotNull(
    row.locationName,
    row.batch.ifEmpty { null },
    row.packetSerial,
    row.expiryDate?.let { stringResource(R.string.exp_on, showDate(it)) },
    when (row.balance.status) {
        StockStatus.QUARANTINE -> stringResource(R.string.status_quarantine)
        StockStatus.DAMAGED -> stringResource(R.string.status_damaged)
        StockStatus.AVAILABLE -> null
    },
    amount(row.balance.qtyMicro, unit),
).joinToString(" · ")

/** One form for issue, transfer, quarantine, release, damage and disposal. [scope] comes from a scanned label. */
@Composable
fun MoveScreen(type: OpType, itemId: String, scope: String = "") {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    val opId = rememberSaveable { UUID.randomUUID().toString() }

    val item by produceState<Item?>(null, itemId) { value = graph.db.items().get(itemId) }
    val stock by remember { graph.db.stock().watchStock(itemId) }.collectAsState(null)
    val rows = stock.orEmpty()
    val units by remember { graph.db.master().units() }.collectAsState(emptyList())
    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())

    var source by rememberSaveable { mutableStateOf(scope.ifEmpty { "auto" }) }
    var quantity by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("") }
    var destination by rememberSaveable { mutableStateOf("") }
    var destinationChosen by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var party by rememberSaveable { mutableStateOf("") }
    var reference by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<StockError?>(null) }
    var stale by remember { mutableStateOf<Long?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }

    val current = item
    if (current != null && unit.isEmpty()) unit = current.baseUnit
    val title = stringResource(opLabel(type))
    val sources = sourcesFor(type, rows, graph.clock.today())
    val standsAt = rowsFor(source, sources).map { it.balance.locationId }.toSet()
    LaunchedEffect(locations, standsAt) {
        if (type == OpType.TRANSFER && !destinationChosen && standsAt.isNotEmpty()) destination = defaultDestination(locations.map { it.id }, standsAt)
    }
    val chosen = usable(type, source, sources, destination, graph.clock.today())
    val entered = Qty.parse(quantity)
    val plan = if (current != null && entered != null) planFor(chosen, current, unit, entered) else null
    val total = plan?.sumOf { it.qtyMicro }
    val byBucket = chosen.associateBy { Allocation.bucketOf(it) }
    val opensPacket = plan?.any { p ->
        val pack = byBucket[p.bucket]?.packMicro
        pack != null && unit != Units.PACKET && p.qtyMicro % pack != 0L
    } == true
    val needsReason = type in StockService.REASON_REQUIRED
    val destinationName = locations.firstOrNull { it.id == destination }?.name.orEmpty()
    val done = if (current != null && total != null) stringResource(R.string.done_moved, title, amount(total, current.baseUnit)) else ""

    fun post() {
        val target = current ?: return
        val portions = plan ?: return
        val request = MoveRequest(
            type = type, itemId = target.id, portions = portions, unit = unit,
            toLocationId = destination.takeIf { type == OpType.TRANSFER },
            reference = reference, party = party, reason = reason,
        )
        submit.submit({ graph.stock.move(opId, request) }, { saveFailed = true; confirming = false }) { result ->
            confirming = false
            when (result) {
                is PostResult.Rejected -> error = result.error
                is PostResult.Stale -> stale = result.availableMicro
                is PostResult.Posted, is PostResult.AlreadyPosted -> {
                    graph.message.value = done
                    nav.popBackStack()
                }
            }
        }
    }

    val dirty = listOf(quantity, party, reference, reason).any { it.isNotBlank() }
    Page(title, onBack = { nav.popBackStack() }, dirty = dirty) {
        if (current == null || stock == null) return@Page Empty(stringResource(R.string.loading))
        Text(current.name, style = MaterialTheme.typography.titleLarge)
        if (sources.isEmpty()) {
            Empty(stringResource(R.string.no_source))
            return@Page
        }
        val options = buildList {
            if (scope.isNotEmpty()) add(scope to stringResource(R.string.source_scanned))
            add("auto" to stringResource(R.string.source_auto))
            sources.distinctBy { it.balance.locationId }.forEach {
                add(locationKey(it) to stringResource(R.string.source_all_at, it.locationName))
            }
            sources.forEach { add(rowKey(it) to rowText(it, current.baseUnit)) }
        }
        // A chosen source can run out while the form is open; fall back only visibly.
        LaunchedEffect(options.map { it.first }) { if (options.none { it.first == source }) source = "auto" }
        val from = @Composable { Picker(stringResource(R.string.field_from), options, source, { source = it; stale = null }, tag = "source") }
        // An issue takes the earliest expiry first and shows below what that is; choosing by hand is the exception.
        val fromInSight = type != OpType.ISSUE || scope.isNotEmpty()
        if (fromInSight) from()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(quantity, { quantity = it; error = null; stale = null; note = null }, stringResource(R.string.field_quantity),
                Modifier.weight(1.4f), number = true, tag = "quantity")
            Picker(stringResource(R.string.field_unit), unitsFor(current, units.map { it.code }).map { it to it }, unit, { unit = it }, Modifier.weight(1f))
        }
        Text("${stringResource(R.string.status_available)}: ${amount(chosen.sumOf { it.balance.qtyMicro }, current.baseUnit)}")
        if (chosen.isEmpty()) Text(stringResource(R.string.no_source), color = MaterialTheme.colorScheme.error)
        if (type == OpType.TRANSFER) {
            Picker(stringResource(R.string.field_to), locations.map { it.id to it.name }, destination, { destination = it; destinationChosen = true; note = null }, tag = "destination")
            NewLocationButton { destination = it; destinationChosen = true; note = null }
        }
        if (type == OpType.ISSUE) Field(party, { party = it }, stringResource(R.string.field_recipient))
        if (plan != null) {
            SectionCard(stringResource(R.string.plan_title)) {
                plan.forEach { p ->
                    byBucket[p.bucket]?.let { row ->
                        Text(rowText(row.copy(balance = row.balance.copy(qtyMicro = p.qtyMicro)), current.baseUnit))
                    }
                }
                if (opensPacket) Text(stringResource(R.string.warn_open_packet), color = MaterialTheme.colorScheme.error)
            }
        }
        if (needsReason) Field(reason, { reason = it }, stringResource(R.string.field_reason), tag = "reason")
        MoreDetails(more) { more = !more }
        // A source chosen by hand stays in sight, because it limits the quantity.
        if (!fromInSight && (more || source != "auto")) from()
        if (more) {
            Field(reference, { reference = it }, stringResource(R.string.field_reference), tag = "reference")
            if (!needsReason) Field(reason, { reason = it }, stringResource(R.string.field_reason), tag = "reason")
        }
        ErrorText(
            note?.let { stringResource(it, current.baseUnit) }
                ?: error?.let { stockErrorText(it, current.baseUnit) }
                ?: stale?.let { stringResource(R.string.err_stale, amount(it, current.baseUnit)) }
                ?: if (saveFailed) stringResource(R.string.err_save) else null,
        )
        BigButton(title, {
            error = null
            saveFailed = false
            stale = null
            val noPlace = type == OpType.TRANSFER && destination.isEmpty()
            val noPackets = plan == null && unit == Units.PACKET && current.baseUnit != Units.PACKET
            error = when {
                entered == null || entered <= 0 -> StockError.InvalidQuantity
                noPlace || noPackets -> null
                plan == null -> StockError.Insufficient(chosen.sumOf { it.balance.qtyMicro })
                needsReason && reason.isBlank() -> StockError.ReasonRequired
                type == OpType.TRANSFER && plan.any { it.bucket.locationId == destination } -> StockError.SameLocation
                else -> null
            }
            note = if (error != null) null else if (noPlace) R.string.err_destination else if (noPackets) R.string.err_whole_packets else null
            confirming = error == null && note == null
        }, tag = "save")
    }

    if (confirming && current != null && plan != null && total != null) {
        ConfirmDialog(stringResource(R.string.confirm_title), submit.busy, ::post, { confirming = false }) {
            KeyValue(stringResource(R.string.field_item), current.name)
            KeyValue(stringResource(R.string.field_quantity), amount(total, current.baseUnit), highlight = true)
            // Every place, batch and expiry that will be taken from, with its share.
            Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleSmall)
            plan.forEach { p ->
                byBucket[p.bucket]?.let { Text(rowText(it.copy(balance = it.balance.copy(qtyMicro = p.qtyMicro)), current.baseUnit), Modifier.testTag("confirm_source")) }
            }
            if (type == OpType.TRANSFER) KeyValue(stringResource(R.string.field_to), destinationName)
            fun at(location: String) = rows.filter { it.balance.locationId == location }.sumOf { it.balance.qtyMicro }
            if (type == OpType.TRANSFER) {
                plan.groupBy { it.bucket.locationId }.forEach { (from, taken) ->
                    KeyValue(stringResource(R.string.balance_at, byBucket[taken.first().bucket]?.locationName.orEmpty()),
                        amount(at(from) - taken.sumOf { it.qtyMicro }, current.baseUnit))
                }
                KeyValue(stringResource(R.string.balance_at, destinationName), amount(at(destination) + total, current.baseUnit))
            } else {
                val before = rows.sumOf { it.balance.qtyMicro }
                val after = if (type == OpType.ISSUE || type == OpType.DISPOSE) before - total else before
                KeyValue(stringResource(R.string.resulting_balance), amount(after, current.baseUnit))
            }
            if (opensPacket) Text(stringResource(R.string.warn_open_packet), color = MaterialTheme.colorScheme.error)
        }
    }
}
