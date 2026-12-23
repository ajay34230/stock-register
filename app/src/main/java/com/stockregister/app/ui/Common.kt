package com.stockregister.app.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.stockregister.app.AppGraph
import com.stockregister.app.R
import com.stockregister.app.core.Qty
import com.stockregister.app.core.isIsoDate
import com.stockregister.app.data.MasterError
import com.stockregister.app.data.OpType
import com.stockregister.app.stock.StockError
import kotlinx.coroutines.launch

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("No AppGraph") }
val LocalNav = staticCompositionLocalOf<NavHostController> { error("No navigation") }

/** Local date that follows midnight and clock changes while the screen stays open. */
@Composable
fun rememberToday(): java.time.LocalDate {
    val graph = LocalGraph.current
    var today by remember { mutableStateOf(graph.clock.today()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        today = graph.clock.today()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            today = graph.clock.today()
        }
    }
    return today
}

fun amount(micro: Long, unit: String) = "${Qty.format(micro)} $unit"

/** "2027-01-05" as "5 Jan 2027", also in front of a time. Any other text comes back unchanged. For the screen only: files and codes keep ISO dates. */
fun showDate(text: String, locale: java.util.Locale): String {
    val day = text.take(10)
    if (!isIsoDate(day) || (text.length > 10 && text[10] != ' ')) return text
    return java.time.LocalDate.parse(day).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", locale)) + text.drop(10)
}

@Composable
fun showDate(text: String): String = showDate(text, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])

/** Bluetooth printer types: the stored code and the name people see. */
@Composable
fun printerTypes(): List<Pair<String, String>> =
    listOf("TSPL" to stringResource(R.string.printer_label), "ESCPOS" to stringResource(R.string.printer_slip))

/** Runs one submission at a time; survives rotation so a post is never cut off or repeated. */
class SubmitViewModel : ViewModel() {
    var busy by mutableStateOf(false)
        private set

    fun <T> submit(work: suspend () -> T, onError: () -> Unit, onDone: (T) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                onDone(work())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun stockErrorText(error: StockError, unit: String): String = when (error) {
    StockError.InvalidQuantity -> stringResource(R.string.err_quantity)
    StockError.TooPrecise -> stringResource(R.string.err_precise)
    StockError.NoConversion -> stringResource(R.string.err_conversion)
    is StockError.Insufficient -> stringResource(R.string.err_insufficient, amount(error.availableMicro, unit))
    StockError.Expired -> stringResource(R.string.err_expired)
    StockError.SameLocation -> stringResource(R.string.err_same_location)
    StockError.ReasonRequired -> stringResource(R.string.err_reason)
    StockError.InvalidDate -> stringResource(R.string.err_date)
    StockError.ExpiryBeforeMfg -> stringResource(R.string.err_expiry_mfg)
    StockError.PacketMismatch -> stringResource(R.string.err_packets)
    StockError.DuplicatePacket -> stringResource(R.string.err_packet_dup)
    StockError.NotFound -> stringResource(R.string.err_not_found)
    StockError.NotAllowed -> stringResource(R.string.err_not_allowed)
    StockError.AlreadyReversed -> stringResource(R.string.err_reversed)
    StockError.HasReturns -> stringResource(R.string.err_returns)
    StockError.StockMovedSince -> stringResource(R.string.err_moved)
    is StockError.ReturnTooLarge -> stringResource(R.string.err_return_large, amount(error.outstandingMicro, unit))
}

@Composable
fun masterErrorText(error: MasterError): String = stringResource(
    when (error) {
        MasterError.NAME_REQUIRED -> R.string.err_name
        MasterError.DUPLICATE_CODE -> R.string.err_code_dup
        MasterError.DUPLICATE_NAME -> R.string.err_name_dup
        MasterError.UNIT_LOCKED -> R.string.err_unit_locked
        MasterError.NOT_FOUND -> R.string.err_not_found
        MasterError.UNKNOWN_UNIT, MasterError.BAD_VALUE -> R.string.err_value
    },
)

fun opLabel(type: OpType): Int = when (type) {
    OpType.RECEIVE -> R.string.receive
    OpType.ISSUE -> R.string.issue
    OpType.RETURN -> R.string.return_stock
    OpType.TRANSFER -> R.string.transfer
    OpType.QUARANTINE -> R.string.quarantine
    OpType.RELEASE -> R.string.release
    OpType.DAMAGE -> R.string.damage
    OpType.DISPOSE -> R.string.dispose
    OpType.COUNT_ADJUST -> R.string.count_adjust
    OpType.REVERSAL -> R.string.reversal
}
