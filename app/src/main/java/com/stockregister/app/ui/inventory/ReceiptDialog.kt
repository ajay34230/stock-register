package com.stockregister.app.ui.inventory

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import com.stockregister.app.R
import com.stockregister.app.data.MasterResult
import com.stockregister.app.data.Receipt
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import kotlinx.coroutines.launch

/** Corrects the descriptive fields of a receipt. Quantities change only through stock entries. */
@Composable
fun ReceiptDialog(receiptId: String, onClose: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var receipt by remember { mutableStateOf<Receipt?>(null) }
    // Batch, manufactured, expiry, supplier, reference: kept as typed when the phone is turned.
    var typed by rememberSaveable(receiptId) { mutableStateOf<List<String>?>(null) }
    fun set(at: Int, text: String) { typed = typed?.toMutableList()?.also { it[at] = text } }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.done_saved)
    LaunchedEffect(receiptId) {
        val r = graph.db.stock().receipt(receiptId) ?: return@LaunchedEffect
        if (typed == null) typed = listOf(r.batch, r.mfgDate.orEmpty(), r.expiryDate.orEmpty(), r.supplier, r.reference)
        receipt = r
    }
    val r = receipt ?: return
    val (batch, mfg, expiry, supplier, reference) = typed ?: return
    val conflict by produceState(false, r.id, batch, mfg, expiry) {
        value = graph.master.batchConflict(r.itemId, batch, mfg.ifEmpty { null }, expiry.ifEmpty { null }, r.id)
    }
    ConfirmDialog(stringResource(R.string.edit_receipt), busy, {
        busy = true
        scope.launch {
            val result = graph.master.editReceipt(r.id, supplier, reference, batch, mfg.ifEmpty { null }, expiry.ifEmpty { null })
            busy = false
            if (result is MasterResult.Saved) {
                graph.message.value = saved
                onClose()
            } else error = true
        }
    }, onClose) {
        Field(batch, { set(0, it) }, stringResource(R.string.field_batch), tag = "receipt_batch")
        DateField(stringResource(R.string.field_mfg), mfg, { set(1, it) })
        DateField(stringResource(R.string.field_expiry), expiry, { set(2, it) })
        Field(supplier, { set(3, it) }, stringResource(R.string.field_supplier))
        Field(reference, { set(4, it) }, stringResource(R.string.field_reference))
        readCustom(r.customJson).forEach { (k, v) -> KeyValue(k, v) }
        if (conflict) Text(stringResource(R.string.warn_batch), color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.edit_receipt_note))
        ErrorText(if (error) stringResource(R.string.err_expiry_mfg) else null)
    }
}
