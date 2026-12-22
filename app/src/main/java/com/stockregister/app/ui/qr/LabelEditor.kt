package com.stockregister.app.ui.qr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.data.Template
import com.stockregister.app.print.*
import com.stockregister.app.qr.LabelTarget
import com.stockregister.app.qr.QrCodec
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.sys.Photos
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.scan.keyText
import com.stockregister.app.ui.scan.keyLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val presets = listOf("50" to "30", "63.5" to "38.1", "70" to "40", "100" to "50")

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private val DraftSaver = Saver<MutableState<LabelDraft?>, String>(
    save = { it.value?.toJson() ?: "" },
    restore = { mutableStateOf(if (it.isEmpty()) null else LabelDraft.fromJson(it)) },
)

/** [decoded] is what a reader really gets from the picture; null when it cannot be read. */
private data class Preview(val bitmap: Bitmap, val report: RenderReport, val decoded: String?)

/** Builds the starting content for a route made by [editorRoute]. Extra drafts are bulk packet labels. */
private suspend fun load(graph: com.stockregister.app.AppGraph, parts: List<String>, manualId: String): List<LabelDraft> {
    suspend fun linked(target: LabelTarget) = LabelDraft.from(graph.labels.forTarget(target).fields)
    return when (parts[0]) {
        "ITEM" -> listOf(linked(LabelTarget.Item(parts[1])))
        "BATCH" -> listOf(linked(LabelTarget.Batch(parts[1], parts[2])))
        "RECEIPT" -> listOf(linked(LabelTarget.Receipt(parts[1], parts[2])))
        "LOCATION" -> listOf(linked(LabelTarget.Location(parts[1], parts[2])))
        "PACKET" -> listOf(linked(LabelTarget.Packet(parts[1], parts[2], parts[3])))
        "ITEMS" -> parts.drop(1).map { linked(LabelTarget.Item(it)) }
        "RECEIPTS" -> graph.db.stock().stock(parts[1]).map { it.balance.receiptId }.distinct()
            .map { linked(LabelTarget.Receipt(parts[1], it)) }
        "PACKETS" -> graph.db.stock().stock(parts[1]).filter { it.packetSerial != null }.distinctBy { it.balance.packetKey }
            .map { linked(LabelTarget.Packet(parts[1], it.balance.receiptId, it.balance.packetKey)) }
        else -> {
            val manual = listOf(
                Key.NAME to "", Key.QUANTITY to "", Key.UNIT to "", Key.RECEIVED to graph.today(), Key.EXPIRY to "",
                Key.BATCH to "", Key.LOCATION to "", Key.SCOPE to "Snapshot", Key.REFERENCE to manualId,
                Key.GENERATED to graph.labels.generatedNow(),
            )
            val saved = if (parts[0] == "TEMPLATE") graph.db.master().templates().let { flow ->
                flow.first().firstOrNull { it.id == parts[1] }
            } else null
            if (saved == null) listOf(LabelDraft.from(manual)) else {
                val template = LabelDraft.fromJson(saved.specJson)
                val fresh = manual.toMap()
                // A template keeps its wording and layout but never an earlier label's identity or time.
                listOf(template.copy(fields = template.fields.map {
                    if (it.key == Key.REFERENCE || it.key == Key.GENERATED || it.key == Key.SCOPE) it.copy(value = fresh.getValue(it.key)) else it
                }))
            }
        }
    }
}

@Composable
fun LabelEditor(route: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val parts = remember(route) { route.split('\u001F') }
    val manual = parts[0] == "MANUAL" || parts[0] == "TEMPLATE"
    val manualId = rememberSaveable { UUID.randomUUID().toString() }
    val draftState = rememberSaveable(saver = DraftSaver) { mutableStateOf<LabelDraft?>(null) }
    var others by remember { mutableStateOf(listOf<LabelDraft>()) }
    var customName by rememberSaveable { mutableStateOf("") }
    var naming by rememberSaveable { mutableStateOf(false) }
    var templateName by rememberSaveable { mutableStateOf("") }
    var bluetooth by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(route) {
        val loaded = load(graph, parts, manualId)
        if (draftState.value == null) draftState.value = loaded.firstOrNull() ?: LabelDraft()
        others = loaded.drop(1)
    }
    val draft = draftState.value
    fun update(change: LabelDraft) { draftState.value = change }

    val names = remember { mutableMapOf<String, String>() }
    QrPayload.fixedKeys.forEach { key -> keyLabel(key)?.let { names[key] = stringResource(it) } }
    val logoPath = draft?.logo?.takeIf { it.isNotEmpty() }?.let { Photos.file(context, it).path }

    val encoded = draft?.payload()
    val payload = (encoded as? QrPayload.Encoded.Ok)?.text
    val hasName = draft?.fields?.firstOrNull { it.key == Key.NAME }?.value?.isNotBlank() == true
    val spec = if (draft != null && payload != null && hasName && draft.sizeValid) draft.spec(payload, logoPath) { names[it] ?: it } else null

    // Bulk packet labels share this layout but keep their own values.
    fun allSpecs(): List<LabelSpec> = listOfNotNull(spec) + others.mapNotNull { other ->
        val merged = draft!!.copy(
            title = other.title,
            fields = other.fields.map { f -> draft.fields.firstOrNull { it.key == f.key }?.let { f.copy(print = it.print, inQr = it.inQr) } ?: f },
        )
        (merged.payload() as? QrPayload.Encoded.Ok)?.let { merged.spec(it.text, logoPath) { k -> names[k] ?: k } }
    }

    val preview by produceState<Preview?>(null, spec) {
        value = spec?.let {
            withContext(Dispatchers.Default) {
                val (bitmap, report) = graph.renderer.bitmap(it)
                Preview(bitmap, report, QrCodec.decode(bitmap))
            }
        }
    }
    val places = if (spec != null && draft!!.paperValid) SheetLayout.place(spec, draft.sheet(), draft.sheet().copies * (1 + others.size)) else emptyList()
    val blocked = spec == null || places.isEmpty() || preview == null || preview?.decoded != spec.payload || preview?.report?.density == Density.TOO_DENSE

    val exported = stringResource(R.string.done_exported)
    val printFailed = stringResource(R.string.err_print)
    val sent = stringResource(R.string.sent_printer)
    val saveFailed = stringResource(R.string.err_save)

    suspend fun keepRecord() {
        if (manual && payload != null) graph.labels.saveSnapshot(manualId, payload)
    }

    fun export(uri: Uri, pdf: Boolean) = scope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)!!.use { out ->
                    if (pdf) Output.writePdf(graph.renderer, allSpecs(), draft!!.sheet(), out)
                    else check(graph.renderer.bitmap(spec!!).first.compress(Bitmap.CompressFormat.PNG, 100, out))
                }
            }
            keepRecord()
        }.onSuccess { graph.message.value = exported }.onFailure { graph.message.value = saveFailed }
    }
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { it?.let { uri -> export(uri, false) } }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let { uri -> export(uri, true) } }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val stored = withContext(Dispatchers.IO) { Photos.import(context.applicationContext, uri) }
            if (stored != null) draftState.value?.let { update(it.copy(logo = stored)) }
        }
    }
    val btPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) bluetooth = true }

    fun makePdf(then: (java.io.File) -> Unit) = scope.launch {
        runCatching {
            val file = withContext(Dispatchers.IO) {
                Output.shareFile(context, "labels.pdf").also { f -> f.outputStream().use { Output.writePdf(graph.renderer, allSpecs(), draft!!.sheet(), it) } }
            }
            keepRecord()
            then(file)
        }.onFailure { graph.message.value = printFailed }
    }

    Page(stringResource(R.string.editor_title), onBack = { nav.popBackStack() }) {
        if (draft == null) return@Page Empty(stringResource(R.string.loading))

        SectionCard(stringResource(R.string.preview)) {
            val shown = preview
            if (spec != null && shown != null) {
                Image(shown.bitmap.asImageBitmap(), null,
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant).testTag("preview"),
                    contentScale = ContentScale.Fit)
                if (shown.report.density == Density.TOO_DENSE || shown.decoded != spec.payload) Text(stringResource(R.string.err_dense), color = MaterialTheme.colorScheme.error)
                if (shown.report.density == Density.DENSE) Text(stringResource(R.string.warn_dense), color = MaterialTheme.colorScheme.error)
                if (shown.report.clipped) Text(stringResource(R.string.warn_clipped), color = MaterialTheme.colorScheme.error)
                if (places.isEmpty()) Text(stringResource(R.string.err_fit), color = MaterialTheme.colorScheme.error)
                else Text(stringResource(R.string.pages_summary, places.size, SheetLayout.pages(places)))
            } else {
                Text(stringResource(if (!hasName) R.string.err_name else R.string.err_value))
            }
            when (encoded) {
                is QrPayload.Encoded.TooLong -> ErrorText(stringResource(R.string.err_too_long, encoded.longest.joinToString { names[it] ?: it }))
                is QrPayload.Encoded.BadKey -> ErrorText(stringResource(R.string.err_bad_key, encoded.key))
                else -> Unit
            }
        }

        SectionCard {
            Field(draft.title, { update(draft.copy(title = it)) }, stringResource(R.string.label_title))
            draft.fields.forEachIndexed { index, field ->
                fun set(change: DraftField) = update(draft.copy(fields = draft.fields.toMutableList().also { it[index] = change }))
                if (field.key !in setOf(Key.SCOPE, Key.REFERENCE, Key.GENERATED)) {
                    if (manual) {
                        Field(field.value, {
                            val next = draft.fields.toMutableList().also { list -> list[index] = field.copy(value = it) }
                            // The title follows the name until the user writes a different one.
                            val title = if (field.key == Key.NAME && draft.title == field.value) it else draft.title
                            update(draft.copy(fields = next, title = title))
                        }, keyText(field.key), tag = "field_${field.key}")
                    } else {
                        KeyValue(keyText(field.key), field.value)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Checkbox(field.print, { set(field.copy(print = it)) })
                        Text(stringResource(R.string.field_print))
                        Spacer(Modifier.width(12.dp))
                        Checkbox(field.inQr, { set(field.copy(inQr = it)) }, enabled = field.key !in LabelDraft.locked)
                        Text(stringResource(R.string.field_in_qr))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(customName, { customName = it }, stringResource(R.string.custom_name), Modifier.weight(1f))
                TextButton({
                    val key = customName.trim()
                    if (key.isNotEmpty() && draft.fields.none { it.key.equals(key, true) }) {
                        val at = draft.fields.indexOfFirst { it.key == Key.SCOPE }.let { if (it < 0) draft.fields.size else it }
                        update(draft.copy(fields = draft.fields.toMutableList().also { it.add(at, DraftField(key, "", true, true)) }))
                        customName = ""
                    }
                }) { Text(stringResource(R.string.custom_add)) }
            }
            if (!manual) {
                // Extra fields typed on a linked label can be filled in here.
                draft.fields.forEachIndexed { index, field ->
                    if (field.key !in QrPayload.fixedKeys) {
                        Field(field.value, { v -> update(draft.copy(fields = draft.fields.toMutableList().also { it[index] = field.copy(value = v) })) }, field.key)
                    }
                }
            }
        }

        SectionCard(stringResource(R.string.label_size)) {
            val current = draft.widthMm to draft.heightMm
            Picker(
                stringResource(R.string.label_size),
                presets.map { it to "${it.first} × ${it.second} mm" } + (("" to "") to stringResource(R.string.size_custom)),
                if (current in presets) current else ("" to ""),
                { if (it.first.isNotEmpty()) update(draft.copy(widthMm = it.first, heightMm = it.second)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(draft.widthMm, { update(draft.copy(widthMm = it)) }, stringResource(R.string.width_mm), Modifier.weight(1f))
                Field(draft.heightMm, { update(draft.copy(heightMm = it)) }, stringResource(R.string.height_mm), Modifier.weight(1f))
            }
            Picker(
                stringResource(R.string.paper),
                Paper.entries.map {
                    it to when (it) {
                        Paper.ROLL -> stringResource(R.string.paper_roll)
                        Paper.CUSTOM -> stringResource(R.string.size_custom)
                        else -> it.label
                    }
                },
                draft.paper, { update(draft.copy(paper = it)) }, tag = "paper",
            )
            if (draft.paper == Paper.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(draft.pageWidthMm, { update(draft.copy(pageWidthMm = it)) }, stringResource(R.string.page_width_mm), Modifier.weight(1f))
                    Field(draft.pageHeightMm, { update(draft.copy(pageHeightMm = it)) }, stringResource(R.string.page_height_mm), Modifier.weight(1f))
                }
                if (!draft.paperValid) ErrorText(stringResource(R.string.err_page_size))
            }
            if (!draft.roll) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.landscape), Modifier.weight(1f))
                    Switch(draft.landscape, { update(draft.copy(landscape = it)) })
                }
                val perPage = if (spec != null && draft.paperValid) SheetLayout.columns(spec, draft.sheet()) * SheetLayout.rows(spec, draft.sheet()) else 0
                if (perPage > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.per_page, perPage), Modifier.weight(1f).testTag("per_page"))
                    if (others.isEmpty()) TextButton({ update(draft.copy(copies = perPage.toString(), start = "1")) }, Modifier.testTag("fill_page")) {
                        Text(stringResource(R.string.fill_page))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(draft.copies, { update(draft.copy(copies = it)) }, stringResource(R.string.copies), Modifier.weight(1f))
                if (!draft.roll) Field(draft.start, { update(draft.copy(start = it)) }, stringResource(R.string.start_position), Modifier.weight(1f))
            }
            if (!draft.roll) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(draft.marginMm, { update(draft.copy(marginMm = it)) }, stringResource(R.string.margin_mm), Modifier.weight(1f))
                    Field(draft.gapMm, { update(draft.copy(gapMm = it)) }, stringResource(R.string.gap_mm), Modifier.weight(1f))
                }
            }
            Picker(stringResource(R.string.font_size), listOf(6, 7, 8, 10, 12, 14).map { it to "$it pt" }, draft.fontPt, { update(draft.copy(fontPt = it)) })
            Row {
                TextButton({ logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(stringResource(R.string.logo_add))
                }
                if (draft.logo.isNotEmpty()) TextButton({ update(draft.copy(logo = "")) }) { Text(stringResource(R.string.logo_remove)) }
            }
        }

        SectionCard(stringResource(R.string.decoded_text)) {
            Text(QrPayload.visible(preview?.decoded ?: ""), Modifier.testTag("decoded"), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.qr_public), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ savePng.launch("label.png") }, Modifier.weight(1f), enabled = !blocked) { Text(stringResource(R.string.export_png)) }
            OutlinedButton({ savePdf.launch("labels.pdf") }, Modifier.weight(1f), enabled = !blocked) { Text(stringResource(R.string.export_pdf)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ makePdf { Output.share(context, it, "application/pdf") } }, Modifier.weight(1f), enabled = !blocked) {
                Text(stringResource(R.string.share))
            }
            FilledTonalButton({
                if (BluetoothPrinter.needsPermission(context)) btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) else bluetooth = true
            }, Modifier.weight(1f), enabled = !blocked) { Text(stringResource(R.string.bt_print)) }
        }
        BigButton(stringResource(R.string.print), {
            makePdf { file -> context.activity()?.let { Output.print(it, file, draft.title.ifBlank { "Labels" }, draft.sheet(), spec!!, SheetLayout.pages(places)) } }
        }, enabled = !blocked, tag = "print")
        TextButton({ naming = true; templateName = draft.title }) { Text(stringResource(R.string.save_template)) }
    }

    if (naming && draft != null) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.save_template)) },
            text = { Field(templateName, { templateName = it }, stringResource(R.string.template_name)) },
            confirmButton = {
                Button({
                    val name = templateName.trim()
                    if (name.isNotEmpty()) scope.launch {
                        val old = graph.db.master().templates().first().firstOrNull { it.name == name }
                        graph.db.master().putTemplate(Template(old?.id ?: UUID.randomUUID().toString(), name, draft.toJson(), graph.clock.now()))
                        naming = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (bluetooth && spec != null && draft != null) {
        var language by rememberSaveable { mutableStateOf("TSPL") }
        LaunchedEffect(Unit) { graph.db.master().setting("printer")?.let { language = it } }
        val printers = remember { BluetoothPrinter.paired(context) }
        AlertDialog(
            onDismissRequest = { bluetooth = false },
            title = { Text(stringResource(R.string.bt_choose)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker(stringResource(R.string.bt_language), listOf("TSPL" to "TSPL", "ESCPOS" to "ESC/POS"), language, { language = it })
                    if (printers.isEmpty()) Text(stringResource(R.string.bt_none))
                    printers.forEach { printer ->
                        Text(printer.name, Modifier.fillMaxWidth().clickable {
                            bluetooth = false
                            graph.scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        val copies = draft.sheet().copies
                                        allSpecs().forEach { label ->
                                            val raster = BluetoothPrinter.raster(graph.renderer.bitmap(label, 203).first)
                                            val data = if (language == "TSPL") PrinterCommands.tspl(raster, label.widthMm, label.heightMm, copies)
                                            else PrinterCommands.escPos(raster, copies)
                                            BluetoothPrinter.send(context.applicationContext, printer.address, data)
                                        }
                                    }
                                    keepRecord()
                                }.onSuccess { graph.message.value = sent }.onFailure { graph.message.value = printFailed }
                            }
                        }.padding(vertical = 12.dp))
                    }
                    Text(stringResource(R.string.bt_test_note), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ bluetooth = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}
