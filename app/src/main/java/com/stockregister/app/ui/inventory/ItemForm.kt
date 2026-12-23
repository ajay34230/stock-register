package com.stockregister.app.ui.inventory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import com.stockregister.app.data.ItemDraft
import com.stockregister.app.data.MasterError
import com.stockregister.app.data.MasterResult
import com.stockregister.app.sys.Photos
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

private val ignoredInNames = Regex("""(?!(?<=\d)[.,/](?=\d))[^\p{L}\p{M}\p{N}]""")

/** Names that differ only in case, spaces or punctuation share one key. "1.5" and "15" stay different, and so do Hindi vowel signs. */
fun nameKey(name: String) = Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(ignoredInNames, "")

@Composable
/** [seedName] and [seedUnit] prefill a draft made from a scanned label. */
fun ItemForm(itemId: String?, seedName: String? = null, seedUnit: String? = null) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val submit: SubmitViewModel = viewModel()
    val scope = rememberCoroutineScope()

    var loaded by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(seedName.orEmpty()) }
    var unit by rememberSaveable { mutableStateOf("Nos") }
    var seeded by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf("") }
    var minimum by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var precision by rememberSaveable { mutableStateOf(-1) }
    var pack by rememberSaveable { mutableStateOf("") }
    var box by rememberSaveable { mutableStateOf("") }
    var packChecked by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var custom by rememberSaveable { mutableStateOf(listOf<String>()) }
    var more by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<MasterError?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var customError by remember { mutableStateOf(false) }

    fun typed() = listOf(name, unit, category, minimum, code, precision.toString(), pack, box, notes, photo.orEmpty()) + custom.filter { it.isNotBlank() }
    /** The form as it was opened or last saved; null until an existing item is read. */
    var start by rememberSaveable { mutableStateOf(if (itemId == null) typed() else null) }

    val units by remember { graph.db.master().units() }.collectAsState(emptyList())

    LaunchedEffect(itemId) {
        if (loaded || itemId == null) return@LaunchedEffect
        graph.db.items().get(itemId)?.let {
            name = it.name; unit = it.baseUnit; category = it.category; code = it.code; precision = it.precision
            minimum = if (it.minMicro > 0) Qty.format(it.minMicro) else ""
            pack = it.packMicro?.let(Qty::format).orEmpty(); box = it.boxMicro?.let(Qty::format).orEmpty()
            packChecked = it.packMicro != null || it.boxMicro != null
            notes = it.notes; photo = it.photo; custom = readCustom(it.customJson).flatMap { p -> listOf(p.first, p.second) }
        }
        start = typed()
        loaded = true
        // Nothing that was filled in earlier stays out of sight.
        more = listOf(category, minimum, pack, box, notes, photo.orEmpty()).any { it.isNotEmpty() } || custom.isNotEmpty()
    }
    LaunchedEffect(seedUnit) {
        if (seeded || seedUnit.isNullOrEmpty()) return@LaunchedEffect
        graph.db.master().unit(seedUnit)?.let {
            unit = it.code
            start = start?.toMutableList()?.also { list -> list[1] = unit }
        }
        seeded = true
    }
    val others by produceState(emptyMap<String, String>()) {
        value = withContext(Dispatchers.Default) {
            graph.db.items().all().filter { !it.archived && it.id != itemId }.associate { nameKey(it.name) to it.name } - ""
        }
    }
    val duplicate = others[nameKey(name)]

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val stored = withContext(Dispatchers.IO) { Photos.import(context.applicationContext, uri) }
            if (stored == null) saveFailed = true else photo = stored
        }
    }
    val saved = stringResource(R.string.done_saved)

    fun save(thenReceive: Boolean) {
        error = null
        saveFailed = false
        customError = !customValid(custom)
        if (customError) {
            more = true
            return
        }
        val min = if (minimum.isBlank()) 0L else Qty.parse(minimum)
        val packMicro = if (pack.isBlank()) null else Qty.parse(pack)?.takeIf { it > 0 }
        val boxMicro = if (box.isBlank() || unit == Units.BOX) null else Qty.parse(box)?.takeIf { it > 0 }
        val sizesMissing = (pack.isNotBlank() && packMicro == null) || (box.isNotBlank() && unit != Units.BOX && boxMicro == null)
        if (min == null || sizesMissing || ((packMicro != null || boxMicro != null) && !packChecked)) {
            error = MasterError.BAD_VALUE
            more = true
            return
        }
        val draft = ItemDraft(
            name = name, code = code, category = category, baseUnit = unit, precision = precision.takeIf { it >= 0 },
            minMicro = min, packMicro = packMicro, boxMicro = boxMicro, photo = photo, notes = notes,
            customJson = writeCustom(custom.chunked(2).map { it[0] to it[1] }),
        )
        submit.submit({ graph.master.saveItem(draft, itemId) }, { saveFailed = true }) { result ->
            when (result) {
                is MasterResult.Failed -> {
                    error = result.error
                    if (result.error != MasterError.NAME_REQUIRED) more = true
                }
                is MasterResult.Saved -> {
                    start = typed()
                    graph.message.value = saved
                    nav.popBackStack()
                    if (thenReceive) nav.navigate("receive?item=${result.id}")
                    else if (itemId == null) nav.navigate("item/${result.id}")
                }
            }
        }
    }

    Page(stringResource(if (itemId == null) R.string.item_new else R.string.item_edit), onBack = { nav.popBackStack() }, dirty = start != null && start != typed()) {
        Field(name, { name = it }, stringResource(R.string.field_name), tag = "name")
        if (duplicate != null) Row(Modifier.testTag("duplicate"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_warning), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.duplicate_warning, duplicate))
        }
        Picker(stringResource(R.string.field_unit), units.map { it.code to it.code }, unit, {
            if (it != unit) {
                // Pack size and low stock level were typed for the old unit: show them again and ask to confirm.
                packChecked = false
                if (pack.isNotBlank() || box.isNotBlank() || minimum.isNotBlank()) more = true
            }
            unit = it; precision = -1
        }, tag = "unit")
        MoreDetails(more) { more = !more }
        if (more) {
            Field(category, { category = it }, stringResource(R.string.field_category), tag = "category")
            Field(minimum, { minimum = it }, stringResource(R.string.field_minimum), number = true, tag = "minimum")
            Field(code, { code = it }, stringResource(R.string.field_code))
            Picker(
                stringResource(R.string.field_precision),
                listOf(-1 to stringResource(R.string.automatic)) + (0..6).map { it to it.toString() },
                precision, { precision = it },
            )
            Field(pack, { pack = it; packChecked = false }, stringResource(R.string.pack_in, unit), number = true)
            if (unit != Units.BOX) Field(box, { box = it; packChecked = false }, stringResource(R.string.box_in, unit), number = true, tag = "box")
            if (pack.isNotBlank() || box.isNotBlank()) {
                CheckRow(stringResource(R.string.field_pack_confirm), packChecked, { packChecked = it }, Modifier.fillMaxWidth())
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Photo(photo, Modifier.size(72.dp))
                OutlinedButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(stringResource(if (photo == null) R.string.photo_add else R.string.photo_change))
                }
                if (photo != null) TextButton({ photo = null }) { Text(stringResource(R.string.photo_remove)) }
            }
            Text(stringResource(R.string.custom_fields), style = MaterialTheme.typography.titleSmall)
            CustomFields(custom) { custom = it }
            Field(notes, { notes = it }, stringResource(R.string.field_notes), singleLine = false)
        }

        ErrorText(error?.let { masterErrorText(it) } ?: if (customError) stringResource(R.string.err_custom) else if (saveFailed) stringResource(R.string.err_save) else null)
        if (itemId != null) BigButton(stringResource(R.string.save), { save(false) }, enabled = !submit.busy, tag = "save") else {
            BigButton(stringResource(R.string.save_and_receive), { save(true) }, enabled = !submit.busy, tag = "save_receive")
            OutlinedButton({ save(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save"), enabled = !submit.busy) {
                Text(stringResource(R.string.save_only))
            }
        }
    }
}
