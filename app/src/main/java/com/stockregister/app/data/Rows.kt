package com.stockregister.app.data

import androidx.room.Embedded

data class ItemSummary(
    @Embedded val item: Item,
    val onHandMicro: Long,
    val availableMicro: Long,
    val expiredMicro: Long,
    val nextExpiry: String?,
) {
    val heldMicro: Long get() = onHandMicro - availableMicro
    val isZero: Boolean get() = availableMicro == 0L
    val isLow: Boolean get() = item.minMicro > 0 && availableMicro in 1..item.minMicro
}

/** One balance bucket joined with the facts needed to show and allocate it. */
data class StockRow(
    @Embedded val balance: Balance,
    val batch: String,
    val receivedDate: String,
    val expiryDate: String?,
    val mfgDate: String?,
    val supplier: String,
    val reference: String,
    val packMicro: Long?,
    val receiptCreatedAt: Long,
    val locationName: String,
    val packetSerial: String?,
)

data class LedgerRow(
    @Embedded val movement: Movement,
    val type: OpType,
    val at: Long,
    val localDate: String,
    val opReference: String,
    val party: String,
    val reason: String,
    val reversed: Boolean,
    val itemName: String,
    val itemCode: String,
    val baseUnit: String,
    val category: String,
    val batch: String,
    val fromName: String?,
    val toName: String?,
    val packetSerial: String?,
)

/** A count line with what the count screen shows. */
data class CountRow(
    @Embedded val line: CountLine,
    val itemName: String,
    val baseUnit: String,
    val precision: Int,
    val batch: String,
    val packetSerial: String?,
)

data class BucketTotal(val receiptId: String, val locationId: String, val packetKey: String, val status: StockStatus, val qtyMicro: Long)
