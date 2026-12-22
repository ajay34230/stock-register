package com.stockregister.app

import androidx.room.withTransaction
import com.stockregister.app.data.*
import com.stockregister.app.print.*
import com.stockregister.app.report.*
import com.stockregister.app.stock.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 10,000 items and 50,000 movements. Times are from this computer, not a phone; the limits only catch gross slowdowns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BenchmarkTest {
    private val f = Fixture()
    private val out = StringBuilder("10,000 items, 50,000 movements, JVM (not a phone)\n")

    private fun <T> timed(name: String, limitMs: Long, work: suspend () -> T): T = runBlocking {
        val start = System.nanoTime()
        val result = work()
        val ms = (System.nanoTime() - start) / 1_000_000
        out.append("$name: $ms ms\n")
        assertTrue("$name took $ms ms", ms < limitMs)
        result
    }

    @Test fun largeRegisterStaysUsable() {
        val db = AppDatabase.build(f.context, "bench.db")
        val today = "2026-12-22"
        val soon = "2027-01-21"
        runBlocking {
            db.withTransaction {
                for (i in 0 until 10_000) {
                    val item = "item-$i"
                    db.items().insert(Item(item, "INV-%06d".format(i), "Item $i", "Category ${i % 20}", "kg", 3, f.q("20"), createdAt = 1, updatedAt = 1))
                    db.stock().insertReceipt(Receipt("r-$i", item, "2026-12-01", batch = "B$i", expiryDate = if (i % 3 == 0) "2027-01-%02d".format(1 + i % 28) else null,
                        enteredMicro = f.q("100"), enteredUnit = "kg", factorMicro = f.q("1"), baseMicro = f.q("100"), createdAt = 1, updatedAt = 1))
                    for (n in 0 until 5) {
                        val receive = n == 0
                        db.stock().insertOp(StockOp("o-$i-$n", if (receive) OpType.RECEIVE else OpType.ISSUE, 1, "2026-12-%02d".format(1 + n * 4)))
                        db.stock().insertMovement(Movement(id = "m-$i-$n", opId = "o-$i-$n", itemId = item, receiptId = "r-$i",
                            qtyMicro = f.q(if (receive) "100" else "5"), enteredMicro = f.q(if (receive) "100" else "5"), enteredUnit = "kg", factorMicro = f.q("1"),
                            fromLocationId = UNASSIGNED_LOCATION_ID.takeIf { !receive }, fromStatus = StockStatus.AVAILABLE.takeIf { !receive },
                            toLocationId = UNASSIGNED_LOCATION_ID.takeIf { receive }, toStatus = StockStatus.AVAILABLE.takeIf { receive }))
                    }
                    db.stock().putBalance(Balance("r-$i", UNASSIGNED_LOCATION_ID, "", StockStatus.AVAILABLE, item, f.q("80")))
                }
            }
        }
        val all = timed("Home totals", 5_000) { db.items().list(today, soon, "", "", "ALL", "NAME") }
        assertEquals(10_000, all.size)
        assertEquals(1, timed("Search by batch", 5_000) { db.items().list(today, soon, "B9999", "", "ALL", "NAME") }.size)
        timed("Expiring filter", 5_000) { db.items().list(today, soon, "", "", "EXPIRING", "EXPIRY") }
        val stock = StockService(db, f.clock)
        timed("One receipt", 2_000) { stock.receive(f.id(), ReceiveRequest("item-5", f.q("1"), "kg", UNASSIGNED_LOCATION_ID, today)) }
        assertEquals(0, timed("Ledger check", 10_000) { Reconciler.mismatches(db) })
        val reports = Reports(db, f.context)
        timed("Stock report for one location", 5_000) {
            reports.build(ReportType.STOCK, ReportFilter(locationId = UNASSIGNED_LOCATION_ID), today, soon)
        }
        val table = timed("Movement report", 10_000) { reports.build(ReportType.LEDGER, ReportFilter(), today, soon) }
        assertEquals(50_001, table.rows.size)
        val xlsx = File(f.context.cacheDir, "bench.xlsx")
        timed("Movement report to XLSX", 20_000) { xlsx.outputStream().use { com.stockregister.app.ui.reports.writeXlsx(it, table) } }
        db.close()
        File("build/benchmark.txt").writeText(out.toString())
    }
}
