package com.stockregister.app.qr

import androidx.room.withTransaction
import com.stockregister.app.core.AppClock
import com.stockregister.app.core.Qty
import com.stockregister.app.data.*
import com.stockregister.app.qr.QrPayload.Key
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** What a linked label points at. */
sealed interface LabelTarget {
    val itemId: String
    data class Item(override val itemId: String) : LabelTarget
    data class Batch(override val itemId: String, val batch: String) : LabelTarget
    data class Receipt(override val itemId: String, val receiptId: String) : LabelTarget
    data class Location(override val itemId: String, val locationId: String) : LabelTarget
    data class Packet(override val itemId: String, val receiptId: String, val packetId: String) : LabelTarget
}

data class LabelData(val label: Label, val fields: List<Pair<String, String>>)

/** Text in a code is stored in one Unicode form; the register keeps what was typed. */
private fun same(a: String?, b: String?): Boolean = a == b || (a != null && b != null && QrPayload.clean(a) == QrPayload.clean(b))

data class Comparison(val key: String, val printed: String, val current: String) {
    val changed get() = printed != current
}

sealed interface Resolution {
    /** Nothing local to compare with: the printed values are all we know. */
    data object Unknown : Resolution
    data object LocalSnapshot : Resolution
    data class Match(
        val label: Label, val item: Item, val current: List<Pair<String, String>>, val rows: List<StockRow>,
        val comparison: List<Comparison>,
    ) : Resolution
    /** The reference exists here but other fields contradict it; nothing is linked. */
    data object Mismatch : Resolution
}

class Labels(private val db: AppDatabase, private val clock: AppClock = AppClock.System) {

    fun generatedNow(): String = Instant.ofEpochMilli(clock.now()).atZone(ZoneId.systemDefault())
        .truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun scopeOf(kind: LabelKind) = kind.name.lowercase().replaceFirstChar { it.uppercase() }

    private fun keyOf(t: LabelTarget) = when (t) {
        is LabelTarget.Item -> "ITEM:${t.itemId}"
        is LabelTarget.Batch -> "BATCH:${t.itemId}:${t.batch}"
        is LabelTarget.Receipt -> "RECEIPT:${t.receiptId}"
        is LabelTarget.Location -> "LOCATION:${t.itemId}:${t.locationId}"
        is LabelTarget.Packet -> "PACKET:${t.packetId}"
    }

    /** The same target always reuses its label, so copies and reprints keep one identity. */
    suspend fun forTarget(target: LabelTarget): LabelData = db.withTransaction {
        val key = keyOf(target)
        val label = db.labels().byTarget(key) ?: Label(
            id = UUID.randomUUID().toString(),
            kind = when (target) {
                is LabelTarget.Item -> LabelKind.ITEM
                is LabelTarget.Batch -> LabelKind.BATCH
                is LabelTarget.Receipt -> LabelKind.RECEIPT
                is LabelTarget.Location -> LabelKind.LOCATION
                is LabelTarget.Packet -> LabelKind.PACKET
            },
            itemId = target.itemId,
            receiptId = (target as? LabelTarget.Receipt)?.receiptId ?: (target as? LabelTarget.Packet)?.receiptId,
            locationId = (target as? LabelTarget.Location)?.locationId,
            packetId = (target as? LabelTarget.Packet)?.packetId,
            batch = (target as? LabelTarget.Batch)?.batch,
            targetKey = key,
            createdAt = clock.now(),
        ).also { db.labels().insert(it) }
        LabelData(label, fields(label))
    }

    /** A standalone label: an identity of its own and no link to stock. */
    suspend fun saveSnapshot(id: String, payload: String) = db.withTransaction {
        if (db.labels().get(id) == null) {
            db.labels().insert(Label(id = id, kind = LabelKind.SNAPSHOT, payload = payload, createdAt = clock.now()))
        }
    }

    /**
     * The batch a label stands for now. When every receipt that had the printed batch was corrected, the audit
     * log leads to the corrected one.
     */
    private suspend fun batchOf(label: Label): String {
        val printed = label.batch.orEmpty()
        val receipts = db.stock().receipts(label.itemId ?: return printed)
        if (receipts.any { it.batch == printed }) return printed
        return receipts.filter { receipt -> db.master().audit(receipt.id).any { it.field == "batch" && it.oldValue == printed } }
            .map { it.batch }.distinct().singleOrNull()?.ifEmpty { null } ?: printed
    }

    /** Balance buckets that belong to the label's scope. */
    private suspend fun rowsOf(label: Label): List<StockRow> {
        val rows = db.stock().stock(label.itemId ?: return emptyList())
        val batch = if (label.kind == LabelKind.BATCH) batchOf(label) else ""
        return when (label.kind) {
            LabelKind.ITEM -> rows
            LabelKind.BATCH -> rows.filter { it.batch == batch }
            LabelKind.RECEIPT -> rows.filter { it.balance.receiptId == label.receiptId }
            LabelKind.LOCATION -> rows.filter { it.balance.locationId == label.locationId }
            LabelKind.PACKET -> rows.filter { it.balance.packetKey == label.packetId }
            LabelKind.SNAPSHOT -> emptyList()
        }
    }

    /** Current values for a linked label, in payload keys. Dates and places appear only when unambiguous. */
    suspend fun fields(label: Label): List<Pair<String, String>> {
        val item = db.items().get(label.itemId!!) ?: return emptyList()
        val rows = rowsOf(label)
        val batch = if (label.kind == LabelKind.BATCH) batchOf(label) else ""
        val receipts = when (label.kind) {
            LabelKind.ITEM, LabelKind.LOCATION -> emptyList()
            LabelKind.BATCH -> db.stock().receipts(item.id).filter { it.batch == batch }
            else -> listOfNotNull(db.stock().receipt(label.receiptId!!))
        }
        fun same(pick: (Receipt) -> String?) = receipts.map(pick).distinct().singleOrNull().orEmpty()
        val location = when (label.kind) {
            LabelKind.LOCATION -> db.master().location(label.locationId!!)?.name.orEmpty()
            LabelKind.ITEM -> ""
            else -> rows.map { it.locationName }.distinct().joinToString(", ")
        }
        return listOf(
            Key.NAME to item.name,
            Key.QUANTITY to Qty.format(rows.sumOf { it.balance.qtyMicro }),
            Key.UNIT to item.baseUnit,
            Key.RECEIVED to same { it.receivedDate },
            Key.MANUFACTURED to same { it.mfgDate },
            Key.EXPIRY to same { it.expiryDate },
            Key.BATCH to if (label.kind == LabelKind.BATCH) batch else same { it.batch },
            Key.LOCATION to location,
            Key.SUPPLIER to same { it.supplier },
            Key.SUPPLY_REF to same { it.reference },
            Key.ITEM_ID to item.code,
            Key.SCOPE to scopeOf(label.kind),
            Key.REFERENCE to label.id,
            Key.GENERATED to generatedNow(),
        ).filter { it.second.isNotEmpty() }
    }

    suspend fun resolve(printed: QrPayload.Parsed.Valid): Resolution {
        val reference = printed[Key.REFERENCE] ?: return Resolution.Unknown
        val label = db.labels().get(reference.lowercase()) ?: return Resolution.Unknown
        val scope = printed[Key.SCOPE]
        if (scope != null && !scope.equals(scopeOf(label.kind), true)) return Resolution.Mismatch
        if (label.kind == LabelKind.SNAPSHOT) return Resolution.LocalSnapshot
        val item = db.items().get(label.itemId!!) ?: return Resolution.Mismatch

        // A printed value must be the current one or one that the audit log shows was current earlier.
        suspend fun wasEver(value: String?, now: Set<String>, entities: List<String>, field: String): Boolean =
            value == null || now.any { same(it, value) } || entities.any { id -> db.master().audit(id).any { it.field == field && same(it.oldValue, value) } }

        if (!wasEver(printed[Key.ITEM_ID], setOf(item.code), listOf(item.id), "code")) return Resolution.Mismatch
        // The label as it stands now: a corrected batch is followed everywhere the match is used.
        val today = if (label.kind == LabelKind.BATCH) label.copy(batch = batchOf(label)) else label
        val receiptIds = when (label.kind) {
            LabelKind.BATCH -> db.stock().receipts(item.id).filter { it.batch == today.batch }.map { it.id }
            LabelKind.RECEIPT, LabelKind.PACKET -> listOf(label.receiptId!!)
            else -> emptyList()
        }
        if (receiptIds.isNotEmpty()) {
            val batches = receiptIds.mapNotNull { db.stock().receipt(it)?.batch }.toSet() + label.batch.orEmpty()
            if (!wasEver(printed[Key.BATCH], batches, receiptIds, "batch")) return Resolution.Mismatch
        }

        val current = fields(label)
        val now = current.toMap()
        val compared = listOf(
            Key.NAME, Key.QUANTITY, Key.UNIT, Key.BATCH, Key.EXPIRY, Key.MANUFACTURED, Key.RECEIVED, Key.LOCATION, Key.SUPPLIER,
        ).mapNotNull { key ->
            val was = printed[key]
            val isNow = now[key]
            if (was == null && isNow == null) null else Comparison(key, was.orEmpty(), if (same(isNow, was)) was.orEmpty() else isNow.orEmpty())
        }.filter { it.printed.isNotEmpty() }
        return Resolution.Match(today, item, current, rowsOf(label), compared)
    }
}
