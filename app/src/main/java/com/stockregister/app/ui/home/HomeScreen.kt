package com.stockregister.app.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.data.ItemSummary
import com.stockregister.app.data.OpType
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*

/** Totals per compatible unit: grams join kilograms and millilitres join litres; nothing else mixes. */
fun unitTotals(items: List<ItemSummary>): List<Pair<String, Long>> = items
    .groupBy {
        when (it.item.baseUnit) { "g" -> "kg"; "mL" -> "L"; else -> it.item.baseUnit }
    }
    .map { (unit, list) ->
        unit to list.sumOf { s -> if (s.item.baseUnit == "g" || s.item.baseUnit == "mL") s.onHandMicro / 1000 else s.onHandMicro }
    }
    .sortedBy { it.first }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val day = rememberToday()
    val today = day.toString()
    val soon = day.plusDays(30).toString()
    val items by remember(today) { graph.db.items().summaries(today) }.collectAsState(initial = null)
    val received by remember(today) { graph.db.stock().opsOn(today, OpType.RECEIVE) }.collectAsState(0)
    val issued by remember(today) { graph.db.stock().opsOn(today, OpType.ISSUE) }.collectAsState(0)

    fun openList(filter: String) {
        graph.inventoryFilter.value = filter
        nav.openTab(Tab.INVENTORY, fresh = true)
    }

    Page(stringResource(R.string.app_name)) {
        val list = items ?: return@Page Empty(stringResource(R.string.loading))
        if (list.isEmpty()) {
            SectionCard(stringResource(R.string.home_welcome)) {
                Text(stringResource(R.string.home_welcome_text))
                BigButton(stringResource(R.string.add_item), { nav.navigate("itemForm") }, tag = "add_item")
                OutlinedButton({ nav.openTab(Tab.SCAN) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.scan)) }
                OutlinedButton({ nav.openTab(Tab.QR) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.make_qr)) }
            }
            return@Page
        }
        val cards = listOf(
            Triple(R.string.home_items, list.size, "ALL"),
            Triple(R.string.status_low, list.count { it.isLow }, "LOW"),
            Triple(R.string.status_zero, list.count { it.isZero }, "ZERO"),
            Triple(R.string.status_expiring, list.count { it.nextExpiry != null && it.nextExpiry <= soon }, "EXPIRING"),
            Triple(R.string.status_expired, list.count { it.expiredMicro > 0 }, "EXPIRED"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
            cards.forEach { (label, count, filter) ->
                Stat(stringResource(label), count, Modifier.weight(1f).testTag("stat_$filter")) { openList(filter) }
            }
            Stat(stringResource(R.string.home_received_today), received, Modifier.weight(1f)) { nav.navigate("history?type=RECEIVE") }
            Stat(stringResource(R.string.home_issued_today), issued, Modifier.weight(1f)) { nav.navigate("history?type=ISSUE") }
        }
        SectionCard(stringResource(R.string.home_quantities)) {
            unitTotals(list).forEach { (unit, total) -> KeyValue(unit, amount(total, unit), highlight = true) }
        }
        SectionCard(stringResource(R.string.home_quick)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ nav.navigate("receive") }, Modifier.weight(1f)) { Text(stringResource(R.string.receive)) }
                FilledTonalButton({ nav.navigate("itemForm") }, Modifier.weight(1f)) { Text(stringResource(R.string.add_item)) }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick, modifier.heightIn(min = 76.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
