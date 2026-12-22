package com.stockregister.app.stock

import androidx.room.withTransaction
import com.stockregister.app.core.AppClock
import com.stockregister.app.core.Qty
import com.stockregister.app.data.*
import java.util.UUID

sealed interface CountResult {
    data class Posted(val adjustments: Int) : CountResult
    /** Stock moved during the count. Expected values were refreshed; review and approve again. */
    data object Refreshed : CountResult
    data object NotDraft : CountResult
}

class CountService(private val db: AppDatabase, private val stock: StockService, private val clock: AppClock = AppClock.System) {
    private val counts get() = db.counts()

    suspend fun start(locationId: String): String = db.withTransaction {
        val id = UUID.randomUUID().toString()
        counts.insert(CountSession(id, locationId, CountState.DRAFT, db.stock().maxSeq(), clock.now()))
        db.stock().stockAt(locationId).forEach {
            val b = it.balance
            counts.putLine(CountLine(id, b.receiptId, b.packetKey, b.status, b.qtyMicro))
        }
        id
    }

    /** [countedMicro] null returns the line to "not counted". */
    suspend fun setCounted(line: CountLine, countedMicro: Long?) {
        require(countedMicro == null || countedMicro in 0..Qty.MAX_ENTRY)
        counts.putLine(line.copy(countedMicro = countedMicro))
    }

    suspend fun cancel(sessionId: String) {
        counts.session(sessionId)?.takeIf { it.state == CountState.DRAFT }?.let { counts.update(it.copy(state = CountState.CANCELLED)) }
    }

    suspend fun approve(sessionId: String, opId: String, reason: String): CountResult = db.withTransaction {
        val session = counts.session(sessionId)
        if (session == null || session.state != CountState.DRAFT) return@withTransaction CountResult.NotDraft
        val lines = counts.lines(sessionId)
        val counted = lines.filter { it.countedMicro != null }

        val touched = db.stock().movementsSince(session.startSeq, session.locationId)
            .map { it.receiptId to it.packetId.orEmpty() }.toSet()
        if (counted.any { (it.receiptId to it.packetKey) in touched }) {
            lines.forEach {
                val now = db.stock().balance(it.receiptId, session.locationId, it.packetKey, it.status)?.qtyMicro ?: 0L
                counts.putLine(it.copy(expectedMicro = now))
            }
            counts.update(session.copy(startSeq = db.stock().maxSeq()))
            return@withTransaction CountResult.Refreshed
        }

        val changes = counted.filter { it.countedMicro != it.expectedMicro }
        if (changes.isNotEmpty()) {
            db.stock().insertOp(StockOp(
                opId, OpType.COUNT_ADJUST, clock.now(), clock.today().toString(), reason = reason.trim(), countId = sessionId,
            ))
            for (line in changes) {
                val receipt = checkNotNull(db.stock().receipt(line.receiptId))
                val item = checkNotNull(db.items().get(receipt.itemId))
                val delta = line.countedMicro!! - line.expectedMicro
                val size = kotlin.math.abs(delta)
                stock.apply(Movement(
                    id = UUID.randomUUID().toString(), opId = opId, itemId = item.id, receiptId = line.receiptId,
                    packetId = line.packetKey.ifEmpty { null }, qtyMicro = size, enteredMicro = size,
                    enteredUnit = item.baseUnit, factorMicro = Qty.ONE,
                    fromLocationId = session.locationId.takeIf { delta < 0 }, fromStatus = line.status.takeIf { delta < 0 },
                    toLocationId = session.locationId.takeIf { delta > 0 }, toStatus = line.status.takeIf { delta > 0 },
                ))
            }
        }
        counts.update(session.copy(state = CountState.POSTED, postedOpId = opId.takeIf { changes.isNotEmpty() }))
        CountResult.Posted(changes.size)
    }
}
