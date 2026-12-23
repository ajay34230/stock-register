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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stockregister.app.AppGraph
import com.stockregister.app.R
import com.stockregister.app.data.LABEL_LAYOUT_SETTING
import com.stockregister.app.data.Setting
import com.stockregister.app.data.Template
import com.stockregister.app.print.*
import com.stockregister.app.qr.LabelTarget
import com.stockregister.app.qr.QrCodec
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.sys.Photos
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.inventory.readCustom
import com.stockregister.app.ui.scan.keyLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private data class Preset(val width: String, val height: String, val roll: Boolean = false)

/** Roll sizes keep to the printable width of the common 58 mm and 80 mm printers. */
private val roll58 = Preset("48", "60", true)
private val roll80 = Preset("72", "50", true)
private val presets = listOf(Preset("50", "30"), Preset("63.5", "38.1"), Preset("70", "40"), Preset("100", "50"), roll58, roll80)

private const val PREVIEW_WAIT_MS = 200L
private const val NAMES_SHOWN = 10

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private val DraftSaver = Saver<MutableState<LabelDraft?>, String>(
    save = { it.value?.toJson() ?: "" },
    restore = { mutableStateOf(if (it.isEmpty()) null else LabelDraft.fromJson(it)) },
)

private data class Preview(val spec: LabelSpec, val bitmap: Bitmap)

/** [decoded] is what a reader really gets from the picture; null when it cannot be read. */
private data class Check(val report: RenderReport, val decoded: String?) {
    fun readable(spec: LabelSpec) = report.density != Density.TOO_DENSE && decoded == spec.payload
}

/** Checked labels and the values they were made from, so later typing cannot change a running job. */
private class Ready(val draft: LabelDraft, val specs: List<LabelSpec>, val sheet: SheetSpec, val pages: Int)

/** Content for a route made by [editorRoute]. More than one draft means bulk labels. */
private suspend fun load(graph: AppGraph, parts: List<String>, manualId: String): List<LabelDraft> {
    val layout = graph.db.master().setting(LABEL_LAYOUT_SETTING)
    suspend fun linked(target: LabelTarget): LabelDraft {
        val receipt = (target as? LabelTarget.Receipt)?.receiptId ?: (target as? LabelTarget.Packet)?.receiptId
        // The receipt's own value comes first where both use one name.
        val custom = listOfNotNull(receipt?.let { graph.db.stock().receipt(it)?.customJson }, graph.db.items().get(target.itemId)?.customJson)
        return LabelDraft.from(graph.labels.forTarget(target).fields, custom.flatMap(::readCustom)).withLayout(layout)
    }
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
            val manual = LabelDraft.from(listOf(
                Key.NAME to "", Key.QUANTITY to "", Key.UNIT to "", Key.RECEIVED to graph.today(), Key.EXPIRY to "",
                Key.BATCH to "", Key.LOCATION to "", Key.SCOPE to "Snapshot", Key.REFERENCE to manualId,
                Key.GENERATED to graph.labels.generatedNow(),
            ))
            val saved = if (parts[0] == "TEMPLATE") graph.db.master().templates().first().firstOrNull { it.id == parts[1] } else null
            listOf(if (saved == null) manual.withLayout(layout) else LabelDraft.fromTemplate(saved.specJson, manual))
        }
    }.map { if (it.logo.isEmpty() || Photos.file(graph.context, it.logo).exists()) it else it.copy(logo = "") }
}

/** Tells one label of a bulk job from the others. */
private fun nameOf(draft: LabelDraft): String =
    QrPayload.visible(listOf(Key.NAME, Key.ITEM_ID, Key.BATCH, Key.RECEIVED).map { draft[it] }.filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "—" })

private fun shortMm(value: Float): String = (Math.floor(value.coerceAtLeast(0f) * 10.0) / 10).toString().removeSuffix(".0")

/** Why this label cannot be printed, or null. A wrong size is reported beside the size itself. */
@Composable
private fun problemText(draft: LabelDraft, spec: LabelSpec?, check: Check?, names: Map<String, String>): String? {
    if (!draft.named) return stringResource(R.string.err_name)
    if (!draft.quantityValid) return stringResource(R.string.err_label_quantity)
    if (spec != null) return if (check == null || check.readable(spec)) null else stringResource(R.string.err_dense)
    return when (val encoded = draft.payload()) {
        is QrPayload.Encoded.TooLong ->
            stringResource(R.string.err_too_long, encoded.longest.joinToString { names[it] ?: QrPayload.visible(it) })
        is QrPayload.Encoded.BadKey -> stringResource(R.string.err_bad_key, QrPayload.visible(encoded.key))
        is QrPayload.Encoded.Ok -> if (draft.payloadText() == null) stringResource(R.string.err_label_text) else null
    }
}

/** Short fields side by side, or stacked where their labels would be cut. */
@Composable
private fun SideBySide(vararg fields: @Composable (Modifier) -> Unit, align: Alignment.Vertical = Alignment.Top) {
    if (isCompact()) fields.forEach { it(Modifier) }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = align) { fields.forEach { it(Modifier.weight(1f)) } }
}

@Composable
private fun NameList(title: String, lines: List<String>) {
    Text(title, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
    lines.take(NAMES_SHOWN).forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if (lines.size > NAMES_SHOWN) Text(stringResource(R.string.rem_more, lines.size - NAMES_SHOWN), style = MaterialTheme.typography.bodySmall)
}

@Composable
fun LabelEditor(route: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val job: SubmitViewModel = viewModel()
    val parts = remember(route) { route.split('\u001F') }
    val manual = parts[0] == "MANUAL" || parts[0] == "TEMPLATE"
    val manualId = rememberSaveable { UUID.randomUUID().toString() }
    val draftState = rememberSaveable(saver = DraftSaver) { mutableStateOf<LabelDraft?>(null) }
    /** The other labels of a bulk job; null until they are loaded, also after the page is restored. */
    var others by remember { mutableStateOf<List<LabelDraft>?>(null) }
    var leftOut by rememberSaveable { mutableStateOf(listOf<String>()) }
    /** Text of this standalone label as it was last printed or saved. */
    var printed by remember { mutableStateOf<String?>(null) }
    var kept by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var bluetooth by rememberSaveable { mutableStateOf(false) }
    /** Where to save, as kind and address: the file picker can come back before the labels are loaded again. */
    var saving by rememberSaveable { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(route) {
        val loaded = load(graph, parts, manualId)
        val restored = draftState.value
        if (restored != null && !manual) {
            // Stock can have changed while this page was away.
            LabelDraft.lead(loaded.filter { it.reference !in leftOut })?.takeIf { it.reference == restored.reference }?.let { now ->
                val change = restored.refreshed(now)
                if (kept == restored.typed) kept = change.typed
                draftState.value = change
            }
        }
        if (restored == null) draftState.value = (LabelDraft.lead(loaded) ?: LabelDraft()).also { kept = it.typed }
        val lead = draftState.value!!.reference
        others = if (manual) emptyList() else loaded.filter { it.reference != lead && it.reference !in leftOut }
    }
    val draft = draftState.value
    fun fresh(change: LabelDraft) = change.freshIfChanged(printed, { UUID.randomUUID().toString() }, graph.labels::generatedNow)
        .also { if (it !== change) printed = null }
    fun update(change: LabelDraft) { draftState.value = fresh(change) }

    // The label table knows whether this Reference is already in use, whatever happened to the page meanwhile.
    LaunchedEffect(job.busy, others != null) {
        if (!manual || job.busy || others == null) return@LaunchedEffect
        printed = draftState.value?.let { graph.db.labels().get(it.reference)?.payload }
        draftState.value?.let(::update)
    }

    val names = QrPayload.fixedKeys.mapNotNull { key -> keyLabel(key)?.let { key to stringResource(it) } }.toMap()
    val logoPath = draft?.logo?.takeIf { it.isNotEmpty() }?.let { Photos.file(context, it).path }
    val drafts = remember(draft, others) { if (draft == null) emptyList() else listOf(draft) + others.orEmpty().map(draft::appliedTo) }
    val specs = remember(drafts, names, logoPath) { drafts.map { d -> d.spec(logoPath) { names[it] ?: QrPayload.visible(it) } } }
    val bulk = drafts.size > 1

    // Every label is drawn and read back, not only the one shown.
    var checks by remember { mutableStateOf(emptyMap<LabelSpec, Check>()) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    LaunchedEffect(specs) {
        if (preview != null) delay(PREVIEW_WAIT_MS)
        val wanted = specs.filterNotNull()
        val known = wanted.mapNotNull { spec -> checks[spec]?.let { spec to it } }.toMap().toMutableMap()
        wanted.forEachIndexed { i, spec ->
            val lead = spec == specs[0]
            if (spec in known && (!lead || preview?.spec == spec)) return@forEachIndexed
            // Results are stored here on the main thread, where a check that typing has overtaken is already cancelled.
            val (bitmap, check) = withContext(Dispatchers.Default) {
                val (bitmap, report) = graph.renderer.bitmap(spec, maxPixels = LabelRenderer.PREVIEW_PIXELS)
                bitmap to Check(report, QrCodec.decode(bitmap))
            }
            known[spec] = check
            if (lead) preview = Preview(spec, bitmap) else bitmap.recycle()
            if (i % 10 == 0) checks = known.toMap()
        }
        checks = known
    }

    val settled = draft != null && others != null && specs.all { it == null || it in checks } && (specs[0] == null || preview?.spec == specs[0])
    val problems = drafts.indices.mapNotNull { i -> problemText(drafts[i], specs[i], specs[i]?.let { checks[it] }, names)?.let { i to it } }
    val sheet = draft?.sheet()
    val ready = remember(settled, problems, sheet, specs, draft) {
        val all = specs.filterNotNull()
        if (!settled || problems.isNotEmpty() || sheet == null || all.size != drafts.size) null
        else Ready(draft!!, all, sheet, SheetLayout.pages(all.first(), sheet, sheet.copies * all.size))
    }
    val enabled = ready != null && !job.busy

    val exported = stringResource(R.string.done_exported)
    val printFailed = stringResource(R.string.err_print)
    val sent = stringResource(R.string.sent_printer)
    val saveFailed = stringResource(R.string.err_save)
    val unreadable = stringResource(R.string.err_bt_unreadable)

    suspend fun record(done: Ready) {
        if (manual) graph.labels.saveSnapshot(done.draft.reference, done.specs.first().payload)
        // A template has its own layout, which must not become the usual one.
        if (parts[0] != "TEMPLATE") graph.db.master().putSetting(Setting(LABEL_LAYOUT_SETTING, done.draft.layoutJson()))
    }

    LaunchedEffect(saving, settled, job.busy) {
        val (kind, uri) = saving ?: return@LaunchedEffect
        if (!settled || job.busy) return@LaunchedEffect
        saving = null
        val r = ready
        if (r == null) graph.message.value = saveFailed else job.submit({
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(Uri.parse(uri), "wt")!!.use { out ->
                    if (kind == "pdf") Output.writePdf(graph.renderer, r.specs, r.sheet, out)
                    else check(graph.renderer.bitmap(r.specs.single()).first.compress(Bitmap.CompressFormat.PNG, 100, out))
                }
            }
            record(r)
        }, { graph.message.value = saveFailed }) { kept = r.draft.typed; graph.message.value = exported }
    }
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { if (it != null) saving = listOf("png", it.toString()) }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { if (it != null) saving = listOf("pdf", it.toString()) }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val stored = withContext(Dispatchers.IO) { Photos.import(context.applicationContext, uri) }
            if (stored != null) draftState.value?.let { update(it.copy(logo = stored)) }
        }
    }
    val btPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) bluetooth = true }

    fun makePdf(r: Ready, then: (File) -> Unit) = job.submit({
        withContext(Dispatchers.IO) {
            Output.shareFile(context, "labels.pdf").also { f -> f.outputStream().use { Output.writePdf(graph.renderer, r.specs, r.sheet, it) } }
        }.also { record(r) }
    }, { graph.message.value = printFailed }) { kept = r.draft.typed; then(it) }

    fun print(r: Ready) = makePdf(r) { file ->
        context.activity()?.let { Output.print(it, file, r.draft.title.ifBlank { "Labels" }, r.sheet, r.specs.first(), r.pages) }
    }

    /** Runs in the app's own scope, so leaving the page does not stop a half-sent job. */
    fun sendTo(printer: PairedPrinter, language: String, r: Ready) = job.submit({
        graph.scope.async(Dispatchers.IO) {
            try {
                // All labels are checked as dots before the first one is sent.
                val bad = r.specs.filter { BluetoothPrinter.checkedRaster(graph.renderer, it) == null }
                if (bad.isNotEmpty()) {
                    val listed = bad.take(3).joinToString { QrPayload.visible(it.title.ifBlank { r.draft[Key.NAME] }) }
                    graph.message.value = unreadable.format(listed + if (bad.size > 3) " … (${bad.size})" else "")
                    return@async false
                }
                BluetoothPrinter.send(context.applicationContext, printer.address, r.specs.asSequence().map { label ->
                    val raster = BluetoothPrinter.raster(graph.renderer.bitmap(label, BluetoothPrinter.DPI).first)
                    if (language == "TSPL") PrinterCommands.tspl(raster, label.widthMm, label.heightMm, r.sheet.copies)
                    else PrinterCommands.escPos(raster, r.sheet.copies)
                })
                record(r)
                graph.message.value = sent
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.message.value = printFailed
                false
            }
        }.await()
    }, {}) { if (it) kept = r.draft.typed }

    /** Only on request: a bulk job never loses a label unasked. */
    fun leaveOut(bad: Set<Int>) {
        val good = drafts.filterIndexed { i, _ -> i !in bad }
        leftOut = leftOut + bad.map { drafts[it].reference }
        others = good.drop(1)
        val lead = LabelDraft.lead(good)
        if (kept == draftState.value?.typed) kept = lead?.typed
        draftState.value = lead
    }

    Page(stringResource(R.string.editor_title), onBack = { nav.popBackStack() }, dirty = draft != null && kept != null && draft.typed != kept) {
        if (draft == null) return@Page Empty(stringResource(R.string.loading))

        SectionCard(stringResource(R.string.preview)) {
            val shown = preview
            val spec = specs[0]
            if (spec != null && shown != null) {
                Image(shown.bitmap.asImageBitmap(), stringResource(R.string.label_preview),
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant).testTag("preview"),
                    contentScale = ContentScale.Fit)
            }
            if (bulk) Text(stringResource(R.string.bulk_note, drafts.size), Modifier.testTag("bulk_note"))
            val usable = draft.usable
            when {
                !draft.sizeValid -> Text(stringResource(R.string.err_label_size), color = MaterialTheme.colorScheme.error)
                draft.perPage == 0 && draft.paperValid && usable != null ->
                    Text(stringResource(R.string.err_fit, shortMm(usable.first), shortMm(usable.second)), color = MaterialTheme.colorScheme.error)
                sheet == null -> Text(stringResource(R.string.err_value), color = MaterialTheme.colorScheme.error)
            }
            if (!bulk) {
                problems.firstOrNull()?.let { ErrorText(it.second) }
                val report = spec?.let { checks[it] }?.report
                if (report?.density == Density.DENSE) Text(stringResource(R.string.warn_dense), color = MaterialTheme.colorScheme.error)
                if (report?.clipped == true) Text(stringResource(R.string.warn_clipped), color = MaterialTheme.colorScheme.error)
            } else {
                val clipped = drafts.indices.filter { i -> specs[i]?.let { checks[it] }?.report?.clipped == true }
                if (problems.isNotEmpty()) {
                    NameList(stringResource(R.string.bulk_failed, problems.size), problems.map { (i, text) -> "${nameOf(drafts[i])}: $text" })
                    if (settled && problems.size < drafts.size) {
                        OutlinedButton({ leaveOut(problems.map { it.first }.toSet()) }, Modifier.testTag("leave_out"), enabled = !job.busy) {
                            Text(stringResource(R.string.bulk_leave_out))
                        }
                    }
                }
                if (clipped.isNotEmpty()) NameList(stringResource(R.string.bulk_clipped, clipped.size), clipped.map { nameOf(drafts[it]) })
                if (specs.any { spec != null && checks[it]?.report?.density == Density.DENSE }) Text(stringResource(R.string.warn_dense), color = MaterialTheme.colorScheme.error)
            }
            if (!settled) {
                Text(if (bulk) stringResource(R.string.label_checking, specs.count { it != null && it in checks }, drafts.size) else stringResource(R.string.loading))
            }
            if (ready != null) Text(stringResource(R.string.pages_summary, ready.sheet.copies * ready.specs.size, ready.pages), Modifier.testTag("pages"))
        }

        FieldsCard(draft, manual, bulk, ::update)
        PaperCard(draft, bulk, ::update) { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

        SectionCard(stringResource(R.string.decoded_text)) {
            Text(QrPayload.visible(preview?.let { checks[it.spec] }?.decoded ?: ""), Modifier.testTag("decoded"), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.qr_public), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }

        ButtonRow(
            { m -> OutlinedButton({ savePng.launch("label.png") }, m.testTag("png"), enabled = enabled && !bulk, contentPadding = TightButton) { Text(stringResource(R.string.export_png)) } },
            { m -> OutlinedButton({ savePdf.launch("labels.pdf") }, m.testTag("pdf"), enabled = enabled, contentPadding = TightButton) { Text(stringResource(R.string.export_pdf)) } },
        )
        if (bulk) Text(stringResource(R.string.png_single), style = MaterialTheme.typography.bodySmall)
        ButtonRow(
            { m ->
                FilledTonalButton({ ready?.let { r -> makePdf(r) { Output.share(context, it, "application/pdf") } } }, m, enabled = enabled, contentPadding = TightButton) {
                    Text(stringResource(R.string.share))
                }
            },
            { m ->
                FilledTonalButton({
                    if (BluetoothPrinter.needsPermission(context)) btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) else bluetooth = true
                }, m, enabled = enabled, contentPadding = TightButton) { Text(stringResource(R.string.bt_print)) }
            },
        )
        OutlinedButton({
            ready?.let { r -> print(Ready(r.draft, r.specs.take(1), r.sheet.copy(copies = 1, startPosition = 0), 1)) }
        }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("print_test"), enabled = enabled) { Text(stringResource(R.string.print_test)) }
        BigButton(stringResource(R.string.print), { ready?.let(::print) }, enabled = enabled, tag = "print")
        TextButton({ naming = true }) { Text(stringResource(R.string.save_template)) }
    }

    if (naming && draft != null) {
        var templateName by rememberSaveable { mutableStateOf(draft.title) }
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
                        kept = draft.typed
                        naming = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (bluetooth && ready != null) {
        var language by rememberSaveable { mutableStateOf("TSPL") }
        LaunchedEffect(Unit) { graph.db.master().setting("printer")?.let { language = it } }
        val printers = remember { BluetoothPrinter.paired(context) }
        AlertDialog(
            onDismissRequest = { bluetooth = false },
            title = { Text(stringResource(R.string.bt_choose)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker(stringResource(R.string.bt_language), printerTypes(), language, { language = it })
                    if (printers.isEmpty()) Text(stringResource(R.string.bt_none))
                    printers.forEach { printer ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                            bluetooth = false
                            sendTo(printer, language, ready)
                        }, contentAlignment = Alignment.CenterStart) { Text(printer.name) }
                    }
                    Text(stringResource(R.string.bt_test_note), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ bluetooth = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

/** What the label says, and for each value whether it is printed and whether it is inside the code. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldsCard(draft: LabelDraft, manual: Boolean, bulk: Boolean, update: (LabelDraft) -> Unit) {
    var customName by rememberSaveable { mutableStateOf("") }
    SectionCard {
        // Each label of a bulk job has its own name as its title.
        if (!bulk) Field(draft.title, { update(draft.copy(title = it)) }, stringResource(R.string.label_title), tag = "label_title")
        draft.fields.forEachIndexed { index, field ->
            if (field.key == Key.REFERENCE || field.key == Key.GENERATED) return@forEachIndexed
            fun set(change: DraftField, title: String = draft.title) =
                update(draft.copy(title = title, fields = draft.fields.toMutableList().also { it[index] = change }))
            val label = keyLabel(field.key)?.let { stringResource(it) } ?: QrPayload.visible(field.key)
            if (field.added || manual && field.key != Key.SCOPE) {
                Field(field.value, {
                    // The title follows the name until the user writes a different one.
                    set(field.copy(value = it), if (field.key == Key.NAME && draft.title == field.value) it else draft.title)
                }, label, tag = "field_${field.key}",
                    error = if (field.key == Key.QUANTITY && !draft.quantityValid) stringResource(R.string.err_label_quantity) else null)
            } else {
                KeyValue(label, QrPayload.visible(field.value).ifEmpty { "—" })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CheckRow(stringResource(R.string.field_print), field.print, { set(field.copy(print = it)) }, Modifier.testTag("print_${field.key}"))
                CheckRow(stringResource(R.string.field_in_qr), field.inQr, { set(field.copy(inQr = it)) }, Modifier.testTag("qr_${field.key}"),
                    enabled = field.key !in LabelDraft.locked)
            }
        }
        val key = customName.trim()
        val add = {
            if (key.isNotEmpty() && draft.fields.none { it.key.equals(key, true) }) {
                val at = draft.fields.indexOfFirst { it.key == Key.SCOPE }.let { if (it < 0) draft.fields.size else it }
                update(draft.copy(fields = draft.fields.toMutableList().also { it.add(at, DraftField(key, "", print = true, inQr = true, added = true)) }))
                customName = ""
            }
        }
        SideBySide(
            { m -> Field(customName, { customName = it }, stringResource(R.string.custom_name), m, tag = "custom_name") },
            { m -> OutlinedButton(add, m.heightIn(min = 48.dp).testTag("custom_add"), enabled = key.isNotEmpty()) { Text(stringResource(R.string.custom_add)) } },
            align = Alignment.CenterVertically,
        )
    }
}

@Composable
private fun PaperCard(draft: LabelDraft, bulk: Boolean, update: (LabelDraft) -> Unit, pickLogo: () -> Unit) {
    var more by rememberSaveable { mutableStateOf(false) }
    @Composable fun range(valid: Boolean, from: Int, to: Int): String? = if (valid) null else stringResource(R.string.err_range, from, to)
    @Composable fun side(valid: Boolean): String? = range(valid, LabelDraft.MIN_SIDE.toInt(), Paper.MAX_MM.toInt())

    SectionCard(stringResource(R.string.label_size)) {
        Picker(
            stringResource(R.string.label_size),
            presets.map {
                it to when (it) {
                    roll58 -> stringResource(R.string.roll_58)
                    roll80 -> stringResource(R.string.roll_80)
                    else -> "${it.width} × ${it.height} mm"
                }
            } + (null to stringResource(R.string.size_custom)),
            presets.firstOrNull { it.width == draft.widthMm && it.height == draft.heightMm && (!it.roll || draft.roll) },
            { if (it != null) update(draft.copy(widthMm = it.width, heightMm = it.height, paper = if (it.roll) Paper.ROLL else draft.paper)) },
            tag = "size",
        )
        SideBySide(
            { m -> Field(draft.widthMm, { update(draft.copy(widthMm = it)) }, stringResource(R.string.width_mm), m, error = side(draft.widthValid), tag = "width") },
            { m -> Field(draft.heightMm, { update(draft.copy(heightMm = it)) }, stringResource(R.string.height_mm), m, error = side(draft.heightValid), tag = "height") },
        )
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
            SideBySide(
                { m -> Field(draft.pageWidthMm, { update(draft.copy(pageWidthMm = it)) }, stringResource(R.string.page_width_mm), m) },
                { m -> Field(draft.pageHeightMm, { update(draft.copy(pageHeightMm = it)) }, stringResource(R.string.page_height_mm), m) },
            )
            if (!draft.paperValid) ErrorText(stringResource(R.string.err_page_size))
        }
        if (!draft.roll) {
            CheckRow(stringResource(R.string.landscape), draft.landscape, { update(draft.copy(landscape = it)) }, Modifier.fillMaxWidth(), switch = true)
        }
        Field(draft.copies, { update(draft.copy(copies = it)) }, stringResource(R.string.copies), error = range(draft.copiesValid, 1, draft.maxCopies), tag = "copies")
        val perPage = draft.perPage
        if (!draft.roll && perPage > 0) {
            Text(stringResource(R.string.per_page, perPage), Modifier.testTag("per_page"))
            if (!bulk) OutlinedButton({ update(draft.copy(copies = perPage.toString(), start = "1")) }, Modifier.heightIn(min = 48.dp).testTag("fill_page")) {
                Text(stringResource(R.string.fill_page))
            }
        }
        // A wrong value is never hidden.
        val open = more || !draft.marginValid || !draft.gapValid || !draft.startValid
        MoreDetails(open) { more = !open }
        if (open) {
            if (!draft.roll) {
                Field(draft.start, { update(draft.copy(start = it)) }, stringResource(R.string.start_position),
                    error = range(draft.startValid, 1, maxOf(1, perPage)), tag = "start")
                SideBySide(
                    { m -> Field(draft.marginMm, { update(draft.copy(marginMm = it)) }, stringResource(R.string.margin_mm), m,
                        error = range(draft.marginValid, 0, LabelDraft.MAX_MARGIN.toInt()), tag = "margin") },
                    { m -> Field(draft.gapMm, { update(draft.copy(gapMm = it)) }, stringResource(R.string.gap_mm), m,
                        error = range(draft.gapValid, 0, LabelDraft.MAX_GAP.toInt()), tag = "gap") },
                )
            }
            Picker(stringResource(R.string.font_size), listOf(6, 7, 8, 10, 12, 14).map { it to "$it pt" }, draft.fontPt, { update(draft.copy(fontPt = it)) })
            SideBySide(
                { m -> OutlinedButton(pickLogo, m.heightIn(min = 48.dp)) { Text(stringResource(R.string.logo_add)) } },
                { m -> if (draft.logo.isNotEmpty()) TextButton({ update(draft.copy(logo = "")) }, m.heightIn(min = 48.dp)) { Text(stringResource(R.string.logo_remove)) } },
            )
        }
    }
}
