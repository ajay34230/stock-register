package com.stockregister.app.port

import androidx.room.withTransaction
import com.stockregister.app.core.AppClock
import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import com.stockregister.app.core.isIsoDate
import com.stockregister.app.data.*
import com.stockregister.app.report.Cell
import com.stockregister.app.report.XlsxWriter
import com.stockregister.app.stock.PostResult
import com.stockregister.app.stock.ReceiveRequest
import com.stockregister.app.stock.StockService
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

enum class Field(val header: String, val items: Boolean) {
    CODE("Code", true), NAME("Name", true), UNIT("Unit", true), CATEGORY("Category", true),
    MINIMUM("Low stock level", true), PACK("Pack size", true), BOX("Box size", true), NOTES("Notes", true),
    S_CODE("Item code", false), S_NAME("Item name", false), S_QUANTITY("Quantity", false), S_UNIT("Unit", false),
    S_RECEIVED("Received date", false), S_LOCATION("Location", false), S_BATCH("Batch", false),
    S_EXPIRY("Expiry date", false), S_MFG("Manufactured date", false), S_SUPPLIER("Supplier", false), S_REFERENCE("Reference", false),
}

enum class RowProblem { MISSING_NAME, MISSING_QUANTITY, BAD_NUMBER, BAD_DATE, UNKNOWN_UNIT, UNKNOWN_ITEM, AMBIGUOUS_ITEM, BAD_CONVERSION, DUPLICATE_CODE, EXPIRY_BEFORE_MFG }

data class RowError(val sheet: String, val row: Int, val problem: RowProblem)

/** Column index chosen for each field; -1 means not in the file. */
typealias Mapping = Map<Field, Int>

private data class NewItem(val draft: ItemDraft, val key: String)

private data class NewStock(val itemRef: String, val request: ReceiveRequest, val locationName: String, val key: String)

class ImportPlan internal constructor(
    val fileHash: String,
    val errors: List<RowError>,
    val newItems: Int,
    val newReceipts: Int,
    val duplicates: Int,
    internal val items: List<Any>,
    internal val stock: List<Any>,
    /** Opening Stock rows whose batch has other dates here or higher up in the file. They do not stop the import. */
    val batchNotes: List<Int> = emptyList(),
) {
    val canImport get() = errors.isEmpty() && (newItems + newReceipts) > 0
}

class Importer(
    private val db: AppDatabase,
    private val master: MasterRepository,
    private val stock: StockService,
    private val clock: AppClock = AppClock.System,
) {
    companion object {
        const val ITEMS = "Items"
        const val STOCK = "Opening Stock"
        private const val SEPARATOR = "\u001F"

        /** Matches headers ignoring case and spacing. */
        fun autoMapping(sheets: Map<String, List<List<String>>>): Mapping = Field.entries.associateWith { field ->
            val header = sheets[if (field.items) ITEMS else STOCK]?.firstOrNull().orEmpty()
            header.indexOfFirst { it.filter(Char::isLetterOrDigit).equals(field.header.filter(Char::isLetterOrDigit), true) }
        }

        fun writeTemplate(out: OutputStream) {
            fun headers(items: Boolean) = Field.entries.filter { it.items == items }.map { it.header }
            fun row(vararg values: String): List<Cell> = values.map { Cell.Text(it) }
            val help = listOf(
                row("Fill the Items sheet (master data) and the Opening Stock sheet. This sheet is ignored."),
                row("Required: Items need Name and Unit. Stock needs Item code or Item name, Quantity and Unit."),
                row("Dates are yyyy-mm-dd. Keep cells as text. Formulas are refused."),
                row("Example item: Code RICE-01, Name Basmati Rice, Unit kg, Low stock level 10, Pack size 2.5, Box size 25 (both in the item's unit)"),
                row("Example stock: Item code RICE-01, Quantity 4, Unit Packet, Received date 2026-01-15, Location Store 01"),
            )
            XlsxWriter.write(out, listOf(
                XlsxWriter.Sheet(ITEMS, headers(true), emptySequence()),
                XlsxWriter.Sheet(STOCK, headers(false), emptySequence()),
                XlsxWriter.Sheet("Instructions", listOf("How to use"), help.asSequence()),
            ))
        }
    }

    private fun sha(text: ByteArray) = MessageDigest.getInstance("SHA-256").digest(text).joinToString("") { "%02x".format(it) }

    private fun date(value: String): String? {
        if (isIsoDate(value)) return value
        // A date typed into a numeric cell arrives as the spreadsheet's day number.
        val serial = value.toLongOrNull() ?: return null
        return if (serial in 20_000..80_000) LocalDate.of(1899, 12, 30).plusDays(serial).toString() else null
    }

    suspend fun plan(sheets: Map<String, List<List<String>>>, mapping: Mapping, fileHash: String): ImportPlan {
        val errors = mutableListOf<RowError>()
        val items = mutableListOf<NewItem>()
        val receipts = mutableListOf<NewStock>()
        var duplicates = 0
        val units = Units.builtins.map { it.code }.toMutableList()
        val allUnits = mutableMapOf<String, String>()
        units.forEach { allUnits[it.lowercase()] = it }
        val existing = db.items().all()
        val knownUnits = existing.map { it.baseUnit } + units
        knownUnits.forEach { allUnits[it.lowercase()] = it }

        suspend fun unitCode(text: String): String? = allUnits[text.lowercase()] ?: db.master().unit(text)?.code

        fun cells(sheet: String) = sheets[sheet].orEmpty().drop(1).withIndex().filter { (_, r) -> r.any { it.isNotBlank() } }
        fun value(row: List<String>, field: Field) = mapping[field]?.takeIf { it >= 0 }?.let { row.getOrNull(it) }.orEmpty().trim()
        val occurrences = mutableMapOf<String, Int>()
        fun rowKey(sheet: String, values: List<String>): String {
            val base = sheet + "\u001F" + values.joinToString("\u001F")
            val n = occurrences.merge(base, 1, Int::plus)!!
            return sha("$base\u001F$n".toByteArray())
        }

        val codes = mutableSetOf<String>()
        for ((index, row) in cells(ITEMS)) {
            val number = index + 2
            fun fail(p: RowProblem) { errors += RowError(ITEMS, number, p) }
            val name = value(row, Field.NAME)
            val code = value(row, Field.CODE)
            if (name.isEmpty()) { fail(RowProblem.MISSING_NAME); continue }
            val unit = unitCode(value(row, Field.UNIT)) ?: run { fail(RowProblem.UNKNOWN_UNIT); null } ?: continue
            val minimum = value(row, Field.MINIMUM).let { if (it.isEmpty()) 0L else Qty.parse(it) }
            val pack = value(row, Field.PACK).let { if (it.isEmpty()) null else Qty.parse(it)?.takeIf { p -> p > 0 } }
            val box = value(row, Field.BOX).let { if (it.isEmpty()) null else Qty.parse(it)?.takeIf { b -> b > 0 } }
            if (minimum == null || (box == null && value(row, Field.BOX).isNotEmpty()) || (pack == null && value(row, Field.PACK).isNotEmpty())) { fail(RowProblem.BAD_NUMBER); continue }
            if (code.isNotEmpty() && !codes.add(code.lowercase())) { fail(RowProblem.DUPLICATE_CODE); continue }
            val exists = if (code.isNotEmpty()) db.items().byCode(code) != null else db.items().byName(name).isNotEmpty()
            val key = rowKey(ITEMS, listOf(code, name, unit))
            // An imported item that was renamed or archived since then is not created again.
            if (exists || db.master().imported(key) > 0) { duplicates++; continue }
            items += NewItem(
                ItemDraft(name = name, code = code, category = value(row, Field.CATEGORY), baseUnit = unit,
                    minMicro = minimum, packMicro = pack, boxMicro = box, notes = value(row, Field.NOTES)),
                key,
            )
        }

        val matched = mutableMapOf<String, Int>()
        val batchDates = mutableMapOf<String, Pair<String?, String?>>()
        val batchNotes = mutableListOf<Int>()
        val pendingByCode = items.filter { it.draft.code.isNotEmpty() }.groupBy { it.draft.code.lowercase() }
        val pendingByName = items.groupBy { it.draft.name.lowercase() }
        for ((index, row) in cells(STOCK)) {
            val number = index + 2
            fun fail(p: RowProblem) { errors += RowError(STOCK, number, p) }
            val code = value(row, Field.S_CODE)
            val name = value(row, Field.S_NAME)
            val byCode = if (code.isNotEmpty()) db.items().byCode(code) else null
            val byName = if (code.isEmpty() && name.isNotEmpty()) db.items().byName(name) else emptyList()
            val pending = (if (code.isNotEmpty()) pendingByCode[code.lowercase()] else pendingByName[name.lowercase()]).orEmpty()
            if (byName.size + (if (code.isEmpty()) pending.size else 0) > 1) { fail(RowProblem.AMBIGUOUS_ITEM); continue }
            val item = byCode ?: byName.singleOrNull()
            val draft = pending.singleOrNull()?.draft
            val base = item?.baseUnit ?: draft?.baseUnit
            val unitText = value(row, Field.S_UNIT)
            val location = value(row, Field.S_LOCATION)
            val batch = value(row, Field.S_BATCH)
            val supplier = value(row, Field.S_SUPPLIER)
            val reference = value(row, Field.S_REFERENCE)
            val receivedText = value(row, Field.S_RECEIVED)
            val expiryText = value(row, Field.S_EXPIRY)
            // Built only from what the file says, so later edits to the item never make an old row look new.
            fun natural(quantity: Long, unit: String) = listOf(
                code.ifEmpty { name }.lowercase(), receivedText, Qty.format(quantity), unit, batch, supplier, reference,
                expiryText.let { if (it.isEmpty()) "" else date(it).orEmpty() }, location.lowercase(),
            )
            if (base == null || item?.archived == true) {
                val q = Qty.parse(value(row, Field.S_QUANTITY))
                val u = unitCode(unitText)
                val known = q != null && u != null && db.master().imported(rowKey(STOCK, natural(q, u))) > 0
                if (known) duplicates++ else fail(RowProblem.UNKNOWN_ITEM)
                continue
            }
            val quantityText = value(row, Field.S_QUANTITY)
            if (quantityText.isEmpty()) { fail(RowProblem.MISSING_QUANTITY); continue }
            val quantity = Qty.parse(quantityText)?.takeIf { it > 0 }
            if (quantity == null) { fail(RowProblem.BAD_NUMBER); continue }
            val unit = unitCode(unitText.ifEmpty { base })
            if (unit == null) { fail(RowProblem.UNKNOWN_UNIT); continue }
            val pack = item?.packMicro ?: draft?.packMicro
            val box = if (item != null) item.boxMicro else draft?.boxMicro
            val factor = Units.factorMicro(unit, base, pack, box)
            val precision = item?.precision ?: db.master().unit(base)?.let { master.precisionFor(it, null, pack, box) } ?: 0
            val converted = factor?.let { Qty.convert(quantity, it) }
            val whole = db.master().unit(unit)?.allowsDecimal == true || quantity % Qty.ONE == 0L
            val packFits = unit != Units.PACKET || Qty.fitsPrecision(factor ?: 0L, precision)
            if (converted == null || converted > Qty.MAX_ENTRY || !Qty.fitsPrecision(converted, precision) || !packFits || !whole) { fail(RowProblem.BAD_CONVERSION); continue }

            val received = if (receivedText.isEmpty()) clock.today().toString() else date(receivedText)
            val mfgText = value(row, Field.S_MFG)
            val expiry = if (expiryText.isEmpty()) null else date(expiryText)
            val mfg = if (mfgText.isEmpty()) null else date(mfgText)
            if (received == null || (expiryText.isNotEmpty() && expiry == null) || (mfgText.isNotEmpty() && mfg == null)) {
                fail(RowProblem.BAD_DATE); continue
            }
            if (mfg != null && expiry != null && expiry < mfg) { fail(RowProblem.EXPIRY_BEFORE_MFG); continue }

            val ref = item?.code ?: code.ifEmpty { name }
            val natural = natural(quantity, unit)
            val key = rowKey(STOCK, natural)
            // Counted before the import log is asked, so that rows imported earlier use up their own receipts.
            val used = matched.merge((listOf(item?.id.orEmpty()) + natural.drop(1)).joinToString(SEPARATOR), 1, Int::plus)!!
            if (db.master().imported(key) > 0) { duplicates++; continue }
            if (item != null) {
                // The same delivery already entered by hand is not added again.
                val same = db.stock().receipts(item.id).count {
                    (receivedText.isEmpty() || it.receivedDate == received) && it.enteredMicro == quantity && it.enteredUnit == unit &&
                        it.batch == batch && it.supplier == supplier && it.reference == reference && it.expiryDate == expiry
                }
                if (used <= same) { duplicates++; continue }
            }
            if (batch.isNotEmpty()) {
                val dates = mfg to expiry
                val earlier = batchDates.getOrPut("${ref.lowercase()}$SEPARATOR${batch.lowercase()}") { dates }
                if (earlier != dates || (item != null && master.batchConflict(item.id, batch, mfg, expiry))) batchNotes += number
            }
            receipts += NewStock(
                ref,
                ReceiveRequest("", quantity, unit, UNASSIGNED_LOCATION_ID, received, supplier, reference, batch, mfg, expiry),
                location, key,
            )
        }
        return ImportPlan(fileHash, errors, items.size, receipts.size, duplicates, items, receipts, batchNotes)
    }

    fun hash(bytes: ByteArray) = sha(bytes)

    private class Failed : RuntimeException()

    /** All rows are written in one transaction, or none are. Returns false if nothing was written. */
    suspend fun execute(plan: ImportPlan): Boolean {
        if (!plan.canImport) return false
        return try {
            db.withTransaction {
                val created = mutableMapOf<String, String>()
                // Items with their own code go first, so that automatic codes never take one of them.
                val items = plan.items.filterIsInstance<NewItem>().sortedBy { it.draft.code.isEmpty() }
                var number = -1L
                for (entry in items) {
                    var draft = entry.draft
                    if (draft.code.isEmpty()) {
                        number = if (number < 0) db.items().maxAutoCode() + 1 else number + 1
                        draft = draft.copy(code = master.autoCode(number))
                    }
                    val result = master.saveItem(draft) as? MasterResult.Saved ?: throw Failed()
                    created[entry.draft.code.ifEmpty { entry.draft.name }.lowercase()] = result.id
                    db.master().insertImport(ImportLog(entry.key, plan.fileHash, clock.now()))
                }
                for (entry in plan.stock.filterIsInstance<NewStock>()) {
                    val itemId = created[entry.itemRef.lowercase()]
                        ?: db.items().byCode(entry.itemRef)?.id
                        ?: db.items().byName(entry.itemRef).singleOrNull()?.id
                        ?: throw Failed()
                    val location = if (entry.locationName.isEmpty()) UNASSIGNED_LOCATION_ID
                    else db.master().locationByName(entry.locationName)?.id
                        ?: (master.saveLocation(Location("", entry.locationName)) as? MasterResult.Saved)?.id
                        ?: throw Failed()
                    val request = entry.request.copy(itemId = itemId, locationId = location)
                    if (stock.receiveForImport(UUID.randomUUID().toString(), request) !is PostResult.Posted) throw Failed()
                    db.master().insertImport(ImportLog(entry.key, plan.fileHash, clock.now()))
                }
                true
            }
        } catch (e: Failed) {
            false
        }
    }
}
