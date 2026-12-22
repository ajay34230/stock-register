package com.stockregister.app.ui.scan

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.core.isExpired
import com.stockregister.app.core.isIsoDate
import com.stockregister.app.data.Item
import com.stockregister.app.data.LabelKind
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.qr.Resolution
import com.stockregister.app.stock.Allocation
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.inventory.Photo
import com.stockregister.app.ui.qr.editorRoute
import java.time.LocalDate
import java.time.temporal.ChronoUnit

fun keyLabel(key: String): Int? = mapOf(
    Key.NAME to R.string.key_name, Key.QUANTITY to R.string.key_quantity, Key.UNIT to R.string.key_unit,
    Key.RECEIVED to R.string.key_received, Key.MANUFACTURED to R.string.key_manufactured, Key.EXPIRY to R.string.key_expiry,
    Key.BATCH to R.string.key_batch, Key.LOCATION to R.string.key_location, Key.SUPPLIER to R.string.key_supplier,
    Key.SUPPLY_REF to R.string.key_supply_ref, Key.ITEM_ID to R.string.key_item_id, Key.SCOPE to R.string.key_scope,
    Key.REFERENCE to R.string.key_reference, Key.GENERATED to R.string.key_generated,
)[key]

@Composable
fun keyText(key: String): String = keyLabel(key)?.let { stringResource(it) } ?: key

private val groups = listOf(
    R.string.grp_stock to listOf(Key.QUANTITY, Key.UNIT, Key.SCOPE),
    R.string.grp_batch to listOf(Key.BATCH, Key.RECEIVED, Key.MANUFACTURED, Key.EXPIRY),
    R.string.grp_location to listOf(Key.LOCATION),
)

@Composable
private fun Banner(text: String, warn: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        text,
        Modifier.fillMaxWidth().background(if (warn) colors.errorContainer else colors.secondaryContainer, RoundedCornerShape(16.dp))
            .padding(14.dp).testTag("banner"),
        color = if (warn) colors.onErrorContainer else colors.onSecondaryContainer,
    )
}

@Composable
private fun FieldTables(fields: List<Pair<String, String>>) {
    val map = fields.toMap()
    val today = LocalGraph.current.clock.today()
    val grouped = groups.flatMap { it.second } + Key.NAME
    groups.forEach { (title, keys) ->
        val present = keys.filter { !map[it].isNullOrEmpty() }
        if (present.isNotEmpty()) SectionCard(stringResource(title)) {
            present.forEach { KeyValue(keyText(it), QrPayload.visible(map.getValue(it))) }
            val expiry = map[Key.EXPIRY]
            if (Key.EXPIRY in present && expiry != null && isIsoDate(expiry)) {
                KeyValue(stringResource(R.string.days_left), ChronoUnit.DAYS.between(today, LocalDate.parse(expiry)).toString())
            }
        }
    }
    val other = fields.filter { it.first !in grouped }
    if (other.isNotEmpty()) SectionCard(stringResource(R.string.grp_other)) {
        other.forEach { KeyValue(keyText(it.first), QrPayload.visible(it.second)) }
    }
}

@Composable
private fun Header(fields: Map<String, String>, item: Item?, badges: List<Status>) {
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item?.photo != null) Photo(item.photo, Modifier.size(64.dp)) else {
                Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_inventory), null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column {
                Text(QrPayload.visible(fields[Key.NAME].orEmpty()), style = MaterialTheme.typography.headlineSmall)
                fields[Key.ITEM_ID]?.let { Text(QrPayload.visible(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        fields[Key.QUANTITY]?.let {
            Text("$it ${QrPayload.visible(fields[Key.UNIT].orEmpty())}", style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("scan_quantity"))
        }
        if (badges.isNotEmpty()) Badges(badges)
    }
}

@Composable
fun ResultScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val text = rememberSaveable { graph.scanned.value }
    val parsed = remember(text) { QrPayload.parse(text) }
    val valid = parsed as? QrPayload.Parsed.Valid
    var showPrinted by rememberSaveable { mutableStateOf(false) }
    val low by produceState(false, text) {
        val item = (valid?.let { graph.labels.resolve(it) } as? Resolution.Match)?.item ?: return@produceState
        graph.db.items().summary(item.id, graph.today()).collect { value = it?.isLow == true }
    }
    val resolution by produceState<Resolution?>(null, text) { value = valid?.let { graph.labels.resolve(it) } }

    Page(stringResource(R.string.scan_result), onBack = { nav.popBackStack() }) {
        if (valid == null) {
            Banner(
                stringResource(
                    when (parsed) {
                        is QrPayload.Parsed.UnsupportedVersion -> R.string.version_banner
                        is QrPayload.Parsed.Malformed -> R.string.malformed_banner
                        else -> R.string.plain_banner
                    },
                ),
                warn = parsed !is QrPayload.Parsed.PlainText,
            )
            SectionCard { Text(QrPayload.visible(text)) }
            OutlinedButton({ nav.navigate("itemForm") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_item)) }
        } else {
            val state = resolution ?: return@Page Empty(stringResource(R.string.loading))
            val printed = valid.fields
            val match = state as? Resolution.Match
            val live = match != null && !showPrinted
            val shown = if (live) match!!.current else printed
            val map = shown.toMap()

            when (state) {
                Resolution.Mismatch -> Banner(stringResource(R.string.mismatch_banner), true)
                is Resolution.Match -> Banner(stringResource(if (showPrinted) R.string.snapshot_banner else R.string.current_banner), false)
                else -> Banner(stringResource(R.string.snapshot_banner), false)
            }
            if (match != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(showPrinted, { showPrinted = it })
                    Text(stringResource(R.string.show_printed))
                }
            }
            val badges = buildList {
                val expiry = map[Key.EXPIRY]
                if (expiry != null && isIsoDate(expiry)) {
                    if (isExpired(expiry, graph.clock.today())) add(Status.EXPIRED)
                    else if (expiry <= graph.soon()) add(Status.EXPIRING)
                }
                val free = match?.rows?.any { Allocation.eligible(listOf(it), graph.clock.today()).isNotEmpty() } == true
                if (live) add(if (free) Status.AVAILABLE else Status.ZERO)
                if (live && low) add(Status.LOW)
                if (live) match!!.rows.forEach {
                    if (it.balance.status.name == "DAMAGED") add(Status.DAMAGED)
                    if (it.balance.status.name == "QUARANTINE") add(Status.QUARANTINE)
                }
            }.distinct()
            Header(map, match?.item, badges)

            val changes = match?.comparison.orEmpty().filter { it.changed }
            if (changes.isNotEmpty()) {
                SectionCard(stringResource(R.string.changed_title)) {
                    changes.forEach {
                        Column {
                            Text(keyText(it.key), style = MaterialTheme.typography.titleSmall)
                            Text("${stringResource(R.string.printed)}: ${QrPayload.visible(it.printed)}")
                            Text("${stringResource(R.string.current)}: ${it.current.ifEmpty { "—" }}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (match != null) {
                val id = match.item.id
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ nav.navigate("receive?item=$id") }, Modifier.weight(1f)) { Text(stringResource(R.string.receive), maxLines = 1) }
                    FilledTonalButton({ nav.navigate("move/ISSUE/$id") }, Modifier.weight(1f)) { Text(stringResource(R.string.issue), maxLines = 1) }
                    OutlinedButton({ nav.navigate("move/TRANSFER/$id") }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(stringResource(R.string.transfer))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ nav.navigate("item/$id") }) { Text(stringResource(R.string.open_item)) }
                    TextButton({ nav.navigate("history?item=$id") }) { Text(stringResource(R.string.history)) }
                    TextButton({
                        val label = match.label
                        val route = when (label.kind) {
                            LabelKind.ITEM -> editorRoute("ITEM", id)
                            LabelKind.BATCH -> editorRoute("BATCH", id, label.batch.orEmpty())
                            LabelKind.RECEIPT -> editorRoute("RECEIPT", id, label.receiptId!!)
                            LabelKind.LOCATION -> editorRoute("LOCATION", id, label.locationId!!)
                            LabelKind.PACKET -> editorRoute("PACKET", id, label.receiptId!!, label.packetId!!)
                            LabelKind.SNAPSHOT -> editorRoute("MANUAL")
                        }
                        nav.navigate(route)
                    }) { Text(stringResource(R.string.reprint)) }
                }
            }
            if (live) {
                val free = Allocation.eligible(match!!.rows, graph.clock.today()).sumOf { it.balance.qtyMicro }
                val all = match.rows.sumOf { it.balance.qtyMicro }
                SectionCard(stringResource(R.string.tbl_stock)) {
                    KeyValue(stringResource(R.string.status_available), amount(free, match.item.baseUnit), highlight = true)
                    KeyValue(stringResource(R.string.status_held), amount(all - free, match.item.baseUnit))
                }
            }
            FieldTables(shown)
            if (live && match!!.rows.size > 1) {
                SectionCard(stringResource(R.string.allocations)) {
                    match.rows.forEach {
                        KeyValue(listOfNotNull(it.locationName, it.batch.ifEmpty { null }, it.packetSerial).joinToString(" · "),
                            amount(it.balance.qtyMicro, match.item.baseUnit))
                    }
                }
            }
            if (state == Resolution.Unknown) ImportDraft(map)
        }
        BigButton(stringResource(R.string.scan_again), { nav.popBackStack() })
    }
}

/** Another phone's label can seed a new item; stock is only ever added by a receipt. */
@Composable
private fun ImportDraft(fields: Map<String, String>) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val name = fields[Key.NAME].orEmpty().take(120)
    if (name.isBlank()) return
    val similar by produceState(emptyList<Item>(), name) { value = graph.db.items().search(name) }
    if (similar.isNotEmpty()) {
        SectionCard(stringResource(R.string.similar_items)) {
            similar.take(5).forEach { item -> TextButton({ nav.navigate("item/${item.id}") }) { Text("${item.name} · ${item.code}") } }
        }
    }
    OutlinedButton({
        nav.navigate("itemForm?name=${Uri.encode(name)}&unit=${Uri.encode(fields[Key.UNIT].orEmpty().take(16))}")
    }, Modifier.fillMaxWidth().testTag("import_draft")) { Text(stringResource(R.string.import_draft)) }
    Text(stringResource(R.string.import_note), style = MaterialTheme.typography.bodySmall)
}
