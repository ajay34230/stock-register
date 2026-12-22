package com.stockregister.app.ui.qr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
    var choosing by rememberSaveable { mutableStateOf(false) }
    val templates by remember { graph.db.master().templates() }.collectAsState(emptyList())

    Page(stringResource(R.string.tab_qr)) {
        Choice(stringResource(R.string.qr_manual), stringResource(R.string.qr_manual_text), "qr_manual") { nav.navigate(editorRoute("MANUAL")) }
        Choice(stringResource(R.string.qr_inventory), stringResource(R.string.qr_inventory_text), "qr_inventory") { choosing = true }
        if (templates.isNotEmpty()) {
            SectionCard(stringResource(R.string.qr_templates)) {
                templates.forEach { template ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ nav.navigate(editorRoute("TEMPLATE", template.id)) }, Modifier.weight(1f)) { Text(template.name) }
                        TextButton({ scope.launch { graph.db.master().deleteTemplate(template.id) } }) { Text(stringResource(R.string.delete)) }
                    }
                }
            }
        }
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
    fun option(text: String, route: String) {
        OutlinedButton({ nav.navigate(route) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(text) }
    }

    Page(stringResource(R.string.choose_scope), onBack = { nav.popBackStack() }) {
        Text(item?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
        option(stringResource(R.string.scope_item), editorRoute("ITEM", itemId))
        receipts.map { it.batch }.filter { it.isNotEmpty() }.distinct().forEach {
            option(stringResource(R.string.scope_batch, it), editorRoute("BATCH", itemId, it))
        }
        receipts.forEach { receipt ->
            val name = listOf(receipt.receivedDate, receipt.batch, receipt.expiryDate.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
            option(stringResource(R.string.scope_receipt, name), editorRoute("RECEIPT", itemId, receipt.id))
        }
        rows.distinctBy { it.balance.locationId }.forEach {
            option(stringResource(R.string.scope_location, it.locationName), editorRoute("LOCATION", itemId, it.balance.locationId))
        }
        val packets = rows.filter { it.packetSerial != null }.distinctBy { it.balance.packetKey }
        if (packets.isNotEmpty()) {
            option(stringResource(R.string.all_packets), editorRoute("PACKETS", itemId))
            packets.forEach {
                option(stringResource(R.string.scope_packet, it.packetSerial!!),
                    editorRoute("PACKET", itemId, it.balance.receiptId, it.balance.packetKey))
            }
        }
    }
}
