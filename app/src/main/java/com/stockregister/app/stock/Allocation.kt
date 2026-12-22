package com.stockregister.app.stock

import com.stockregister.app.core.Qty
import com.stockregister.app.core.isExpired
import com.stockregister.app.data.StockRow
import com.stockregister.app.data.StockStatus
import java.time.LocalDate

object Allocation {
    /** FEFO, then FIFO; stock without an expiry date comes after dated stock. */
    val order: Comparator<StockRow> = compareBy<StockRow>(
        { it.expiryDate == null }, { it.expiryDate ?: "" }, { it.receivedDate }, { it.receiptCreatedAt },
        { it.balance.receiptId }, { it.locationName }, { it.packetSerial ?: "" },
    )

    fun eligible(rows: List<StockRow>, today: LocalDate): List<StockRow> = rows
        .filter { it.balance.status == StockStatus.AVAILABLE && it.balance.qtyMicro > 0 && !isExpired(it.expiryDate, today) }
        .sortedWith(order)

    fun bucketOf(row: StockRow) = Bucket(
        row.balance.receiptId, row.balance.locationId, row.balance.packetKey.ifEmpty { null }, row.balance.status,
    )

    /**
     * Splits [wantedMicro] over [rows] in the given order. With [wholePackets], each row gives only
     * multiples of its own frozen pack size. Returns null when the rows cannot supply the quantity.
     */
    fun split(rows: List<StockRow>, wantedMicro: Long, wholePackets: Boolean = false): List<Portion>? {
        var left = wantedMicro
        val result = mutableListOf<Portion>()
        for (row in rows) {
            if (left == 0L) break
            var take = minOf(left, row.balance.qtyMicro)
            if (wholePackets) {
                val pack = row.packMicro ?: continue
                take -= take % pack
            }
            if (take > 0) {
                result += Portion(bucketOf(row), take)
                left -= take
            }
        }
        return result.takeIf { left == 0L && wantedMicro > 0 }
    }

    /**
     * Issue of [packets] whole packets (micro count) using each receipt's own pack size.
     * Returns null when not enough whole packets exist.
     */
    fun splitPackets(rows: List<StockRow>, packets: Long): List<Portion>? {
        if (packets <= 0 || packets % Qty.ONE != 0L) return null
        var left = packets / Qty.ONE
        val result = mutableListOf<Portion>()
        for (row in rows) {
            if (left == 0L) break
            val pack = row.packMicro ?: continue
            val count = minOf(left, row.balance.qtyMicro / pack)
            if (count > 0) {
                result += Portion(bucketOf(row), Math.multiplyExact(count, pack))
                left -= count
            }
        }
        return result.takeIf { left == 0L }
    }
}
