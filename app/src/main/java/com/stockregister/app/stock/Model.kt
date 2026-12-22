package com.stockregister.app.stock

import com.stockregister.app.data.OpType
import com.stockregister.app.data.StockStatus

data class Bucket(val receiptId: String, val locationId: String, val packetId: String?, val status: StockStatus)

/** A quantity (base units, micro) taken from one bucket. */
data class Portion(val bucket: Bucket, val qtyMicro: Long)

data class ReceiveRequest(
    val itemId: String,
    val enteredMicro: Long,
    val unit: String,
    val locationId: String,
    val receivedDate: String,
    val supplier: String = "",
    val reference: String = "",
    val batch: String = "",
    val mfgDate: String? = null,
    val expiryDate: String? = null,
    val customJson: String = "{}",
    val packetSerials: List<String> = emptyList(),
)

/** ISSUE, TRANSFER, QUARANTINE, RELEASE, DAMAGE or DISPOSE of chosen portions. */
data class MoveRequest(
    val type: OpType,
    val itemId: String,
    val portions: List<Portion>,
    val unit: String,
    val toLocationId: String? = null,
    val reference: String = "",
    val party: String = "",
    val reason: String = "",
)

data class ReturnRequest(
    val issueMovementId: String,
    val enteredMicro: Long,
    val unit: String,
    val locationId: String,
    val reference: String = "",
    val party: String = "",
    val reason: String = "",
)

sealed interface StockError {
    data object InvalidQuantity : StockError
    data object TooPrecise : StockError
    data object NoConversion : StockError
    data class Insufficient(val availableMicro: Long) : StockError
    data object Expired : StockError
    data object SameLocation : StockError
    data object ReasonRequired : StockError
    data object InvalidDate : StockError
    data object ExpiryBeforeMfg : StockError
    data object PacketMismatch : StockError
    data object DuplicatePacket : StockError
    data object NotFound : StockError
    data object NotAllowed : StockError
    data object AlreadyReversed : StockError
    data object HasReturns : StockError
    data object StockMovedSince : StockError
    data class ReturnTooLarge(val outstandingMicro: Long) : StockError
}

sealed interface PostResult {
    data class Posted(val opId: String, val receiptId: String? = null) : PostResult
    /** The same form was submitted twice; nothing new was written. */
    data class AlreadyPosted(val opId: String) : PostResult
    /** Stock changed after the screen was shown. Nothing was written. */
    data class Stale(val availableMicro: Long) : PostResult
    data class Rejected(val error: StockError) : PostResult
}
