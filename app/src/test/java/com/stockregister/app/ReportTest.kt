package com.stockregister.app

import com.stockregister.app.report.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ReportTest {
    private val f = Fixture()
    private val reports = Reports(f.db, f.context)
    @After fun close() = f.db.close()

    private fun build(type: ReportType, filter: ReportFilter = ReportFilter()) =
        runBlocking { reports.build(type, filter, "2026-12-22", "2027-01-21") }

    /** Writes files that tools/report_check.py opens with openpyxl and PyMuPDF. */
    @Test fun everyReportBuildsAndExports() {
        val rice = f.item("=HYPERLINK(\"x\")", "kg", min = "100"); f.receive(rice, "0.125", "kg", batch = "007", expiry = "2027-01-01")
        val oil = f.item("सरसों का तेल", "L"); f.receive(oil, "12.5", "L"); f.issue(oil, "2", "L")
        val dir = File("build/reports-out").apply { mkdirs() }
        ReportType.entries.forEach { type ->
            val table = build(type)
            table.rows.forEach { assertEquals(type.name, table.columns.size, it.size) }
        }
        val stock = build(ReportType.STOCK)
        assertEquals(2, stock.rows.size)
        assertEquals(1, build(ReportType.ISSUES).rows.size)
        assertEquals(1, build(ReportType.EXPIRY).rows.size)
        assertEquals(0, build(ReportType.ISSUES, ReportFilter(to = "2026-12-01")).rows.size)
        File(dir, "stock.xlsx").outputStream().use { com.stockregister.app.ui.reports.writeXlsx(it, build(ReportType.BALANCES)) }
        val many = build(ReportType.LEDGER).let { it.copy(rows = List(120) { i -> it.rows[i % it.rows.size] }) }
        File(dir, "ledger.pdf").outputStream().use { PdfTable.write(it, many) }
    }

    /** Text that needs several pages is continued, never shortened. */
    @Test fun longTextInAPdfReportIsContinuedOnFurtherPages() {
        fun pages(words: Int): Int {
            val row = listOf<Cell>(Cell.Text("Rice"), Cell.Text(List(words) { "word$it" }.joinToString(" ")))
            val out = java.io.ByteArrayOutputStream()
            PdfTable.write(out, Table("T", listOf("x"), listOf(Column("Item"), Column("Reason")), listOf(row)))
            return Regex("/Type /Page[^s]").findAll(out.toString("ISO-8859-1")).count()
        }
        assertEquals(1, pages(200))
        assertTrue(pages(6000) >= 3)
    }
}
