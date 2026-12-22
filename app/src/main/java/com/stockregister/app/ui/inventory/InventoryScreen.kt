package com.stockregister.app.ui.inventory

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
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
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.collectAsLazyPagingItems
import com.stockregister.app.R
import com.stockregister.app.data.ItemSummary
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*

fun statusesOf(s: ItemSummary, soon: String): List<Status> = buildList {
    if (s.availableMicro > 0) add(Status.AVAILABLE)
    if (s.isZero) add(Status.ZERO)
    if (s.isLow) add(Status.LOW)
    if (s.nextExpiry != null && s.nextExpiry <= soon) add(Status.EXPIRING)
    if (s.expiredMicro > 0) add(Status.EXPIRED)
}

private val filters = listOf(
    "ALL" to R.string.filter_all, "IN_STOCK" to R.string.filter_in_stock, "LOW" to R.string.filter_low,
    "ZERO" to R.string.filter_zero, "EXPIRING" to R.string.filter_expiring, "EXPIRED" to R.string.filter_expired,
    "ARCHIVED" to R.string.filter_archived,
)

/** Escapes LIKE wildcards so a search for "5%" means the text itself. */
fun likeEscape(text: String) = text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

@Composable
fun InventoryScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("NAME") }
    var category by rememberSaveable { mutableStateOf("") }
    val filter by graph.inventoryFilter.collectAsState()
    val categories by remember { graph.db.items().categories() }.collectAsState(emptyList())
    val day = rememberToday()
    val soon = day.plusDays(30).toString()
    val pager = remember(query, sort, category, filter, day) {
        Pager(PagingConfig(pageSize = 30)) {
            graph.db.items().page(day.toString(), soon, likeEscape(query), category, filter, sort)
        }.flow
    }
    val items = pager.collectAsLazyPagingItems()

    Page(stringResource(R.string.tab_inventory), scroll = false, actions = {
        IconButton({ nav.navigate("itemForm") }, Modifier.testTag("add_item")) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_item))
        }
    }) {
        Field(query, { query = it }, stringResource(R.string.search_hint), tag = "search")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { (key, label) ->
                FilterChip(filter == key, { graph.inventoryFilter.value = key }, { Text(stringResource(label)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Picker(
                stringResource(R.string.sort),
                listOf("NAME" to stringResource(R.string.sort_name), "CODE" to stringResource(R.string.sort_code),
                    "QTY" to stringResource(R.string.sort_qty), "EXPIRY" to stringResource(R.string.sort_expiry)),
                sort, { sort = it }, Modifier.weight(1f),
            )
            if (categories.isNotEmpty()) {
                Picker(
                    stringResource(R.string.field_category),
                    listOf("" to stringResource(R.string.all_categories)) + categories.map { it to it },
                    category, { category = it }, Modifier.weight(1f),
                )
            }
            if (query.isNotEmpty() || filter != "ALL" || category.isNotEmpty()) {
                TextButton({ query = ""; category = ""; graph.inventoryFilter.value = "ALL" }) {
                    Text(stringResource(R.string.clear_filters))
                }
            }
        }
        if (items.itemCount == 0) Empty(stringResource(R.string.empty_inventory))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(items.itemCount) { index ->
                val summary = items[index] ?: return@items
                ItemCard(summary, soon) { nav.navigate("item/${summary.item.id}") }
            }
        }
    }
}

@Composable
private fun ItemCard(s: ItemSummary, soon: String, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth().testTag("item_${s.item.name}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(s.item.name, style = MaterialTheme.typography.titleMedium)
                    Text(listOf(s.item.code, s.item.category).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(amount(s.availableMicro, s.item.baseUnit), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            if (s.heldMicro > 0) {
                Text("${stringResource(R.string.status_held)}: ${amount(s.heldMicro, s.item.baseUnit)}",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Badges(statusesOf(s, soon))
        }
    }
}
