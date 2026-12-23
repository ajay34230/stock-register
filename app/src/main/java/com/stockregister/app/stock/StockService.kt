package com.stockregister.app.stock

import androidx.room.withTransaction
import com.stockregister.app.core.*
import com.stockregister.app.data.*
import java.util.UUID

sealed interface AddResult {
    data class Added(val itemId: String) : AddResult
    data class BadItem(val error: MasterError) : AddResult
    data class BadStock(val error: StockError) : AddResult
}

/** The only writer of the ledger and of balances. Every post is one database transaction. */
class StockService(private val db: AppDatabase, private val clock: AppClock = AppClock.System) {
    private val dao get() = db.stock()

    private class Abort(val result: PostResult) : RuntimeException()

    private fun reject(error: StockError): Nothing = throw Abort(PostResult.Rejected(error))

    private suspend fun post(opId: String, block: suspend () -> PostResult): PostResult = try {
        db.withTransaction { if (dao.op(opId) != null) PostResult.AlreadyPosted(opId) else block() }
    } catch (e: Abort) {
        e.result
    }

    suspend fun receive(opId: String, request: ReceiveRequest): PostResult = post(opId) { receiveInside(opId, request) }

    /**
     * Creates an item together with its first stock, or neither. [request] is given the new item's id.
     * [opId] makes a repeated save harmless.
     */
    suspend fun addItem(opId: String, master: MasterRepository, draft: ItemDraft, request: (String) -> ReceiveRequest): AddResult = try {
        db.withTransaction {
            val earlier = dao.movements(opId).firstOrNull()
            if (earlier != null) return@withTransaction AddResult.Added(earlier.itemId)
            when (val saved = master.saveItem(draft)) {
                is MasterResult.Failed -> AddResult.BadItem(saved.error)
                is MasterResult.Saved -> {
                    receiveInside(opId, request(saved.id))
                    AddResult.Added(saved.id)
                }
            }
        }
    } catch (e: Abort) {
        AddResult.BadStock((e.result as PostResult.Rejected).error)
    }

    /** For the spreadsheet import, inside its transaction. A rejection is returned; the caller must then roll back. */
    suspend fun receiveForImport(opId: String, r: ReceiveRequest): PostResult = try {
        receiveInside(opId, r)
    } catch (e: Abort) {
        e.result
    }

    private suspend fun receiveInside(opId: String, r: ReceiveRequest): PostResult {
        val item = db.items().get(r.itemId) ?: reject(StockError.NotFound)
        if (item.archived) reject(StockError.NotAllowed)
        if (db.master().location(r.locationId) == null) reject(StockError.NotFound)
        if (r.enteredMicro <= 0 || r.enteredMicro > Qty.MAX_ENTRY) reject(StockError.InvalidQuantity)
        val factor = Units.factorMicro(r.unit, item.baseUnit, item.packMicro, item.boxMicro) ?: reject(StockError.NoConversion)
        checkUnitPrecision(r.unit, r.enteredMicro, item)
        val base = Qty.convert(r.enteredMicro, factor) ?: reject(StockError.TooPrecise)
        if (!Qty.fitsPrecision(base, item.precision)) reject(StockError.TooPrecise)
        // A packet that could never be moved on its own must not be received.
        if (r.unit == Units.PACKET && !Qty.fitsPrecision(factor, item.precision)) reject(StockError.TooPrecise)
        // Keeps every total far below what a database sum can hold.
        if (base > Qty.MAX_ENTRY || dao.onHand(item.id) > MAX_ON_HAND - base) reject(StockError.InvalidQuantity)
        if (!isIsoDate(r.receivedDate) || r.mfgDate?.let(::isIsoDate) == false || r.expiryDate?.let(::isIsoDate) == false) {
            reject(StockError.InvalidDate)
        }
        if (r.mfgDate != null && r.expiryDate != null && r.expiryDate < r.mfgDate) reject(StockError.ExpiryBeforeMfg)

        val serials = r.packetSerials.map { it.trim() }.filter { it.isNotEmpty() }
        if (serials.isNotEmpty()) {
            if (r.unit != Units.PACKET || Math.multiplyExact(serials.size.toLong(), Qty.ONE) != r.enteredMicro) reject(StockError.PacketMismatch)
            if (serials.map { it.lowercase() }.toSet().size != serials.size) reject(StockError.DuplicatePacket)
            if (serials.any { dao.packetsBySerial(item.id, it).isNotEmpty() }) reject(StockError.DuplicatePacket)
        }

        val now = clock.now()
        val receipt = Receipt(
            id = UUID.randomUUID().toString(), itemId = item.id, receivedDate = r.receivedDate,
            supplier = r.supplier.trim(), reference = r.reference.trim(), batch = r.batch.trim(),
            mfgDate = r.mfgDate, expiryDate = r.expiryDate, enteredMicro = r.enteredMicro, enteredUnit = r.unit,
            factorMicro = factor, baseMicro = base,
            packMicro = if (r.unit == Units.PACKET && item.baseUnit != Units.PACKET) factor else null,
            customJson = r.customJson, createdAt = now, updatedAt = now,
        )
        dao.insertReceipt(receipt)
        dao.insertOp(StockOp(opId, OpType.RECEIVE, now, clock.today().toString(), reference = receipt.reference, party = receipt.supplier))

        if (serials.isEmpty()) {
            apply(Movement(
                id = newId(), opId = opId, itemId = item.id, receiptId = receipt.id, qtyMicro = base,
                enteredMicro = r.enteredMicro, enteredUnit = r.unit, factorMicro = factor,
                toLocationId = r.locationId, toStatus = StockStatus.AVAILABLE,
            ))
        } else {
            serials.forEach { serial ->
                val packet = Packet(newId(), receipt.id, serial, factor)
                dao.insertPacket(packet)
                apply(Movement(
                    id = newId(), opId = opId, itemId = item.id, receiptId = receipt.id, packetId = packet.id,
                    qtyMicro = factor, enteredMicro = Qty.ONE, enteredUnit = r.unit, factorMicro = factor,
                    toLocationId = r.locationId, toStatus = StockStatus.AVAILABLE,
                ))
            }
        }
        return PostResult.Posted(opId, receipt.id)
    }

    suspend fun move(opId: String, r: MoveRequest): PostResult = post(opId) {
        val item = db.items().get(r.itemId) ?: reject(StockError.NotFound)
        if (r.type !in MOVE_TYPES) reject(StockError.NotAllowed)
        if (r.portions.isEmpty() || r.portions.any { it.qtyMicro <= 0 }) reject(StockError.InvalidQuantity)
        if (r.type in REASON_REQUIRED && r.reason.isBlank()) reject(StockError.ReasonRequired)
        if (r.type == OpType.TRANSFER) {
            val to = r.toLocationId ?: reject(StockError.NotFound)
            if (db.master().location(to) == null) reject(StockError.NotFound)
            if (r.portions.any { it.bucket.locationId == to }) reject(StockError.SameLocation)
        }
        val today = clock.today()
        val now = clock.now()
        dao.insertOp(StockOp(opId, r.type, now, today.toString(), r.reference.trim(), r.party.trim(), r.reason.trim()))

        // Merge repeated buckets so the availability check sees the full demand.
        val merged = r.portions.groupBy { it.bucket }.map { (bucket, list) ->
            Portion(bucket, list.fold(0L) { sum, p -> Math.addExact(sum, p.qtyMicro) })
        }
        for (portion in merged) {
            val b = portion.bucket
            val receipt = dao.receipt(b.receiptId) ?: reject(StockError.NotFound)
            if (receipt.itemId != item.id) reject(StockError.NotAllowed)
            if (!Qty.fitsPrecision(portion.qtyMicro, item.precision)) reject(StockError.TooPrecise)
            val expired = isExpired(receipt.expiryDate, today)
            when (r.type) {
                OpType.ISSUE -> {
                    if (expired) reject(StockError.Expired)
                    if (b.status != StockStatus.AVAILABLE) reject(StockError.NotAllowed)
                }
                OpType.QUARANTINE -> if (b.status != StockStatus.AVAILABLE) reject(StockError.NotAllowed)
                OpType.DAMAGE -> if (b.status == StockStatus.DAMAGED) reject(StockError.NotAllowed)
                OpType.RELEASE -> {
                    if (b.status == StockStatus.AVAILABLE) reject(StockError.NotAllowed)
                    if (expired) reject(StockError.Expired)
                }
                OpType.DISPOSE -> if (b.status == StockStatus.AVAILABLE && !expired) reject(StockError.NotAllowed)
                else -> Unit
            }
            val held = dao.balance(b.receiptId, b.locationId, b.packetId.orEmpty(), b.status)?.qtyMicro ?: 0L
            if (held < portion.qtyMicro) throw Abort(PostResult.Stale(held))

            val toStatus = when (r.type) {
                OpType.ISSUE, OpType.DISPOSE -> null
                OpType.QUARANTINE -> StockStatus.QUARANTINE
                OpType.DAMAGE -> StockStatus.DAMAGED
                OpType.RELEASE -> StockStatus.AVAILABLE
                else -> b.status
            }
            val toLocation = when {
                toStatus == null -> null
                r.type == OpType.TRANSFER -> r.toLocationId
                else -> b.locationId
            }
            val wanted = if (r.unit == Units.PACKET && item.baseUnit != Units.PACKET) receipt.packMicro
            else Units.factorMicro(r.unit, item.baseUnit, receipt.packMicro, item.boxMicro)
            val entered = wanted?.let { Qty.unconvert(portion.qtyMicro, it) }
            apply(Movement(
                id = newId(), opId = opId, itemId = item.id, receiptId = b.receiptId, packetId = b.packetId,
                qtyMicro = portion.qtyMicro,
                enteredMicro = entered ?: portion.qtyMicro,
                enteredUnit = if (entered != null) r.unit else item.baseUnit,
                factorMicro = if (entered != null) wanted else Qty.ONE,
                fromLocationId = b.locationId, fromStatus = b.status, toLocationId = toLocation, toStatus = toStatus,
            ))
        }
        PostResult.Posted(opId)
    }

    /** Returned stock goes to quarantine until inspected and released. */
    suspend fun returnIssued(opId: String, r: ReturnRequest): PostResult = post(opId) {
        val issued = dao.movement(r.issueMovementId) ?: reject(StockError.NotFound)
        val issueOp = dao.op(issued.opId) ?: reject(StockError.NotFound)
        if (issueOp.type != OpType.ISSUE) reject(StockError.NotAllowed)
        if (dao.reversalOf(issueOp.id) != null) reject(StockError.AlreadyReversed)
        val item = db.items().get(issued.itemId) ?: reject(StockError.NotFound)
        val receipt = dao.receipt(issued.receiptId) ?: reject(StockError.NotFound)
        if (db.master().location(r.locationId) == null) reject(StockError.NotFound)
        if (r.enteredMicro <= 0) reject(StockError.InvalidQuantity)
        val factor = if (r.unit == Units.PACKET && item.baseUnit != Units.PACKET) receipt.packMicro ?: reject(StockError.NoConversion)
        else Units.factorMicro(r.unit, item.baseUnit, receipt.packMicro, item.boxMicro) ?: reject(StockError.NoConversion)
        checkUnitPrecision(r.unit, r.enteredMicro, item)
        val base = Qty.convert(r.enteredMicro, factor) ?: reject(StockError.TooPrecise)
        if (!Qty.fitsPrecision(base, item.precision)) reject(StockError.TooPrecise)
        val outstanding = issued.qtyMicro - dao.returned(issued.id)
        if (base > outstanding) reject(StockError.ReturnTooLarge(outstanding))

        dao.insertOp(StockOp(opId, OpType.RETURN, clock.now(), clock.today().toString(), r.reference.trim(), r.party.trim(), r.reason.trim()))
        apply(Movement(
            id = newId(), opId = opId, itemId = item.id, receiptId = receipt.id, packetId = issued.packetId,
            qtyMicro = base, enteredMicro = r.enteredMicro, enteredUnit = r.unit, factorMicro = factor,
            toLocationId = r.locationId, toStatus = StockStatus.QUARANTINE, issueMovementId = issued.id,
        ))
        PostResult.Posted(opId)
    }

    /** Writes a linked compensating entry; the original is never changed. */
    suspend fun reverse(opId: String, targetOpId: String, reason: String): PostResult = post(opId) {
        if (reason.isBlank()) reject(StockError.ReasonRequired)
        val target = dao.op(targetOpId) ?: reject(StockError.NotFound)
        if (target.type == OpType.REVERSAL) reject(StockError.NotAllowed)
        if (dao.reversalOf(targetOpId) != null) reject(StockError.AlreadyReversed)
        val movements = dao.movements(targetOpId)
        if (target.type == OpType.ISSUE && movements.any { dao.returned(it.id) != 0L }) reject(StockError.HasReturns)

        dao.insertOp(StockOp(
            opId, OpType.REVERSAL, clock.now(), clock.today().toString(), target.reference, target.party,
            reason.trim(), reversesOpId = targetOpId,
        ))
        movements.asReversed().forEach { m ->
            if (m.toLocationId != null && m.toStatus != null) {
                val held = dao.balance(m.receiptId, m.toLocationId, m.packetId.orEmpty(), m.toStatus)?.qtyMicro ?: 0L
                if (held < m.qtyMicro) reject(StockError.StockMovedSince)
            }
            apply(m.copy(
                seq = 0, id = newId(), opId = opId,
                fromLocationId = m.toLocationId, fromStatus = m.toStatus,
                toLocationId = m.fromLocationId, toStatus = m.fromStatus,
            ))
        }
        PostResult.Posted(opId)
    }

    /** Appends a movement and updates both buckets. Call only inside a transaction. */
    internal suspend fun apply(m: Movement) {
        dao.insertMovement(m)
        if (m.fromLocationId == null) unarchive(m.itemId)
        if (m.fromLocationId != null) adjust(m, m.fromLocationId, m.fromStatus!!, -m.qtyMicro)
        if (m.toLocationId != null) adjust(m, m.toLocationId, m.toStatus!!, m.qtyMicro)
    }

    /** Stock coming back to an archived item brings the item back, so it can never be hidden. */
    private suspend fun unarchive(itemId: String) {
        val item = db.items().get(itemId)?.takeIf { it.archived } ?: return
        db.items().update(item.copy(archived = false, updatedAt = clock.now()))
        db.master().insertAudit(AuditLog(at = clock.now(), entity = "item", entityId = itemId, field = "archived", oldValue = "true", newValue = "false"))
    }

    private suspend fun adjust(m: Movement, locationId: String, status: StockStatus, delta: Long) {
        val key = m.packetId.orEmpty()
        val old = dao.balance(m.receiptId, locationId, key, status)
        val next = Math.addExact(old?.qtyMicro ?: 0L, delta)
        check(next >= 0) { "Negative balance" }
        val row = Balance(m.receiptId, locationId, key, status, m.itemId, next)
        if (next == 0L) old?.let { dao.deleteBalance(it) } else dao.putBalance(row)
    }

    private suspend fun checkUnitPrecision(unit: String, enteredMicro: Long, item: Item) {
        val def = db.master().unit(unit) ?: reject(StockError.NoConversion)
        val decimals = def.allowsDecimal || (unit == item.baseUnit && item.precision > 0)
        if (!decimals && enteredMicro % Qty.ONE != 0L) reject(StockError.TooPrecise)
    }

    private fun newId() = UUID.randomUUID().toString()

    companion object {
        private const val MAX_ON_HAND = 1_000 * Qty.MAX_ENTRY
        val MOVE_TYPES = setOf(OpType.ISSUE, OpType.TRANSFER, OpType.QUARANTINE, OpType.RELEASE, OpType.DAMAGE, OpType.DISPOSE)
        val REASON_REQUIRED = setOf(OpType.RELEASE, OpType.DAMAGE, OpType.DISPOSE)
    }
}
