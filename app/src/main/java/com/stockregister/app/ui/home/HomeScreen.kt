package com.stockregister.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.data.ItemSummary
import com.stockregister.app.data.OpType
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.stock.ItemChooser
import com.stockregister.app.ui.theme.*

/** Totals per compatible unit: grams join kilograms and millilitres join litres; nothing else mixes. */
fun unitTotals(items: List<ItemSummary>): List<Pair<String, Long>> = items
    .groupBy {
        when (it.item.baseUnit) { "g" -> "kg"; "mL" -> "L"; else -> it.item.baseUnit }
    }
    .map { (unit, list) ->
        unit to list.sumOf { s -> if (s.item.baseUnit == "g" || s.item.baseUnit == "mL") s.onHandMicro / 1000 else s.onHandMicro }
    }
    .sortedBy { it.first }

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

    var choosing by rememberSaveable { mutableStateOf(false) }

    fun openList(filter: String) {
        graph.inventoryFilter.value = filter
        nav.openTab(Tab.INVENTORY, fresh = true)
    }

    @Composable
    fun status(status: Status, count: Int, modifier: Modifier) {
        val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        Stat(stringResource(status.label), count, painterResource(status.icon), if (dark) status.dark else status.light,
            modifier.testTag("stat_$status")) { openList(status.name) }
    }

    Page(stringResource(R.string.app_name)) {
        val list = items ?: return@Page Empty(stringResource(R.string.loading))
        if (list.isEmpty()) {
            SectionCard(stringResource(R.string.home_welcome), Modifier.outlined()) {
                Text(stringResource(R.string.home_welcome_text))
                BigButton(stringResource(R.string.add_item), { nav.navigate("itemForm") }, tag = "add_item")
                OutlinedButton({ nav.openTab(Tab.SCAN) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.scan)) }
                OutlinedButton({ nav.openTab(Tab.QR) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.make_qr)) }
            }
            return@Page
        }
        Stat(stringResource(R.string.home_items), list.size, painterResource(R.drawable.ic_inventory), MaterialTheme.colorScheme.primary,
            Modifier.fillMaxWidth().testTag("stat_ALL")) { openList("ALL") }
        TileRow({ status(Status.LOW, list.count { it.isLow }, it) }, { status(Status.ZERO, list.count { it.isZero }, it) })
        TileRow(
            { status(Status.EXPIRING, list.count { s -> s.nextExpiry != null && s.nextExpiry <= soon }, it) },
            { status(Status.EXPIRED, list.count { s -> s.expiredMicro > 0 }, it) },
        )
        TileRow(
            {
                Stat(stringResource(R.string.home_received_today), received, rememberVectorPainter(InIcon), MaterialTheme.colorScheme.primary,
                    it.testTag("stat_received")) { nav.navigate("history?type=RECEIVE") }
            },
            {
                Stat(stringResource(R.string.home_issued_today), issued, rememberVectorPainter(OutIcon), MaterialTheme.colorScheme.primary,
                    it.testTag("stat_issued")) { nav.navigate("history?type=ISSUE") }
            },
        )
        SectionCard(stringResource(R.string.home_quantities), Modifier.outlined()) {
            unitTotals(list).forEach { (unit, total) -> KeyValue(unit, amount(total, unit), highlight = true) }
        }
        SectionCard(stringResource(R.string.home_quick), Modifier.outlined()) {
            ButtonRow(
                { Button({ nav.navigate("receive") }, it.testTag("quick_receive"), contentPadding = TightButton) { ButtonText(R.string.receive) } },
                { FilledTonalButton({ choosing = true }, it.testTag("quick_issue"), contentPadding = TightButton) { ButtonText(R.string.issue) } },
                { OutlinedButton({ nav.navigate("itemForm") }, it.testTag("quick_add"), contentPadding = TightButton) { ButtonText(R.string.add_item) } },
            )
        }
    }
    if (choosing) ItemChooser({ choosing = false }) { choosing = false; nav.navigate("move/ISSUE/${it.id}") }
}

@Composable
private fun ButtonText(label: Int) = Text(stringResource(label), textAlign = TextAlign.Center)

/** Two tiles of the same height. */
@Composable
private fun TileRow(left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        left(Modifier.weight(1f).fillMaxHeight())
        right(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Stat(label: String, value: Int, icon: Painter, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick, modifier.heightIn(min = 88.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = cardBorder()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, null, Modifier.background(color.copy(alpha = 0.12f), CircleShape).padding(7.dp).size(20.dp), tint = color)
                Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = color)
            }
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
