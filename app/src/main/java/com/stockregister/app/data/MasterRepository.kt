package com.stockregister.app.data

import androidx.room.withTransaction
import com.stockregister.app.core.AppClock
import com.stockregister.app.core.Dimension
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import java.util.UUID

/** Setting that holds the label layout used last. */
const val LABEL_LAYOUT_SETTING = "label_layout"

data class ItemDraft(
    val name: String,
    val code: String = "",
    val category: String = "",
    val baseUnit: String = "Nos",
    val precision: Int? = null,
    val minMicro: Long = 0,
    val packMicro: Long? = null,
    val boxMicro: Long? = null,
    val photo: String? = null,
    val notes: String = "",
    val customJson: String = "{}",
)

enum class MasterError { NAME_REQUIRED, DUPLICATE_CODE, DUPLICATE_NAME, UNKNOWN_UNIT, BAD_VALUE, UNIT_LOCKED, NOT_FOUND }

sealed interface MasterResult {
    data class Saved(val id: String) : MasterResult
    data class Failed(val error: MasterError) : MasterResult
}

/** Item, location and unit master data. Edits to used records are audited. */
class MasterRepository(private val db: AppDatabase, private val clock: AppClock = AppClock.System) {

    private fun fail(e: MasterError) = MasterResult.Failed(e)

    suspend fun nextCode(): String {
        return autoCode(db.items().maxAutoCode() + 1)
    }

    fun autoCode(number: Long) = "INV-" + number.toString().padStart(6, '0')

    /** Decimal places for an item. A packet or box size finer than the default raises it, so one can always be moved. */
    fun precisionFor(unit: UnitEntity, chosen: Int?, packMicro: Long?, boxMicro: Long? = null): Int {
        val base = chosen ?: Units.defaultPrecision(Dimension.valueOf(unit.dimension), unit.allowsDecimal)
        val sizes = listOfNotNull(packMicro, boxMicro)
        if (sizes.isEmpty() || !unit.allowsDecimal) return base
        return (base..Qty.SCALE).firstOrNull { places -> sizes.all { Qty.fitsPrecision(it, places) } } ?: base
    }

    /** Creates an item, or edits [id]. Similar names are allowed; the form warns using ItemDao.byName. */
    suspend fun saveItem(draft: ItemDraft, id: String? = null): MasterResult = db.withTransaction {
        val name = draft.name.trim()
        if (name.isEmpty()) return@withTransaction fail(MasterError.NAME_REQUIRED)
        val old = id?.let { db.items().get(it) ?: return@withTransaction fail(MasterError.NOT_FOUND) }
        val unit = db.master().unit(draft.baseUnit) ?: return@withTransaction fail(MasterError.UNKNOWN_UNIT)
        val precision = precisionFor(unit, draft.precision, draft.packMicro, draft.boxMicro)
        if (precision !in 0..Qty.SCALE || draft.minMicro < 0) return@withTransaction fail(MasterError.BAD_VALUE)
        if (listOfNotNull(draft.packMicro, draft.boxMicro).any { it <= 0 || !Qty.fitsPrecision(it, precision) }) return@withTransaction fail(MasterError.BAD_VALUE)
        val used = old != null && db.stock().movementCount(old.id) > 0
        if (used && (old!!.baseUnit != unit.code || precision < old.precision)) return@withTransaction fail(MasterError.UNIT_LOCKED)
        val code = draft.code.trim().ifEmpty { old?.code ?: nextCode() }
        val clash = db.items().byCode(code)
        if (clash != null && clash.id != id) return@withTransaction fail(MasterError.DUPLICATE_CODE)

        val now = clock.now()
        val item = Item(
            id = old?.id ?: UUID.randomUUID().toString(), code = code, name = name, category = draft.category.trim(),
            baseUnit = unit.code, precision = precision, minMicro = draft.minMicro, packMicro = draft.packMicro, boxMicro = draft.boxMicro,
            photo = draft.photo, notes = draft.notes.trim(), customJson = draft.customJson,
            archived = old?.archived ?: false, createdAt = old?.createdAt ?: now, updatedAt = now,
        )
        if (old == null) db.items().insert(item) else {
            db.items().update(item)
            audit("item", item.id, "code", old.code, item.code)
            audit("item", item.id, "name", old.name, item.name)
            audit("item", item.id, "category", old.category, item.category)
            audit("item", item.id, "minimum", Qty.format(old.minMicro), Qty.format(item.minMicro))
            audit("item", item.id, "packSize", old.packMicro?.let(Qty::format).orEmpty(), item.packMicro?.let(Qty::format).orEmpty())
            audit("item", item.id, "boxSize", old.boxMicro?.let(Qty::format).orEmpty(), item.boxMicro?.let(Qty::format).orEmpty())
            audit("item", item.id, "notes", old.notes, item.notes)
            audit("item", item.id, "precision", old.precision.toString(), item.precision.toString())
            audit("item", item.id, "photo", old.photo.orEmpty(), item.photo.orEmpty())
            audit("item", item.id, "customFields", old.customJson, item.customJson)
        }
        MasterResult.Saved(item.id)
    }

    /** Returns false, changing nothing, while the item still has stock: archived items leave every list and total. */
    suspend fun setArchived(itemId: String, archived: Boolean): Boolean = db.withTransaction {
        val item = db.items().get(itemId) ?: return@withTransaction false
        if (archived && db.stock().stock(itemId).any { it.balance.qtyMicro > 0 }) return@withTransaction false
        db.items().update(item.copy(archived = archived, updatedAt = clock.now()))
        audit("item", itemId, "archived", item.archived.toString(), archived.toString())
        true
    }

    /** Descriptive receipt fields only. Quantity, unit and factor stay as posted. */
    suspend fun editReceipt(
        receiptId: String, supplier: String, reference: String, batch: String, mfgDate: String?, expiryDate: String?,
    ): MasterResult = db.withTransaction {
        val old = db.stock().receipt(receiptId) ?: return@withTransaction fail(MasterError.NOT_FOUND)
        if (mfgDate != null && expiryDate != null && expiryDate < mfgDate) return@withTransaction fail(MasterError.BAD_VALUE)
        val new = old.copy(
            supplier = supplier.trim(), reference = reference.trim(), batch = batch.trim(),
            mfgDate = mfgDate, expiryDate = expiryDate, updatedAt = clock.now(),
        )
        db.stock().updateReceipt(new)
        // A corrected date starts its reminders afresh.
        if (old.expiryDate != new.expiryDate) db.master().clearAlert(receiptId, "expiry")
        audit("receipt", receiptId, "supplier", old.supplier, new.supplier)
        audit("receipt", receiptId, "reference", old.reference, new.reference)
        audit("receipt", receiptId, "batch", old.batch, new.batch)
        audit("receipt", receiptId, "mfgDate", old.mfgDate.orEmpty(), new.mfgDate.orEmpty())
        audit("receipt", receiptId, "expiryDate", old.expiryDate.orEmpty(), new.expiryDate.orEmpty())
        MasterResult.Saved(receiptId)
    }

    /** True when another receipt of the same batch carries different dates. [exceptReceiptId] is the one being edited. */
    suspend fun batchConflict(
        itemId: String, batch: String, mfgDate: String?, expiryDate: String?, exceptReceiptId: String? = null,
    ): Boolean =
        batch.isNotBlank() && db.stock().receipts(itemId).any {
            it.id != exceptReceiptId && it.batch.equals(batch.trim(), true) && (it.mfgDate != mfgDate || it.expiryDate != expiryDate)
        }

    suspend fun saveLocation(location: Location): MasterResult = db.withTransaction {
        val parts = listOf(location.store, location.room, location.rack, location.shelf, location.bin)
            .map { it.trim() }.filter { it.isNotEmpty() }
        val name = location.name.trim().ifEmpty { parts.joinToString(" / ") }
        if (name.isEmpty()) return@withTransaction fail(MasterError.NAME_REQUIRED)
        val clash = db.master().locationByName(name)
        if (clash != null && clash.id != location.id) return@withTransaction fail(MasterError.DUPLICATE_NAME)
        val id = location.id.ifEmpty { UUID.randomUUID().toString() }
        val old = db.master().location(id)
        val row = location.copy(id = id, name = name)
        if (old == null) db.master().insertLocation(row) else {
            db.master().updateLocation(row)
            audit("location", id, "name", old.name, name)
            fun parts(l: Location) = listOf(l.store, l.room, l.rack, l.shelf, l.bin).joinToString(" / ")
            audit("location", id, "parts", parts(old), parts(row))
        }
        MasterResult.Saved(id)
    }

    suspend fun addUnit(code: String, allowsDecimal: Boolean): MasterResult = db.withTransaction {
        val clean = code.trim()
        if (clean.isEmpty() || clean.length > 16) return@withTransaction fail(MasterError.BAD_VALUE)
        if (db.master().unit(clean) != null) return@withTransaction fail(MasterError.DUPLICATE_NAME)
        val id = UUID.randomUUID().toString()
        db.master().insertUnit(UnitEntity(id, clean, Dimension.CUSTOM.name, allowsDecimal, builtIn = false))
        MasterResult.Saved(id)
    }

    private suspend fun audit(entity: String, id: String, field: String, old: String, new: String) {
        if (old != new) db.master().insertAudit(AuditLog(at = clock.now(), entity = entity, entityId = id, field = field, oldValue = old, newValue = new))
    }
}
