package com.stockregister.app.ui.inventory

import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
    var value by remember { mutableStateOf<Receipt?>(null) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.done_saved)
    LaunchedEffect(receiptId) { value = graph.db.stock().receipt(receiptId) }
    val r = value ?: return
    ConfirmDialog(stringResource(R.string.edit_receipt), busy, {
        busy = true
        scope.launch {
            val result = graph.master.editReceipt(r.id, r.supplier, r.reference, r.batch, r.mfgDate, r.expiryDate)
            busy = false
            if (result is MasterResult.Saved) {
                graph.message.value = saved
                onClose()
            } else error = true
        }
    }, onClose) {
        Field(r.batch, { value = r.copy(batch = it) }, stringResource(R.string.field_batch), tag = "receipt_batch")
        DateField(stringResource(R.string.field_mfg), r.mfgDate.orEmpty(), { value = r.copy(mfgDate = it.ifEmpty { null }) })
        DateField(stringResource(R.string.field_expiry), r.expiryDate.orEmpty(), { value = r.copy(expiryDate = it.ifEmpty { null }) })
        Field(r.supplier, { value = r.copy(supplier = it) }, stringResource(R.string.field_supplier))
        Field(r.reference, { value = r.copy(reference = it) }, stringResource(R.string.field_reference))
        readCustom(r.customJson).forEach { (k, v) -> KeyValue(k, v) }
        Text(stringResource(R.string.edit_receipt_note))
        ErrorText(if (error) stringResource(R.string.err_expiry_mfg) else null)
    }
}
