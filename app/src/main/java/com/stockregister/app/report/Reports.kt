package com.stockregister.app.report

import android.content.Context
import com.stockregister.app.R
import com.stockregister.app.core.isExpired
import com.stockregister.app.data.*
import com.stockregister.app.ui.opLabel
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class ReportType(val title: Int, val dated: Boolean) {
    STOCK(R.string.rep_stock, false),
    BALANCES(R.string.rep_balances, false),
    LOW(R.string.rep_low, false),
    EXPIRY(R.string.rep_expiry, false),
    RECEIPTS(R.string.rep_receipts, true),
    ISSUES(R.string.rep_issues, true),
    TRANSFERS(R.string.rep_transfers, true),
    RETURNS(R.string.rep_returns, true),
    DAMAGES(R.string.rep_damages, true),
    COUNTS(R.string.rep_counts, true),
    LEDGER(R.string.rep_ledger, true),
}

/** Blank strings mean "no filter". */
data class ReportFilter(
    val from: String = "", val to: String = "", val itemId: String = "", val category: String = "",
    val batch: String = "", val locationId: String = "",
)

/** [context] supplies column names in the current app language. */
class Reports(private val db: AppDatabase, private val context: Context) {

    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun text(value: String) = Cell.Text(value)
    private fun number(value: Long) = Cell.Number(value)
    private fun cols(vararg ids: Int, numeric: Set<Int> = emptySet()) = ids.map { Column(s(it), it in numeric) }

    private val numbers = setOf(
        R.string.col_quantity, R.string.col_available, R.string.col_held, R.string.col_minimum,
        R.string.col_expected, R.string.col_counted, R.string.col_difference,
    )

    /** The filters in words, so a partial report can never pass for a full one. */
    private suspend fun filters(f: ReportFilter): List<String> = buildList {
        if (f.itemId.isNotEmpty()) add(s(R.string.field_item) + ": " + db.items().get(f.itemId)?.name.orEmpty())
        if (f.category.isNotEmpty()) add(s(R.string.field_category) + ": " + f.category)
        if (f.batch.isNotEmpty()) add(s(R.string.field_batch) + ": " + f.batch)
        if (f.locationId.isNotEmpty()) add(s(R.string.field_location) + ": " + db.master().location(f.locationId)?.name.orEmpty())
    }

    private suspend fun table(type: ReportType, filter: ReportFilter, columns: List<Column>, rows: List<List<Cell>>): Table {
        val subtitle = buildList {
            add(s(R.string.generated_at, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))))
            if (type.dated) add(s(R.string.period, filter.from.ifEmpty { "—" }, filter.to.ifEmpty { "—" }))
            addAll(filters(filter))
        }
        return Table(s(type.title), subtitle, columns, rows)
    }

    suspend fun build(type: ReportType, filter: ReportFilter, today: String, soon: String): Table = when (type) {
        ReportType.STOCK, ReportType.LOW -> summaries(type, filter, today, soon)
        ReportType.BALANCES, ReportType.EXPIRY -> balances(type, filter, today, soon)
        ReportType.COUNTS -> counts(filter)
        else -> ledger(type, filter)
    }

    private suspend fun summaries(type: ReportType, f: ReportFilter, today: String, soon: String): Table {
        val stock = db.stock().allStock().filter {
            (f.batch.isEmpty() || it.batch == f.batch) && (f.locationId.isEmpty() || it.balance.locationId == f.locationId)
        }.groupBy { it.balance.itemId }
        val day = java.time.LocalDate.parse(today)
        val narrowed = f.batch.isNotEmpty() || f.locationId.isNotEmpty()
        val items = db.items().list(today, soon, "", f.category, "ALL", "NAME")
            .filter { f.itemId.isEmpty() || it.item.id == f.itemId }
            .filter { !narrowed || it.item.id in stock }
            .filter { type != ReportType.LOW || it.isLow || it.isZero }
        // With a batch or location filter, quantities cover only the matching stock.
        fun part(item: String, available: Boolean) = stock[item].orEmpty().filter {
            (it.balance.status == StockStatus.AVAILABLE && !isExpired(it.expiryDate, day)) == available
        }.sumOf { it.balance.qtyMicro }
        return table(type, f,
            cols(R.string.col_code, R.string.col_item, R.string.col_category, R.string.col_available, R.string.col_held,
                R.string.col_minimum, R.string.col_unit, numeric = numbers),
            items.map {
                val available = if (narrowed) part(it.item.id, true) else it.availableMicro
                val held = if (narrowed) part(it.item.id, false) else it.heldMicro
                listOf(text(it.item.code), text(it.item.name), text(it.item.category), number(available), number(held),
                    number(it.item.minMicro), text(it.item.baseUnit))
            })
    }

    private suspend fun balances(type: ReportType, f: ReportFilter, today: String, soon: String): Table {
        val items = db.items().all().associateBy { it.id }
        val day = java.time.LocalDate.parse(today)
        val rows = db.stock().allStock().filter { row ->
            val item = items.getValue(row.balance.itemId)
            (f.itemId.isEmpty() || row.balance.itemId == f.itemId) && (f.category.isEmpty() || item.category == f.category) &&
                (f.batch.isEmpty() || row.batch == f.batch) && (f.locationId.isEmpty() || row.balance.locationId == f.locationId) &&
                (type != ReportType.EXPIRY || (row.expiryDate != null && row.expiryDate <= soon))
        }.sortedWith(
            if (type == ReportType.EXPIRY) compareBy { it.expiryDate }
            else compareBy<StockRow> { items.getValue(it.balance.itemId).name.lowercase() }.thenBy { it.batch }.thenBy { it.locationName },
        )
        return table(type, f,
            cols(R.string.col_code, R.string.col_item, R.string.col_batch, R.string.col_location, R.string.col_status,
                R.string.col_expiry, R.string.col_quantity, R.string.col_unit, numeric = numbers),
            rows.map { row ->
                val item = items.getValue(row.balance.itemId)
                val status = when {
                    isExpired(row.expiryDate, day) -> R.string.status_expired
                    row.balance.status == StockStatus.QUARANTINE -> R.string.status_quarantine
                    row.balance.status == StockStatus.DAMAGED -> R.string.status_damaged
                    else -> R.string.status_available
                }
                val batch = listOfNotNull(row.batch.ifEmpty { null }, row.packetSerial).joinToString(" · ")
                listOf(text(item.code), text(item.name), text(batch), text(row.locationName), text(s(status)),
                    text(row.expiryDate ?: s(R.string.unknown)), number(row.balance.qtyMicro), text(item.baseUnit))
            })
    }

    private suspend fun ledger(type: ReportType, f: ReportFilter): Table {
        val types = when (type) {
            ReportType.RECEIPTS -> setOf(OpType.RECEIVE)
            ReportType.ISSUES -> setOf(OpType.ISSUE)
            ReportType.TRANSFERS -> setOf(OpType.TRANSFER)
            ReportType.RETURNS -> setOf(OpType.RETURN)
            ReportType.DAMAGES -> setOf(OpType.DAMAGE, OpType.DISPOSE)
            else -> OpType.entries.toSet()
        }
        val rows = mutableListOf<LedgerRow>()
        do {
            val part = db.stock().ledgerPart(
                rows.lastOrNull()?.movement?.seq ?: Long.MAX_VALUE, f.from.ifEmpty { "0000-01-01" }, f.to.ifEmpty { "9999-12-31" },
                f.itemId, f.category, f.batch, f.locationId, types, PART,
            )
            rows += part
        } while (part.size == PART)
        rows.reverse()
        val labels = OpType.entries.associateWith { s(opLabel(it)) }
        val yes = s(R.string.yes)
        fun side(name: String?, status: StockStatus?) = when (status) {
            StockStatus.QUARANTINE -> "$name (${s(R.string.status_quarantine)})"
            StockStatus.DAMAGED -> "$name (${s(R.string.status_damaged)})"
            else -> name.orEmpty()
        }
        return table(type, f,
            cols(R.string.col_date, R.string.col_type, R.string.col_code, R.string.col_item, R.string.col_batch,
                R.string.col_from, R.string.col_to, R.string.col_quantity, R.string.col_unit, R.string.col_party,
                R.string.col_reference, R.string.col_reason, R.string.reversed_tag, numeric = numbers),
            rows.map {
                listOf(text(it.localDate), text(labels.getValue(it.type)), text(it.itemCode), text(it.itemName),
                    text(listOfNotNull(it.batch.ifEmpty { null }, it.packetSerial).joinToString(" · ")),
                    text(side(it.fromName, it.movement.fromStatus)), text(side(it.toName, it.movement.toStatus)), number(it.movement.qtyMicro), text(it.baseUnit),
                    text(it.party), text(it.opReference), text(it.reason), text(if (it.reversed) yes else ""))
            })
    }

    private suspend fun counts(f: ReportFilter): Table {
        val rows = mutableListOf<List<Cell>>()
        for (session in db.counts().sessions().filter { it.state == CountState.POSTED }) {
            val date = java.time.Instant.ofEpochMilli(session.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            if ((f.from.isNotEmpty() && date < f.from) || (f.to.isNotEmpty() && date > f.to)) continue
            if (f.locationId.isNotEmpty() && session.locationId != f.locationId) continue
            val location = db.master().location(session.locationId)?.name.orEmpty()
            for (line in db.counts().lines(session.id)) {
                val counted = line.countedMicro ?: continue
                if (counted == line.expectedMicro) continue
                val receipt = db.stock().receipt(line.receiptId) ?: continue
                val item = db.items().get(receipt.itemId) ?: continue
                if ((f.itemId.isNotEmpty() && item.id != f.itemId) || (f.category.isNotEmpty() && item.category != f.category) ||
                    (f.batch.isNotEmpty() && receipt.batch != f.batch)) continue
                // Differences may be negative, so they are written as text with an explicit sign.
                val difference = counted - line.expectedMicro
                val signed = (if (difference < 0) "-" else "+") + com.stockregister.app.core.Qty.format(kotlin.math.abs(difference))
                rows += listOf(text(date), text(location), text(item.code), text(item.name), text(receipt.batch),
                    number(line.expectedMicro), number(counted), text(signed), text(item.baseUnit))
            }
        }
        return table(ReportType.COUNTS, f,
            cols(R.string.col_date, R.string.col_location, R.string.col_code, R.string.col_item, R.string.col_batch,
                R.string.col_expected, R.string.col_counted, R.string.col_difference, R.string.col_unit, numeric = numbers),
            rows)
    }

    private companion object {
        const val PART = 1_000
    }
}
