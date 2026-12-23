package com.stockregister.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class StockStatus { AVAILABLE, QUARANTINE, DAMAGED }

enum class OpType { RECEIVE, ISSUE, RETURN, TRANSFER, QUARANTINE, RELEASE, DAMAGE, DISPOSE, COUNT_ADJUST, REVERSAL }

enum class CountState { DRAFT, POSTED, CANCELLED }

enum class LabelKind { ITEM, BATCH, RECEIPT, LOCATION, PACKET, SNAPSHOT }

const val UNASSIGNED_LOCATION_ID = "00000000-0000-0000-0000-000000000001"

@Entity(tableName = "item", indices = [Index("code", unique = true), Index("name"), Index("category")])
data class Item(
    @PrimaryKey val id: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val code: String,
    val name: String,
    val category: String = "",
    val baseUnit: String,
    val precision: Int,
    val minMicro: Long = 0,
    val packMicro: Long? = null,
    /** Base units in one box. Only converts what is typed; stock received in boxes is loose stock. */
    val boxMicro: Long? = null,
    val photo: String? = null,
    val notes: String = "",
    val customJson: String = "{}",
    val archived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "location", indices = [Index("name", unique = true)])
data class Location(
    @PrimaryKey val id: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val store: String = "",
    val room: String = "",
    val rack: String = "",
    val shelf: String = "",
    val bin: String = "",
    val archived: Boolean = false,
)

@Entity(tableName = "unit", indices = [Index("code", unique = true)])
data class UnitEntity(
    @PrimaryKey val id: String,
    val code: String,
    val dimension: String,
    val allowsDecimal: Boolean,
    val builtIn: Boolean,
)

@Entity(
    tableName = "receipt",
    foreignKeys = [ForeignKey(Item::class, ["id"], ["itemId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("itemId", "expiryDate"), Index("batch"), Index("supplier")],
)
data class Receipt(
    @PrimaryKey val id: String,
    val itemId: String,
    val receivedDate: String,
    val supplier: String = "",
    val reference: String = "",
    val batch: String = "",
    val mfgDate: String? = null,
    val expiryDate: String? = null,
    val enteredMicro: Long,
    val enteredUnit: String,
    val factorMicro: Long,
    val baseMicro: Long,
    /** Pack size of stock received in packets, frozen at receipt time, in base units. Null for loose stock. */
    val packMicro: Long? = null,
    val customJson: String = "{}",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "packet",
    foreignKeys = [ForeignKey(Receipt::class, ["id"], ["receiptId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("receiptId", "serial", unique = true), Index("serial")],
)
data class Packet(
    @PrimaryKey val id: String,
    val receiptId: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val serial: String,
    val contentMicro: Long,
)

@Entity(
    tableName = "stock_op",
    indices = [Index("reversesOpId", unique = true), Index("localDate", "type")],
)
data class StockOp(
    @PrimaryKey val id: String,
    val type: OpType,
    val at: Long,
    val localDate: String,
    val reference: String = "",
    val party: String = "",
    val reason: String = "",
    val reversesOpId: String? = null,
    val countId: String? = null,
)

@Entity(
    tableName = "movement",
    foreignKeys = [
        ForeignKey(StockOp::class, ["id"], ["opId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Item::class, ["id"], ["itemId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Receipt::class, ["id"], ["receiptId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("id", unique = true), Index("opId"), Index("itemId", "seq"), Index("receiptId"), Index("issueMovementId")],
)
data class Movement(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val id: String,
    val opId: String,
    val itemId: String,
    val receiptId: String,
    val packetId: String? = null,
    val qtyMicro: Long,
    val enteredMicro: Long,
    val enteredUnit: String,
    val factorMicro: Long,
    val fromLocationId: String? = null,
    val fromStatus: StockStatus? = null,
    val toLocationId: String? = null,
    val toStatus: StockStatus? = null,
    val issueMovementId: String? = null,
)

@Entity(
    tableName = "balance",
    primaryKeys = ["receiptId", "locationId", "packetKey", "status"],
    foreignKeys = [
        ForeignKey(Receipt::class, ["id"], ["receiptId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Location::class, ["id"], ["locationId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("itemId"), Index("locationId")],
)
data class Balance(
    val receiptId: String,
    val locationId: String,
    /** Packet id, or "" for untracked stock. */
    val packetKey: String,
    val status: StockStatus,
    val itemId: String,
    val qtyMicro: Long,
)

@Entity(tableName = "count_session")
data class CountSession(
    @PrimaryKey val id: String,
    val locationId: String,
    val state: CountState,
    val startSeq: Long,
    val createdAt: Long,
    val postedOpId: String? = null,
)

@Entity(tableName = "count_line", primaryKeys = ["sessionId", "receiptId", "packetKey", "status"])
data class CountLine(
    val sessionId: String,
    val receiptId: String,
    val packetKey: String,
    val status: StockStatus,
    val expectedMicro: Long,
    /** null means not counted, which is different from a counted zero. */
    val countedMicro: Long? = null,
)

@Entity(tableName = "label", indices = [Index("targetKey", unique = true), Index("itemId")])
data class Label(
    @PrimaryKey val id: String,
    val kind: LabelKind,
    val itemId: String? = null,
    val receiptId: String? = null,
    val locationId: String? = null,
    val packetId: String? = null,
    val batch: String? = null,
    val targetKey: String? = null,
    val payload: String? = null,
    val createdAt: Long,
)

@Entity(tableName = "template", indices = [Index("name", unique = true)])
data class Template(@PrimaryKey val id: String, val name: String, val specJson: String, val updatedAt: Long)

@Entity(tableName = "audit_log", indices = [Index("entityId")])
data class AuditLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val entity: String,
    val entityId: String,
    val field: String,
    val oldValue: String,
    val newValue: String,
)

@Entity(tableName = "alert_state", primaryKeys = ["recordId", "kind", "threshold"])
data class AlertState(val recordId: String, val kind: String, val threshold: Int, val shownAt: Long)

@Entity(tableName = "import_log")
data class ImportLog(@PrimaryKey val rowKey: String, val fileSha256: String, val at: Long)

@Entity(tableName = "setting")
data class Setting(@PrimaryKey val key: String, val value: String)
