package com.stockregister.app.ui.count

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.data.CountLine
import com.stockregister.app.data.CountSession
import com.stockregister.app.data.CountState
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.stock.CountResult
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun CountHome() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    val locations by remember { graph.db.master().locations() }.collectAsState(emptyList())
    val drafts by remember { graph.db.counts().drafts() }.collectAsState(emptyList())
    var location by rememberSaveable { mutableStateOf(UNASSIGNED_LOCATION_ID) }
    Page(stringResource(R.string.stock_count), onBack = { nav.popBackStack() }) {
        Picker(stringResource(R.string.field_location), locations.map { it.id to it.name }, location, { location = it })
        BigButton(stringResource(R.string.count_start), {
            submit.submit({ graph.counts.start(location) }, {}) { nav.navigate("count/$it") }
        }, enabled = !submit.busy)
        drafts.forEach { draft ->
            val name = locations.firstOrNull { it.id == draft.locationId }?.name.orEmpty()
            OutlinedButton({ nav.navigate("count/${draft.id}") }, Modifier.fillMaxWidth()) {
                Text("${stringResource(R.string.count_resume)}: $name")
            }
        }
    }
}

private data class Line(val line: CountLine, val title: String, val unit: String)

@Composable
fun CountScreen(sessionId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val submit: SubmitViewModel = viewModel()
    val scope = rememberCoroutineScope()
    val opId = rememberSaveable { UUID.randomUUID().toString() }
    var version by remember { mutableStateOf(0) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val session by produceState<CountSession?>(null, version) { value = graph.db.counts().session(sessionId) }
    val lines by produceState<List<Line>?>(null, version) {
        value = graph.db.counts().lines(sessionId).map { line ->
            val receipt = graph.db.stock().receipt(line.receiptId)!!
            val item = graph.db.items().get(receipt.itemId)!!
            val packet = line.packetKey.takeIf { it.isNotEmpty() }?.let { graph.db.stock().packet(it)?.serial }
            Line(line, listOfNotNull(item.name, receipt.batch.ifEmpty { null }, packet).joinToString(" · "), item.baseUnit)
        }.sortedBy { it.title }
    }
    val refreshed = stringResource(R.string.count_refreshed)
    val done = stringResource(R.string.count_done)

    Page(stringResource(R.string.stock_count), onBack = { nav.popBackStack() }) {
        val list = lines ?: return@Page Empty(stringResource(R.string.loading))
        if (list.isEmpty()) Empty(stringResource(R.string.count_empty))
        ErrorText(notice)
        list.forEach { row ->
            val key = "${row.line.receiptId}/${row.line.packetKey}/${row.line.status}"
            var text by rememberSaveable(key) { mutableStateOf(row.line.countedMicro?.let(Qty::format).orEmpty()) }
            SectionCard {
                Text(row.title, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.count_expected, amount(row.line.expectedMicro, row.unit)))
                Field(text, {
                    text = it
                    val parsed = if (it.isBlank()) null else Qty.parse(it)
                    if (it.isBlank() || parsed != null) scope.launch {
                        graph.counts.setCounted(row.line, parsed)
                        version++
                    }
                }, "${stringResource(R.string.count_counted)} (${row.unit})", number = true)
                val counted = row.line.countedMicro
                if (counted == null) {
                    Text(stringResource(R.string.count_not), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (counted != row.line.expectedMicro) {
                    val diff = counted - row.line.expectedMicro
                    val sign = if (diff < 0) "−" else "+"
                    Text(stringResource(R.string.count_variance, sign + amount(kotlin.math.abs(diff), row.unit)),
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (session?.state == CountState.DRAFT) {
            BigButton(stringResource(R.string.count_approve), { confirming = true }, enabled = !submit.busy)
            TextButton({ scope.launch { graph.counts.cancel(sessionId); nav.popBackStack() } }) {
                Text(stringResource(R.string.count_discard))
            }
        }
    }

    if (confirming) {
        val differing = lines.orEmpty().count { it.line.countedMicro != null && it.line.countedMicro != it.line.expectedMicro }
        val reason = stringResource(R.string.stock_count)
        ConfirmDialog(stringResource(R.string.count_approve), submit.busy, {
            submit.submit({ graph.counts.approve(sessionId, opId, reason) }, { confirming = false }) { result ->
                confirming = false
                when (result) {
                    CountResult.Refreshed -> { notice = refreshed; version++ }
                    is CountResult.Posted, CountResult.NotDraft -> {
                        graph.message.value = done
                        nav.popBackStack()
                    }
                }
            }
        }, { confirming = false }) {
            Text(stringResource(R.string.count_approve_text, differing))
        }
    }
}
