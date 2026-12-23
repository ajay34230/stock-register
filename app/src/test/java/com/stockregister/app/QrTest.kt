package com.stockregister.app

import android.graphics.Bitmap
import com.stockregister.app.data.OpType
import com.stockregister.app.print.*
import com.stockregister.app.qr.*
import com.stockregister.app.qr.QrPayload.Encoded
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.qr.QrPayload.Parsed
import com.stockregister.app.stock.*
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
class QrTest {
    private val f = Fixture()
    private val labels = Labels(f.db, f.clock)
    private val renderer = LabelRenderer(f.context)
    @After fun close() = f.db.close()

    private val example = """STOCK QR v1
Nomenclature: Basmati Rice
Quantity: 25
Unit: kg
Received: 2026-12-22
Expiry: 2027-12-22
Batch: BR-2026-05
Location: Store 01 / Rack A-05
Item ID: INV-000125
Scope: Receipt
Reference: 8527291e-6348-49c6-9054-0bb94ccdb577
Generated: 2026-12-22T10:30:00+05:30"""

    private fun valid(text: String) = QrPayload.parse(text) as Parsed.Valid
    private fun text(vararg fields: Pair<String, String>) = (QrPayload.encode(fields.toList()) as Encoded.Ok).text

    @Test fun exampleFromSpecRoundTripsExactly() {
        val parsed = valid(example)
        assertEquals("25", parsed[Key.QUANTITY])
        assertEquals(example, (QrPayload.encode(parsed.fields.reversed()) as Encoded.Ok).text)
    }

    @Test fun escapingHindiColonsAndUnknownFields() {
        val encoded = text(Key.NAME to "चावल: बासमती", "Path" to "a\\nb", "Notes" to "one\r\ntwo")
        val parsed = valid(encoded.replace("\n", "\r\n"))
        assertEquals("चावल: बासमती", parsed[Key.NAME])
        assertEquals("a\\nb", parsed["Path"])
        assertEquals("one\ntwo", parsed["Notes"])
        assertEquals("kept", valid("STOCK QR v1\nSomething new: kept")["Something new"])
    }

    @Test fun badInputIsClassifiedAndNeverThrows() {
        assertTrue(QrPayload.parse("STOCK QR v1\nUnit: kg\nunit: g") is Parsed.Malformed)
        assertTrue(QrPayload.parse("STOCK QR v1\nno colon here") is Parsed.Malformed)
        assertTrue(QrPayload.parse("STOCK QR v1\nName: bad\\q") is Parsed.Malformed)
        assertTrue(QrPayload.parse("STOCK QR v1\nReference: 123") is Parsed.Malformed)
        assertTrue(QrPayload.parse("STOCK QR v1\nQuantity: lots") is Parsed.Malformed)
        assertTrue(QrPayload.parse("STOCK QR v2\nUnit: kg") is Parsed.UnsupportedVersion)
        assertTrue(QrPayload.parse("https://example.com") is Parsed.PlainText)
        assertTrue(QrPayload.parse("") is Parsed.PlainText)
        assertTrue(QrPayload.parse("x".repeat(5000)) is Parsed.PlainText)
        val random = java.util.Random(7)
        repeat(300) { QrPayload.parse(String(CharArray(random.nextInt(200)) { random.nextInt(0xFFFF).toChar() })) }
        assertEquals("a\\u202Eb", QrPayload.visible("a\u202Eb"))
    }

    @Test fun limitsReportLongFieldsWithoutTruncating() {
        val long = QrPayload.encode(listOf(Key.NAME to "x".repeat(301))) as Encoded.TooLong
        assertEquals(Key.NAME, long.longest.first())
        assertTrue(QrPayload.encode((1..5).map { "F$it" to "क".repeat(100) }) is Encoded.TooLong)
        assertTrue(QrPayload.encode(listOf("unit" to "x")) is Encoded.BadKey)
        assertTrue(QrPayload.encode(listOf("a:b" to "x")) is Encoded.BadKey)
    }

    private fun spec(payload: String, w: Float = 70f, h: Float = 40f) =
        LabelSpec(w, h, "Basmati Rice / बासमती चावल", listOf(PrintLine("Quantity", "25 kg")), payload)

    private fun save(bitmap: Bitmap, name: String, payload: String) {
        val dir = File("build/qr").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(dir, "$name.txt").writeText(payload)
    }

    /** Renders labels and decodes the pixels again. The files are also checked by independent decoders. */
    @Test fun renderedLabelsDecodeAndLeaveAQuietZone() {
        val hindi = text(Key.NAME to "सरसों का तेल", Key.QUANTITY to "12.5", Key.UNIT to "L", "विवरण" to "पहला\nदूसरा")
        for ((name, payload, label) in listOf(
            Triple("example", example, spec(example)), Triple("hindi", hindi, spec(hindi)), Triple("tall", example, spec(example, 50f, 60f)),
        )) {
            val (bitmap, report) = renderer.bitmap(label)
            save(bitmap, name, payload)
            assertEquals(name, payload, QrCodec.decode(bitmap))
            assertEquals(name, Density.OK, report.density)
        }
        val (_, tiny) = renderer.bitmap(spec(example, 20f, 15f))
        assertEquals(Density.TOO_DENSE, tiny.density)
        assertTrue(tiny.clipped)
    }

    @Test fun sheetLayoutPaginatesAndKeepsTheLastLabelInside() {
        val label = spec(example, 63.5f, 38.1f)
        val sheet = SheetSpec(marginMm = 7f, gapMm = 2.5f, copies = 50, startPosition = 2)
        val places = SheetLayout.place(label, sheet)
        assertEquals(3, SheetLayout.columns(label, sheet))
        assertEquals(7, SheetLayout.rows(label, sheet))
        assertEquals(3, SheetLayout.pages(places))
        assertTrue(places.all { it.xMm + label.widthMm <= 210f && it.yMm + label.heightMm <= 297f })
        assertTrue(SheetLayout.place(spec(example, 250f, 40f), sheet).isEmpty())
        assertEquals(4, SheetLayout.pages(SheetLayout.place(label, SheetSpec(page = null, copies = 4))))
    }

    /** A4 sheets and a thermal roll, checked page by page by tools/decode_check.py. */
    @Test fun pdfSheetsHoldEveryCopy() {
        val dir = File("build/qr").apply { mkdirs() }
        for ((name, sheet) in listOf("a4" to SheetSpec(marginMm = 7f, gapMm = 2.5f, copies = 25, startPosition = 2), "roll" to SheetSpec(page = null, copies = 3),
            "a3-landscape" to SheetSpec(page = 420f to 297f, marginMm = 7f, gapMm = 2.5f, copies = 42),
            "a5" to SheetSpec(page = 148f to 210f, marginMm = 7f, gapMm = 2.5f, copies = 12), "custom" to SheetSpec(page = 100f to 150f, marginMm = 5f, copies = 5))) {
            val file = File(dir, "$name.pdf")
            file.outputStream().use { Output.writePdf(renderer, listOf(spec(example, 63.5f, 38.1f)), sheet, it) }
            File(dir, "$name.txt").writeText("${sheet.copies}\n=====\n$example")
            val tail = file.readBytes().takeLast(8).toByteArray().decodeToString()
            assertTrue(tail, tail.contains("%%EOF"))
        }
    }

    @Test fun printerCommandsCarryTheRaster() {
        val raster = Raster(9, 1, BooleanArray(9) { it == 0 || it == 8 })
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x80.toByte()), raster.packed(false))
        assertArrayEquals(byteArrayOf(0x7F, 0x7F), raster.packed(true))
        assertTrue(String(PrinterCommands.tspl(raster, 50f, 30f, 2), Charsets.ISO_8859_1).contains("BITMAP 0,0,2,1,0,"))
        assertEquals(0x1D.toByte(), PrinterCommands.escPos(raster, 1)[2])
    }

    @Test fun scenarioD_printedValueStaysAndCurrentDiffers() = runBlocking {
        val item = f.item()
        val receipt = (f.receive(item, "25", "kg", batch = "B1", expiry = "2027-12-22") as PostResult.Posted).receiptId!!
        val target = LabelTarget.Receipt(item, receipt)
        val data = labels.forTarget(target)
        val printed = valid((QrPayload.encode(data.fields) as Encoded.Ok).text)
        assertEquals(data.label.id, labels.forTarget(target).label.id)
        f.issue(item, "5", "kg")
        val match = labels.resolve(printed) as Resolution.Match
        val quantity = match.comparison.single { it.key == Key.QUANTITY }
        assertEquals("25", quantity.printed); assertEquals("20", quantity.current); assertTrue(quantity.changed)
        assertEquals(f.q("20"), f.total(item))

        // Another device knows nothing about the reference.
        val other = Fixture()
        assertEquals(Resolution.Unknown, Labels(other.db, other.clock).resolve(printed))
        other.db.close()
    }

    @Test fun spoofedReferenceIsNotLinked() = runBlocking {
        val item = f.item()
        val receipt = (f.receive(item, "5", "kg", batch = "B1") as PostResult.Posted).receiptId!!
        val fields = labels.forTarget(LabelTarget.Receipt(item, receipt)).fields.toMap()
        suspend fun resolveWith(key: String, value: String) =
            labels.resolve(valid((QrPayload.encode((fields + (key to value)).toList()) as Encoded.Ok).text))
        assertEquals(Resolution.Mismatch, resolveWith(Key.ITEM_ID, "INV-999999"))
        assertEquals(Resolution.Mismatch, resolveWith(Key.SCOPE, "Item"))
        assertEquals(Resolution.Mismatch, resolveWith(Key.BATCH, "OTHER"))
        // A batch corrected after printing still matches, because the audit log remembers the old value.
        f.master.editReceipt(receipt, "", "", "B2", null, null)
        assertTrue(resolveWith(Key.BATCH, "B1") is Resolution.Match)
    }

    @Test fun aCorrectedBatchIsFollowedByFormsAndCounts() = runBlocking {
        val item = f.item()
        val receipt = (f.receive(item, "5", "kg", batch = "A") as PostResult.Posted).receiptId!!
        val printed = labels.forTarget(LabelTarget.Batch(item, "A")).fields
        f.master.editReceipt(receipt, "", "", "B", null, null)
        val match = labels.resolve(valid((QrPayload.encode(printed) as Encoded.Ok).text)) as Resolution.Match
        assertEquals("B", match.label.batch)
        val counts = com.stockregister.app.stock.CountService(f.db, f.stock, f.clock)
        val session = counts.start(com.stockregister.app.data.UNASSIGNED_LOCATION_ID)
        assertEquals(com.stockregister.app.stock.CountService.Scan.EnterQuantity(setOf(receipt)), counts.scan(session, match.label))
    }

    @Test fun anotherUnicodeSpellingIsNotAMismatch() = runBlocking {
        val item = f.item("\u0958\u0932\u092E")
        f.receive(item, "5", "kg", batch = "e\u0301")
        val printed = labels.forTarget(LabelTarget.Batch(item, "e\u0301")).fields
        val match = labels.resolve(valid((QrPayload.encode(printed) as Encoded.Ok).text)) as Resolution.Match
        assertTrue(match.comparison.none { it.changed })
    }
}
