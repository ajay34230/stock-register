package com.stockregister.app

import android.print.PrintAttributes.MediaSize
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.stockregister.app.data.ItemDraft
import com.stockregister.app.data.MasterResult
import com.stockregister.app.data.Setting
import com.stockregister.app.print.*
import com.stockregister.app.qr.*
import com.stockregister.app.qr.QrPayload.Encoded
import com.stockregister.app.qr.QrPayload.Key
import com.stockregister.app.qr.QrPayload.Parsed
import com.stockregister.app.stock.PostResult
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.qr.*
import com.stockregister.app.ui.theme.StockTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi", sdk = [34])
class LabelTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = Fixture()
    private val graph = AppGraph(f.context, f.db, f.clock)
    @After fun close() = f.db.close()

    private val id = "8527291e-6348-49c6-9054-0bb94ccdb577"
    private fun manual(name: String = "Rice", quantity: String = "25") = LabelDraft.from(
        listOf(Key.NAME to name, Key.QUANTITY to quantity, Key.UNIT to "kg", Key.SCOPE to "Snapshot", Key.REFERENCE to id, Key.GENERATED to "2026-12-22T10:30:00+05:30"),
    )
    private fun LabelDraft.spec() = spec(null) { it }

    @Test fun quantityMustBeANumber() {
        assertFalse(manual(quantity = "25 kg").quantityValid)
        assertNull(manual(quantity = "25 kg").spec())
        assertNull(manual(name = " ").spec())
        assertTrue(manual(quantity = "").quantityValid)
        assertTrue(manual(quantity = "२५.५०").payloadText()!!.contains("\nQuantity: 25.5\n"))
        assertTrue(QrPayload.parse(manual().spec()!!.payload) is Parsed.Valid)
    }

    @Test fun oldTemplatesOpen() {
        val old = """{"title":"T","w":"50","h":"30","roll":true,"copies":"2","fields":[{"k":"Nomenclature","v":"Oil","p":true,"q":true}]}"""
        val draft = LabelDraft.fromTemplate(old, manual())
        assertEquals(Paper.ROLL, draft.paper)
        assertEquals(listOf("T", "50", "30", "2"), listOf(draft.title, draft.widthMm, draft.heightMm, draft.copies))
        assertEquals("Oil", draft[Key.NAME])
        assertEquals(id, draft.reference)
        assertNotNull(draft.spec())
        assertEquals(Paper.A4, LabelDraft.fromJson(old.replace("true,\"copies", "false,\"copies")).paper)
        assertEquals(LabelDraft(), LabelDraft.fromJson("not json"))
        val now = manual().copy(paper = Paper.A5, landscape = true)
        assertEquals(now, LabelDraft.fromJson(now.toJson()))
    }

    @Test fun millimetresTakeACommaAndWrongValuesAreReported() {
        assertEquals(63.5f, parseMm(" 63,5 "))
        assertEquals(12.5f, parseMm("१२.५"))
        listOf("", "-1", "1e3", "NaN", "5f", "1,2,3").forEach { assertNull(it, parseMm(it)) }
        val draft = manual().copy(widthMm = "63,5", heightMm = "38,1", gapMm = "2,5")
        assertEquals(21, draft.perPage)
        assertEquals(2.5f, draft.sheet()!!.gapMm)
        assertEquals(20, draft.copy(start = "21").sheet()!!.startPosition)
        assertFalse(draft.copy(start = "22").startValid)
        assertNull(draft.copy(start = "22").sheet())
        listOf(draft.copy(copies = "0"), draft.copy(copies = "1,000"), draft.copy(copies = "501"), draft.copy(marginMm = "x"), draft.copy(gapMm = "31"))
            .forEach { assertNull(it.toString(), it.sheet()) }
        // Margins and start position mean nothing on a roll.
        assertEquals(0, draft.copy(paper = Paper.ROLL, marginMm = "x", start = "9").sheet()!!.startPosition)
    }

    @Test fun labelsMayBeAsLargeAsThePaper() {
        val a3 = manual().copy(paper = Paper.A3, widthMm = "280", heightMm = "400")
        assertEquals(1, a3.perPage)
        assertNull(a3.copy(paper = Paper.A4).sheet())
        assertEquals(196f to 283f, a3.copy(paper = Paper.A4).usable)
        val a0 = a3.copy(paper = Paper.CUSTOM, pageWidthMm = "841", pageHeightMm = "1189")
        assertTrue(a0.paperValid)
        assertFalse(a0.copy(pageHeightMm = "1190").paperValid)
        // One full page is allowed even when it holds more than 500 labels.
        val tiny = a0.copy(widthMm = "15", heightMm = "15")
        assertTrue(tiny.perPage > LabelDraft.MAX_COPIES)
        assertEquals(tiny.perPage, tiny.copy(copies = tiny.perPage.toString()).sheet()!!.copies)
        val spec = a3.spec()!!
        val (bitmap, _) = graph.renderer.bitmap(spec, maxPixels = LabelRenderer.PREVIEW_PIXELS)
        assertTrue(bitmap.width * bitmap.height <= LabelRenderer.PREVIEW_PIXELS)
        assertEquals(spec.payload, QrCodec.decode(bitmap))
    }

    /** With the usual mask about one Reference in thirty made a code that could not be read; 21, 28 and 63 did here. */
    @Test fun everyReferenceGivesAReadableCode() {
        repeat(100) { n ->
            val reference = java.util.UUID(n * 7919L * -7046029254386353131L, n * 104729L * -7046029254386353131L).toString()
            val draft = LabelDraft.from(listOf(Key.NAME to "Basmati Rice", Key.QUANTITY to "$n", Key.UNIT to "kg", Key.RECEIVED to "2026-12-22",
                Key.SCOPE to "Snapshot", Key.REFERENCE to reference, Key.GENERATED to "1970-01-01T00:00:01Z"))
            assertEquals("$n", draft.payloadText(), QrCodec.decode(graph.renderer.bitmap(draft.spec()!!).first))
        }
    }

    @Test fun pageCountMatchesThePlacedLabels() {
        val spec = manual().spec()!!
        for (sheet in listOf(SheetSpec(page = null), SheetSpec(startPosition = 3), SheetSpec(page = 50f to 50f))) for (count in listOf(1, 9, 10, 40)) {
            assertEquals(SheetLayout.pages(SheetLayout.place(spec, sheet, count)), SheetLayout.pages(spec, sheet, count))
        }
    }

    @Test fun addedFieldsAndChoicesReachEveryBulkLabel() {
        val a = LabelDraft.from(listOf(Key.NAME to "A", Key.SCOPE to "Item"), listOf("Colour" to "Red"))
        val b = LabelDraft.from(listOf(Key.NAME to "B", Key.BATCH to "B1", Key.SCOPE to "Item"), listOf("colour" to "Blue", "Grade" to "2"))
        val lead = LabelDraft.lead(listOf(a, b))!!
        assertEquals(listOf(Key.NAME, Key.BATCH, "Colour", "Grade", Key.SCOPE), lead.fields.map { it.key })
        assertFalse(lead.payloadText()!!.contains("Red"))
        val edited = lead.copy(widthMm = "50", fields = lead.fields.map { if (it.key == "Colour") it.copy(inQr = true) else it } + DraftField("Checked by", "Store", true, true, added = true))
        val other = edited.appliedTo(b)
        assertEquals("50", other.widthMm)
        assertEquals("B", other.title)
        assertEquals("STOCK QR v1\nNomenclature: B\nBatch: B1\ncolour: Blue\nChecked by: Store\nScope: Item", other.payloadText())
    }

    @Test fun customFieldsAreOfferedUnticked() {
        val draft = LabelDraft.from(listOf(Key.NAME to "A", Key.SCOPE to "Item"), listOf("Colour" to "Red", "colour" to "Blue", "Batch" to "x"))
        assertEquals(DraftField("Colour", "Red", print = false, inQr = false), draft.fields.single { it.key !in QrPayload.fixedKeys })
        assertFalse(draft.fields.single { it.key == Key.SCOPE }.print)
    }

    @Test fun changedLabelGetsANewReferenceAndAReprintKeepsIt() {
        val draft = manual()
        val printed = draft.payloadText()
        fun check(d: LabelDraft) = d.freshIfChanged(printed, { "new" }, { "later" })
        assertEquals(id, check(draft.copy(fontPt = 12, copies = "4")).reference)
        val changed = check(manual(quantity = "26"))
        assertEquals("new", changed.reference); assertEquals("later", changed[Key.GENERATED])
        assertEquals(id, manual(quantity = "26").freshIfChanged(null, { "new" }, { "later" }).reference)
    }

    @Test fun invisibleCharactersAreShownButHindiJoinersStay() {
        assertEquals("a\\u061C\\u200B\\u2060\\uFEFFb", QrPayload.visible("a\u061C\u200B\u2060\uFEFFb"))
        assertEquals("क्\u200Dष\u200C", QrPayload.visible("क्\u200Dष\u200C"))
    }

    @Test fun everyShareJobHasItsOwnFileAndOldOnesGo() {
        val first = Output.shareFile(f.context, "labels.pdf").apply { writeText("1") }
        val second = Output.shareFile(f.context, "labels.pdf").apply { writeText("2") }
        assertNotEquals(first, second)
        assertEquals("1", first.readText())
        first.parentFile!!.setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000L)
        Output.shareFile(f.context, "labels.pdf")
        assertFalse(first.exists()); assertTrue(second.exists())
    }

    @Test fun printerPaperMustMatchThePage() {
        assertTrue(Output.samePaper(MediaSize.ISO_A4, 210f to 297f))
        assertTrue(Output.samePaper(MediaSize.ISO_A4.asLandscape(), 210f to 297f))
        assertTrue(Output.samePaper(MediaSize.NA_LETTER, 279.4f to 215.9f))
        assertFalse(Output.samePaper(MediaSize.NA_LETTER, 210f to 297f))
        assertFalse(Output.samePaper(MediaSize.ISO_A4, 48f to 60f))
        val data = ByteArray(200_000) { it.toByte() }
        val out = ByteArrayOutputStream()
        assertTrue(Output.copy(data.inputStream(), out) { false })
        assertArrayEquals(data, out.toByteArray())
        var calls = 0
        assertFalse(Output.copy(data.inputStream(), ByteArrayOutputStream()) { ++calls > 2 })
    }

    @Test fun bluetoothSendsOnlyReadableDots() {
        val item = f.item(); val receipt = (f.receive(item, "25", "kg", batch = "BR-2026-05", expiry = "2027-12-22") as PostResult.Posted).receiptId!!
        val draft = LabelDraft.from(runBlocking { graph.labels.forTarget(LabelTarget.Receipt(item, receipt)).fields })
        // Both roll presets must work with a complete receipt label.
        for ((w, h) in listOf("48" to "60", "72" to "50")) {
            assertNotNull("$w x $h", BluetoothPrinter.checkedRaster(graph.renderer, draft.copy(widthMm = w, heightMm = h).spec()!!))
        }
        assertNull(BluetoothPrinter.checkedRaster(graph.renderer, draft.copy(widthMm = "20", heightMm = "15").spec()!!))
        assertNull(BluetoothPrinter.checkedRaster(graph.renderer, draft.copy(widthMm = "300", heightMm = "50").spec()!!))
    }

    @Test fun batchLabelFollowsACorrectedBatch() = runBlocking {
        val item = f.item()
        val receipt = (f.receive(item, "25", "kg", batch = "B1") as PostResult.Posted).receiptId!!
        f.receive(item, "7", "kg", batch = "OTHER")
        val target = LabelTarget.Batch(item, "B1")
        val before = graph.labels.forTarget(target)
        val printed = QrPayload.parse((QrPayload.encode(before.fields) as Encoded.Ok).text) as Parsed.Valid
        f.master.editReceipt(receipt, "", "", "B2", null, null)
        f.master.editReceipt(receipt, "", "", "B3", null, null)
        val match = graph.labels.resolve(printed) as Resolution.Match
        assertEquals("B3", match.current.toMap()[Key.BATCH])
        assertEquals("25", match.current.toMap()[Key.QUANTITY])
        assertEquals(receipt, match.rows.single().balance.receiptId)
        val again = graph.labels.forTarget(target)
        assertEquals(before.label.id, again.label.id)
        val reprinted = QrPayload.parse((QrPayload.encode(again.fields) as Encoded.Ok).text) as Parsed.Valid
        assertTrue(graph.labels.resolve(reprinted) is Resolution.Match)
    }

    private fun open(route: String): androidx.navigation.NavHostController {
        lateinit var nav: androidx.navigation.NavHostController
        rule.setContent { StockTheme(false) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
        rule.runOnUiThread { nav.navigate(route) }
        return nav
    }

    private fun await(matcher: SemanticsMatcher) = rule.waitUntil(20_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    /** For conditions outside the screen: work on the main thread only goes on while the rule waits for idle. */
    private fun until(done: () -> Boolean) = rule.waitUntil(20_000) { rule.waitForIdle(); done() }
    private fun node(tag: String) = rule.onNodeWithTag(tag).performScrollTo()

    @Test fun wrongQuantityBlocksOutputAndLeavingAsksFirst() {
        open(editorRoute("MANUAL"))
        await(hasTestTag("field_Nomenclature"))
        node("field_Nomenclature").performTextInput("Rice")
        await(hasTestTag("print") and isEnabled())
        node("field_Quantity").performTextInput("25 kg")
        rule.waitForIdle()
        node("print").assertIsNotEnabled()
        assertTrue(rule.onAllNodes(hasText("Enter only a number", substring = true)).fetchSemanticsNodes().isNotEmpty())
        node("field_Quantity").performTextReplacement("25")
        await(hasTestTag("print") and isEnabled())
        rule.onNodeWithContentDescription("Label preview").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        await(hasTestTag("discard"))
        rule.onNodeWithTag("discard").performClick()
        await(hasTestTag("add_item"))
    }

    /** Two quick taps share once, and the shared label keeps its Reference until its text changes. */
    @Test fun sharingOnceUsesUpTheReference() {
        File(f.context.cacheDir, "share").deleteRecursively()
        fun references() = runBlocking {
            f.db.openHelper.readableDatabase.query("SELECT id FROM label ORDER BY createdAt").use { c -> List(c.count) { c.moveToPosition(it); c.getString(0) } }
        }
        fun shared() = File(f.context.cacheDir, "share").listFiles().orEmpty().size
        val nav = open(editorRoute("MANUAL"))
        await(hasTestTag("field_Nomenclature"))
        node("field_Nomenclature").performTextInput("Rice")
        fun share(times: Int = 1) {
            await(hasTestTag("print") and isEnabled())
            val button = rule.onNodeWithText("Share").performScrollTo().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            rule.runOnUiThread { repeat(times) { button() } }
        }
        share(times = 2)
        until { references().size == 1 }
        share()
        until { shared() == 2 }
        await(hasTestTag("print") and isEnabled())
        assertEquals(1, references().size)
        node("field_Quantity").performTextInput("5")
        share()
        until { references().size == 2 }
        // Everything typed is on a shared label, so leaving asks nothing.
        await(hasTestTag("print") and isEnabled())
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        assertEquals("home", nav.currentDestination?.route)
        assertNotNull(runBlocking { f.db.master().setting("label_layout") })
    }

    @Test fun bulkNamesTheFailingLabelAndCountsTheRest() {
        runBlocking { f.db.master().putSetting(Setting("label_layout", LabelDraft(widthMm = "60", heightMm = "45", paper = Paper.A5).layoutJson())) }
        val good = f.item("Rice"); val bad = f.item("x".repeat(301)); val other = f.item("Oil", "L")
        val custom = runBlocking {
            (f.master.saveItem(ItemDraft(name = "Tea", customJson = """{"Colour":"Green"}""")) as MasterResult.Saved).id
        }
        open(editorRoute("ITEMS", good, bad, other, custom))
        await(hasTestTag("leave_out"))
        node("width").assertTextContains("60")
        node("print").assertIsNotEnabled()
        node("qr_Colour").assertIsOff()
        node("leave_out").performClick()
        await(hasTestTag("print") and isEnabled())
        node("pages").assertTextEquals("Labels: 3 · Pages: 1")
        node("png").assertIsNotEnabled()
        node("pdf").assertIsEnabled()
        rule.onNodeWithTag("preview").performScrollTo(); shot("18-bulk-label")
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun editorOnASmallHindiPhone() {
        open(editorRoute("MANUAL"))
        await(hasTestTag("field_Nomenclature"))
        node("field_Nomenclature").performTextInput("चावल")
        await(hasTestTag("print") and isEnabled())
        node("print_Nomenclature").assertHeightIsAtLeast(48.dp)
        shot("19-editor-hindi")
        node("print"); shot("20-editor-hindi-buttons")
        node("more_options").performClick(); node("gap"); shot("21-editor-hindi-paper")
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
