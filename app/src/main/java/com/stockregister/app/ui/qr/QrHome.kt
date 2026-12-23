package com.stockregister.app.ui.qr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.data.Item
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.stock.ItemChooser
import kotlinx.coroutines.launch

@Composable
private fun Choice(title: String, text: String, tag: String, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth().heightIn(min = 110.dp).testTag(tag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(text)
        }
    }
}

@Composable
fun QrHome() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val templates by remember { graph.db.master().templates() }.collectAsState(emptyList())

    Page(stringResource(R.string.tab_qr)) {
        Choice(stringResource(R.string.qr_manual), stringResource(R.string.qr_manual_text), "qr_manual") { nav.navigate(editorRoute("MANUAL")) }
        Choice(stringResource(R.string.qr_inventory), stringResource(R.string.qr_inventory_text), "qr_inventory") { choosing = true }
        Choice(stringResource(R.string.qr_bulk), stringResource(R.string.qr_bulk_text), "qr_bulk") { nav.navigate("bulk") }
        if (templates.isNotEmpty()) {
            SectionCard(stringResource(R.string.qr_templates)) {
                templates.forEach { template ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ nav.navigate(editorRoute("TEMPLATE", template.id)) }, Modifier.weight(1f)) { Text(template.name) }
                        TextButton({ deleting = template.id }) { Text(stringResource(R.string.delete)) }
                    }
                }
            }
        }
    }
    deleting?.let { id ->
        ConfirmDialog(stringResource(R.string.delete_template), false, {
            deleting = null
            scope.launch { graph.db.master().deleteTemplate(id) }
        }, { deleting = null }) { Text(templates.firstOrNull { it.id == id }?.name.orEmpty()) }
    }
    if (choosing) ItemChooser({ choosing = false }) { choosing = false; nav.navigate("targets/${it.id}") }
}

/** The exact item, batch, receipt, place or packet must be chosen; batches are never merged silently. */
@Composable
fun TargetScreen(itemId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val item by produceState<Item?>(null, itemId) { value = graph.db.items().get(itemId) }
    val receipts by produceState(emptyList<com.stockregister.app.data.Receipt>(), itemId) { value = graph.db.stock().receipts(itemId) }
    val rows by remember { graph.db.stock().watchStock(itemId) }.collectAsState(emptyList())

    @Composable
    fun option(text: String, route: String) = LinkRow(text) { nav.navigate(route) }

    val batches = receipts.map { it.batch }.filter { it.isNotEmpty() }.distinct()
    val locations = rows.distinctBy { it.balance.locationId }
    val packets = rows.filter { it.packetSerial != null }.distinctBy { it.balance.packetKey }
    Page(stringResource(R.string.choose_scope), onBack = { nav.popBackStack() }) {
        Text(item?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
        BigButton(stringResource(R.string.scope_item), { nav.navigate(editorRoute("ITEM", itemId)) }, tag = "scope_item")
        if (batches.isNotEmpty()) SectionCard(stringResource(R.string.grp_batch)) {
            batches.forEach { option(it, editorRoute("BATCH", itemId, it)) }
        }
        if (receipts.isNotEmpty()) SectionCard(stringResource(R.string.grp_deliveries)) {
            if (rows.distinctBy { it.balance.receiptId }.size > 1) option(stringResource(R.string.all_receipts), editorRoute("RECEIPTS", itemId))
            receipts.forEach { receipt ->
                val parts = listOf(showDate(receipt.receivedDate), receipt.batch, receipt.expiryDate?.let { showDate(it) }.orEmpty())
                option(stringResource(R.string.scope_receipt, parts.filter { it.isNotEmpty() }.joinToString(" · ")), editorRoute("RECEIPT", itemId, receipt.id))
            }
        }
        if (locations.isNotEmpty()) SectionCard(stringResource(R.string.grp_location)) {
            locations.forEach { option(it.locationName, editorRoute("LOCATION", itemId, it.balance.locationId)) }
        }
        if (packets.isNotEmpty()) SectionCard(stringResource(R.string.grp_packets)) {
            option(stringResource(R.string.all_packets), editorRoute("PACKETS", itemId))
            packets.forEach {
                option(it.packetSerial!!, editorRoute("PACKET", itemId, it.balance.receiptId, it.balance.packetKey))
            }
        }
    }
}

/** One item label each, for a chosen set of items. */
@Composable
fun BulkScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    val items by produceState(emptyList<Item>()) { value = graph.db.items().all().filter { !it.archived } }
    val shown = items.filter { query.isBlank() || it.name.contains(query.trim(), true) || it.code.contains(query.trim(), true) }
    Page(stringResource(R.string.qr_bulk), onBack = { nav.popBackStack() }, scroll = false) {
        Field(query, { query = it }, stringResource(R.string.search_items))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ chosen = (chosen + shown.map { it.id }).distinct().take(BULK_LIMIT) }) { Text(stringResource(R.string.select_all)) }
            TextButton({ chosen = emptyList() }) { Text(stringResource(R.string.clear)) }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.id }) { item ->
                val on = item.id in chosen
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Checkbox) {
                        chosen = if (on) chosen - item.id else (chosen + item.id).take(BULK_LIMIT)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(on, null, Modifier.padding(12.dp))
                    Text("${item.name} · ${item.code}")
                }
            }
        }
        BigButton(stringResource(R.string.bulk_make, chosen.size, BULK_LIMIT), {
            nav.navigate(editorRoute("ITEMS", *chosen.toTypedArray()))
        }, Modifier.padding(bottom = 12.dp), enabled = chosen.isNotEmpty())
    }
}

private const val BULK_LIMIT = 200
