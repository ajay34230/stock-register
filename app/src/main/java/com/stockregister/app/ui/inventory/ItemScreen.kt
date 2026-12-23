package com.stockregister.app.ui.inventory

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import com.stockregister.app.core.isExpired
import com.stockregister.app.data.StockRow
import com.stockregister.app.data.StockStatus
import com.stockregister.app.sys.Photos
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Photo(name: String?, modifier: Modifier = Modifier) {
    if (name == null) return
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(Photos.file(context, name).path) }
    }
    bitmap?.let {
        Image(it.asImageBitmap(), null, modifier.clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
    }
}

/** "8 packets" or "7 packets + 1.5 kg loose", derived from each receipt's own pack size. */
@Composable
fun packetText(rows: List<StockRow>, unit: String): String? {
    if (unit == Units.PACKET) return null
    var full = 0L
    var loose = 0L
    var packed = false
    rows.forEach {
        val pack = it.packMicro
        if (pack == null) loose += it.balance.qtyMicro else {
            packed = true
            full += it.balance.qtyMicro / pack
            loose += it.balance.qtyMicro % pack
        }
    }
    if (!packed) return null
    return if (loose == 0L) stringResource(R.string.packets_full, full.toString())
    else stringResource(R.string.packets_loose, full.toString(), amount(loose, unit))
}

@Composable
fun ItemScreen(itemId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val day = rememberToday()
    val today = day.toString()
    val soon = day.plusDays(30).toString()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val notEmpty = stringResource(R.string.err_archive_stock)
    val summary by remember(today) { graph.db.items().summary(itemId, today) }.collectAsState(null)
    val rows by remember { graph.db.stock().watchStock(itemId) }.collectAsState(emptyList())
    var menu by remember { mutableStateOf(false) }
    val s = summary

    Page(s?.item?.name ?: stringResource(R.string.loading), onBack = { nav.popBackStack() }, actions = {
        if (s != null) {
            TextButton({ menu = true }, Modifier.testTag("more")) { Text(stringResource(R.string.more)) }
            DropdownMenu(menu, { menu = false }) {
                fun entry(label: Int, action: () -> Unit) = label to action
                listOf(
                    entry(R.string.print_label) { nav.navigate("targets/$itemId") },
                    entry(R.string.quarantine) { nav.navigate("move/QUARANTINE/$itemId") },
                    entry(R.string.release) { nav.navigate("move/RELEASE/$itemId") },
                    entry(R.string.damage) { nav.navigate("move/DAMAGE/$itemId") },
                    entry(R.string.dispose) { nav.navigate("move/DISPOSE/$itemId") },
                    entry(R.string.history) { nav.navigate("history?item=$itemId") },
                    entry(R.string.edit) { nav.navigate("itemForm?id=$itemId") },
                    entry(if (s.item.archived) R.string.unarchive else R.string.archive) {
                        graph.scope.launch {
                            if (!graph.master.setArchived(itemId, !s.item.archived)) graph.message.value = notEmpty
                        }
                        Unit
                    },
                ).forEach { (label, action) ->
                    DropdownMenuItem({ Text(stringResource(label)) }, { menu = false; action() })
                }
            }
        }
    }) {
        if (s == null) return@Page
        val item = s.item
        Photo(item.photo, Modifier.fillMaxWidth().height(180.dp))
        SectionCard {
            Text(item.name, Modifier.testTag("item_name"), style = MaterialTheme.typography.titleLarge)
            Text(item.code, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount(s.availableMicro, item.baseUnit), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("available"))
            packetText(rows, item.baseUnit)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            val extra = buildList {
                if (rows.any { it.balance.status == StockStatus.DAMAGED }) add(Status.DAMAGED)
                if (rows.any { it.balance.status == StockStatus.QUARANTINE }) add(Status.QUARANTINE)
            }
            Badges(statusesOf(s, soon) + extra)
        }
        ButtonRow(
            { Button({ nav.navigate("receive?item=$itemId") }, it.testTag("receive"), contentPadding = TightButton) { Text(stringResource(R.string.receive), textAlign = TextAlign.Center) } },
            { FilledTonalButton({ nav.navigate("move/ISSUE/$itemId") }, it.testTag("issue"), contentPadding = TightButton) { Text(stringResource(R.string.issue), textAlign = TextAlign.Center) } },
            { OutlinedButton({ nav.navigate("move/TRANSFER/$itemId") }, it.testTag("transfer"), contentPadding = TightButton) { Text(stringResource(R.string.transfer), textAlign = TextAlign.Center) } },
        )
        SectionCard(stringResource(R.string.tbl_stock)) {
            KeyValue(stringResource(R.string.status_available), amount(s.availableMicro, item.baseUnit), highlight = true)
            KeyValue(stringResource(R.string.status_held), amount(s.heldMicro, item.baseUnit))
            if (item.minMicro > 0) KeyValue(stringResource(R.string.tbl_min), amount(item.minMicro, item.baseUnit))
            s.nextExpiry?.let { KeyValue(stringResource(R.string.tbl_next_expiry), showDate(it)) }
        }
        if (rows.isNotEmpty()) {
            SectionCard(stringResource(R.string.tbl_batches)) {
                rows.groupBy { it.balance.receiptId }.values.forEach { receipt ->
                    val first = receipt.first()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(first.batch.ifEmpty { stringResource(R.string.no_batch) }, style = MaterialTheme.typography.titleSmall)
                        Text(
                            listOf(
                                showDate(first.receivedDate), first.supplier,
                                first.expiryDate?.let { stringResource(R.string.exp_on, showDate(it)) } ?: stringResource(R.string.exp_unknown),
                            ).filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (isExpired(first.expiryDate, graph.clock.today())) Badge(Status.EXPIRED)
                        receipt.forEach { row ->
                            val state = when (row.balance.status) {
                                StockStatus.AVAILABLE -> ""
                                StockStatus.QUARANTINE -> " (${stringResource(R.string.status_quarantine)})"
                                StockStatus.DAMAGED -> " (${stringResource(R.string.status_damaged)})"
                            }
                            val packet = row.packetSerial?.let { " · $it" }.orEmpty()
                            KeyValue(row.locationName + packet + state, amount(row.balance.qtyMicro, item.baseUnit))
                        }
                        TextButton({ editing = first.balance.receiptId }, Modifier.testTag("edit_receipt")) {
                            Text(stringResource(R.string.edit_receipt))
                        }
                    }
                }
            }
        }
        val custom = readCustom(item.customJson)
        if (item.category.isNotEmpty() || item.notes.isNotEmpty() || custom.isNotEmpty() || item.packMicro != null || item.boxMicro != null) {
            SectionCard(stringResource(R.string.tbl_details)) {
                if (item.category.isNotEmpty()) KeyValue(stringResource(R.string.field_category), item.category)
                item.packMicro?.let { KeyValue(stringResource(R.string.field_pack), "${Qty.format(it)} ${item.baseUnit}") }
                item.boxMicro?.let { KeyValue(stringResource(R.string.field_box), "${Qty.format(it)} ${item.baseUnit}") }
                custom.forEach { (k, v) -> KeyValue(k, v) }
                if (item.notes.isNotEmpty()) KeyValue(stringResource(R.string.field_notes), item.notes)
            }
        }
    }
    editing?.let { ReceiptDialog(it) { editing = null } }
}
