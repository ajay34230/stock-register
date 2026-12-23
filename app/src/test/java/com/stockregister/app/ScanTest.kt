package com.stockregister.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import com.stockregister.app.data.Label
import com.stockregister.app.data.LabelKind
import com.stockregister.app.data.OpType
import com.stockregister.app.port.Field
import com.stockregister.app.port.Importer
import com.stockregister.app.qr.*
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.stock.PostResult
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.scan.*
import com.stockregister.app.ui.stock.rowsFor
import com.stockregister.app.ui.theme.StockTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer

/** Texts nobody should be able to do harm with. [reference] belongs to a real label on this phone. */
private fun hostileTexts(reference: String): List<String> {
    val head = QrPayload.HEADER
    return listOf(
        "", "\n\n\n", "\u0000\u0001\u0007\u001B[2J", "x".repeat(7000), "ज्ञ".repeat(2000), "$head\nNomenclature: ${"y".repeat(5000)}",
        "https://example.com/pay?x=1", "intent:#Intent;action=android.intent.action.DIAL;end", "tel:123", "javascript:alert(1)",
        "WIFI:T:WPA;S:x;P:y;;", "$head\nNomenclature: https://example.com\nNote: file:///data/data",
        head, "$head\n", "$head\n:", "$head\nno colon", "$head\nNomenclature: a\nnomenclature: b", "$head\nNomenclature: a\\x",
        "STOCK QR v2\nNomenclature: a", "STOCK QR v999999999999999999999\nQuantity: 5",
        "$head\nNomenclature: \u202EeciR\u0000\u2066\nQuantity: 5\n\u202Eyek: v",
        "$head\nNomenclature: a\nQuantity: -5", "$head\nNomenclature: a\nQuantity: 1e99", "$head\nNomenclature: a\nQuantity: 999999999999999.999999",
        "$head\nNomenclature: a\nReference: not-a-uuid", "$head\nNomenclature: a\nReference: 00000000-0000-0000-0000-000000000000",
        "$head\nNomenclature: a\nItem ID: INV-999999\nReference: $reference", "$head\nNomenclature: a\nScope: Item\nReference: $reference",
        "$head\nNomenclature: a\nExpiry: 9999-99-99\nManufactured: 0000-01-01\nGenerated: never", "$head\nNomenclature: %_\\\\%\nBatch: ' OR 1=1 --",
        "$head\nNomenclature: a\nExpiry: 9999-12-31\nGenerated: +999999999-12-31T23:59:59-18:00\nReference: ${reference.uppercase()}",
        (listOf(head) + (1..70).map { "k$it: v" }).joinToString("\n"),
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScanTest {
    private val f = Fixture()
    @After fun close() = f.db.close()

    @Test fun batchConflictCanLeaveOutTheReceiptBeingEdited() = runBlocking {
        val item = f.item()
        f.receive(item, "5", "kg", batch = "B1", expiry = "2027-01-01")
        val receipt = f.db.stock().receipts(item).single().id
        assertTrue(f.master.batchConflict(item, "b1", null, "2027-02-01"))
        assertFalse(f.master.batchConflict(item, "B1", null, "2027-02-01", receipt))
        f.receive(item, "5", "kg", batch = "B1", expiry = "2027-01-01")
        assertTrue(f.master.batchConflict(item, "B1", null, "2027-02-01", receipt))
    }

    @Test fun importNotesBatchesWithOtherDatesButStillImports() = runBlocking {
        val item = f.item("Curd")
        f.receive(item, "5", "kg", batch = "OLD", expiry = "2027-01-01")
        val sheets = mapOf(
            Importer.ITEMS to listOf(listOf("Name", "Unit"), listOf("Milk", "L")),
            Importer.STOCK to listOf(
                listOf("Item name", "Quantity", "Unit", "Batch", "Expiry date"),
                listOf("Curd", "1", "kg", "old", "2027-02-01"),
                listOf("Curd", "1", "kg", "OLD", "2027-01-01"),
                listOf("Milk", "1", "L", "M1", "2027-01-01"),
                listOf("Milk", "2", "L", "M1", "2027-03-01"),
                listOf("Milk", "3", "L", "", "2027-04-01"),
            ),
        )
        val importer = Importer(f.db, f.master, f.stock, f.clock)
        val plan = importer.plan(sheets, Importer.autoMapping(sheets), "hash")
        assertEquals(1, Importer.autoMapping(sheets)[Field.S_QUANTITY])
        assertEquals(emptyList<Any>(), plan.errors)
        assertEquals(listOf(2, 3, 5), plan.batchNotes)
        assertTrue(importer.execute(plan))
        assertEquals(f.q("7"), f.total(item))
    }

    private fun label(kind: LabelKind, receipt: String? = null, location: String? = null, packet: String? = null, batch: String? = null) =
        Label(id = "l", kind = kind, itemId = "i", receiptId = receipt, locationId = location, packetId = packet, batch = batch, createdAt = 0)

    @Test fun matchedLabelsOpenFormsForExactlyTheirStock() {
        assertEquals("move/ISSUE/i", moveRoute(OpType.ISSUE, "i", label(LabelKind.ITEM)))
        assertEquals("move/ISSUE/i?scope=scan%3Areceipt%3Ar", moveRoute(OpType.ISSUE, "i", label(LabelKind.RECEIPT, receipt = "r")))
        assertEquals("move/TRANSFER/i?scope=scan%3Apacket%3Ap", moveRoute(OpType.TRANSFER, "i", label(LabelKind.PACKET, receipt = "r", packet = "p")))
        assertEquals("move/ISSUE/i?scope=scan%3Aplace%3Aw", moveRoute(OpType.ISSUE, "i", label(LabelKind.LOCATION, location = "w")))
        assertEquals("move/ISSUE/i?scope=scan%3Abatch%3AA%3A1%2F2%26x%3D%25", moveRoute(OpType.ISSUE, "i", label(LabelKind.BATCH, batch = "A:1/2&x=%")))
        val item = f.item()
        f.receive(item, "5", "kg", batch = "A:1"); f.receive(item, "7", "kg", batch = "A")
        assertEquals(listOf("A:1"), rowsFor("scan:batch:A:1", f.rows(item)).map { it.batch })
        assertTrue(rowsFor("scan:batch", f.rows(item)).isEmpty())
        assertTrue(rowsFor("scan:other:A", f.rows(item)).isEmpty())
    }

    @Test fun importedTextLosesHiddenCharactersButKeepsHindiJoiners() {
        assertEquals("Rice kg", importText("\u202ERi\u0000ce\n\u2066kg\u200F\u061C\uFEFF ", 120))
        assertEquals("क्\u200Dष र्\u200Cय", importText("क्\u200Dष र्\u200Cय", 120))
        assertEquals("ab", importText("ab\uD83D\uDE00", 3))
        assertEquals("", importText("\u202E\u0007", 120))
    }

    @Test fun receiveIsFilledOnlyWithBatchAndRealDates() {
        assertEquals("receive?item=i&batch=B%3A1&mfg=2026-01-01&expiry=2027-01-01", receiveRoute("i", mapOf(
            Key.BATCH to "B:1\u202E", Key.MANUFACTURED to "2026-01-01", Key.EXPIRY to "2027-01-01", Key.QUANTITY to "25", Key.SUPPLIER to "S")))
        assertEquals("receive?item=i", receiveRoute("i", mapOf(Key.BATCH to "b".repeat(301), Key.MANUFACTURED to "01/01/2026", Key.EXPIRY to "2027-02-30")))
    }

    // ---- Camera ----

    @Test fun guideFrameMapsToTheMiddleOfTheImage() {
        val image = Area(0, 0, 1280, 720)
        // Upright phone: the 1280 side is the height. 600 x 600 view, so the scale is 600 / 720.
        assertEquals(Area(460, 180, 360, 360), guideArea(image, 90, 600, 600, 200f))
        assertEquals(guideArea(image, 90, 600, 600, 200f), guideArea(image, 270, 600, 600, 200f))
        // Never more than the preview shows: 300 x 1200 view shows 320 x 1280 of the upright image.
        assertEquals(Area(480, 200, 320, 320), guideArea(image, 90, 300, 1200, 200f))
        assertEquals(Area(400, 200, 480, 320), guideArea(image, 90, 300, 1200, 300f))
        // Landscape, and an image already cut to the preview.
        assertEquals(Area(490, 210, 300, 300), guideArea(image, 0, 1280, 720, 200f))
        assertEquals(guideArea(image, 0, 1280, 720, 200f), guideArea(image, 180, 1280, 720, 200f))
        assertEquals(Area(490, 210, 300, 300), guideArea(Area(280, 0, 720, 720), 90, 720, 720, 200f))
        for (rotation in listOf(0, 90, 180, 270)) for ((w, h) in listOf(1 to 1, 2000 to 10, 10 to 2000, 361 to 480)) {
            val a = guideArea(Area(100, 40, 1000, 600), rotation, w, h, 480f)
            assertTrue("$rotation $w $h $a", a.width > 0 && a.height > 0 && a.left >= 100 && a.top >= 40 && a.left + a.width <= 1100 && a.top + a.height <= 640)
        }
    }

    /** Two codes in one picture, in a plane with padded rows: only the one inside the frame is read. */
    @Test fun onlyTheCodeInTheFrameIsRead() {
        val stride = 1344
        val plane = ByteArray(stride * 720) { -1 }
        fun draw(text: String, left: Int, top: Int, scale: Int) {
            val qr = QrCodec.encode(text)
            for (y in 0 until qr.size * scale) for (x in 0 until qr.size * scale) if (qr[x / scale, y / scale]) plane[(top + y) * stride + left + x] = 0
        }
        draw("OUTSIDE", 40, 40, 6); draw("INSIDE", 577, 297, 6)
        val area = guideArea(Area(0, 0, 1280, 720), 90, 600, 600, 200f)
        // The last row of a camera plane may end without padding.
        val crop = cropRows(ByteBuffer.wrap(plane, 0, stride * 719 + 1280).slice(), stride, area)
        assertEquals("INSIDE", QrCodec.decodeLuminance(crop, area.width, area.width, area.height))
        val corner = cropRows(ByteBuffer.wrap(plane), stride, Area(0, 0, 300, 300))
        assertEquals("OUTSIDE", QrCodec.decodeLuminance(corner, 300, 300, 300))
    }

    // ---- Untrusted text ----

    @Test fun hostileTextIsNeverLinkedToStock() = runBlocking {
        val item = f.item()
        val receipt = (f.receive(item, "5", "kg", batch = "B1") as PostResult.Posted).receiptId!!
        val labels = Labels(f.db, f.clock)
        val reference = labels.forTarget(LabelTarget.Receipt(item, receipt)).label.id
        val before = f.db.stock().allBalances()
        for (text in hostileTexts(reference)) {
            assertFalse(QrPayload.visible(text).any { it in '\u202A'..'\u202E' || (it.isISOControl() && it != '\n') })
            val valid = QrPayload.parse(text) as? QrPayload.Parsed.Valid ?: continue
            val match = labels.resolve(valid) as? Resolution.Match ?: continue
            // Only the true reference without any contradiction is linked, and then local values are shown.
            assertEquals(reference, valid[Key.REFERENCE]!!.lowercase())
            assertEquals("Basmati Rice", match.current.toMap()[Key.NAME])
        }
        assertEquals(before, f.db.stock().allBalances())
        assertEquals(1, f.db.items().all().size)
    }
}

/** The scan pages through the real navigation. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi", sdk = [34])
class ScanUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = Fixture()
    private lateinit var graph: AppGraph
    private lateinit var nav: NavHostController
    @After fun close() = f.db.close()

    private fun start() {
        graph = AppGraph(rule.activity, f.db, f.clock)
        rule.setContent { StockTheme(false) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
    }

    private fun scan(text: String) {
        graph.scanned.value = text
        rule.runOnUiThread { nav.navigate("result") }
        rule.waitUntilAtLeastOneExists(hasTestTag("banner"), 10_000)
        rule.waitForIdle()
    }

    private fun tap(tag: String) {
        rule.waitUntilAtLeastOneExists(hasTestTag(tag), 10_000)
        rule.onNodeWithTag(tag).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun printed(fixture: Fixture, target: LabelTarget) = runBlocking {
        (QrPayload.encode(Labels(fixture.db, fixture.clock).forTarget(target).fields) as QrPayload.Encoded.Ok).text
    }

    @Test fun issueAndTransferTakeOnlyTheScannedBatch() {
        val batch = "A:1/50% +&#?ख"
        val item = f.item()
        val rack = f.location("Rack 1")
        f.receive(item, "5", "kg", rack, batch = batch); f.receive(item, "7", "kg", rack, batch = "A")
        start()
        for (tag in listOf("scan_issue", "scan_transfer")) {
            scan(printed(f, LabelTarget.Batch(item, batch)))
            tap(tag)
            rule.waitUntilAtLeastOneExists(hasText("Available: 5 kg"), 10_000)
            rule.onNodeWithText("Scanned label only").assertExists()
        }
        scan(printed(f, LabelTarget.Item(item)))
        tap("scan_issue")
        rule.waitUntilAtLeastOneExists(hasText("Available: 12 kg"), 10_000)
    }

    @Test fun printingTimeAndLastEntryAreShown() {
        val item = f.item(); f.receive(item, "5", "kg", batch = "B1")
        start()
        val text = printed(f, LabelTarget.Batch(item, "B1"))
        scan(text)
        rule.waitUntilAtLeastOneExists(hasText("Last stock entry"), 10_000)
        rule.onNodeWithText("Label made").assertExists()
        rule.onNodeWithText("Generated").assertDoesNotExist()
        rule.onNodeWithTag("show_printed").performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithText("Generated").assertExists()
        assertEquals("soon", printedTime("soon"))
        val here = java.time.LocalDateTime.of(2026, 12, 22, 10, 5).atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime()
        assertEquals("2026-12-22 10:05", printedTime(here.toString()))
    }

    @Test fun anotherPhonesLabelFillsReceiveWithoutItsQuantity() {
        val other = Fixture()
        val theirs = other.item(); other.receive(theirs, "25", "kg", batch = "BR:7", expiry = "2027-05-01")
        val text = printed(other, LabelTarget.Batch(theirs, "BR:7"))
        other.db.close()
        val mine = f.item("Basmati Rice")
        start()
        scan(text)
        rule.waitUntilAtLeastOneExists(hasText("Printed quantity"), 10_000)
        shot("18-similar")
        tap("receive_INV-000001")
        rule.waitUntilAtLeastOneExists(hasTestTag("quantity"), 10_000)
        rule.onNodeWithTag("quantity").assert(SemanticsMatcher("empty") { it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty() })
        rule.onNodeWithText("BR:7").assertExists()
        rule.onNodeWithText("2027-05-01").assertExists()
        assertEquals(0L, f.total(mine))
    }

    @Test fun hostileTextOnlyShowsAPage() {
        val item = f.item()
        val receipt = (f.receive(item, "5", "kg", batch = "B1") as PostResult.Posted).receiptId!!
        val reference = runBlocking { Labels(f.db, f.clock).forTarget(LabelTarget.Receipt(item, receipt)).label.id }
        start()
        for (text in hostileTexts(reference)) {
            scan(text)
            assertNull(text.take(60), shadowOf(rule.activity).nextStartedActivity)
            rule.runOnUiThread { nav.popBackStack() }
            rule.waitForIdle()
        }
        assertEquals(f.q("5"), f.total(item))
        runBlocking {
            assertEquals(1, f.db.items().all().size)
            assertEquals(1, f.db.stock().movementCount(item))
        }
    }

    private fun small(name: String) {
        val item = f.item("Basmati Rice Premium"); f.receive(item, "25", "kg", batch = "LOT-1")
        start()
        val text = printed(f, LabelTarget.Batch(item, "LOT-1"))
        f.issue(item, "5", "kg")
        scan(text)
        rule.waitUntilAtLeastOneExists(hasTestTag("scan_issue"), 10_000)
        rule.onNodeWithTag("scan_transfer").performScrollTo()
        shot("$name-result")
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun resultOnASmallHindiPhone() = small("small-hindi")

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun resultWithLargeText() {
        RuntimeEnvironment.setFontScale(1.8f)
        small("large-text")
    }

    private fun buttons(name: String) {
        rule.setContent { StockTheme(false) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.testTag("bar")) { ScanButtons(false, {}, {}, {}) } } }
        shot(name)
        // Lines end only between words, and no line is wider than its button.
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .assertCountEquals(3).fetchSemanticsNodes().forEach { node ->
                val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(result)
                val layout = result.single()
                val words = layout.layoutInput.text.text
                for (line in 0 until layout.lineCount) {
                    val end = layout.getLineEnd(line)
                    assertTrue(words, end == words.length || words[end - 1] == ' ')
                    assertTrue(words, layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1)
                }
            }
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun scanButtonsOnASmallHindiPhone() = buttons("small-hindi-scan-buttons")

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun scanButtonsWithLargeText() {
        RuntimeEnvironment.setFontScale(1.8f)
        buttons("large-text-scan-buttons")
    }
}
