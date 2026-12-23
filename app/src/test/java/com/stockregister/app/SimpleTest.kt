package com.stockregister.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import com.stockregister.app.data.ItemDraft
import com.stockregister.app.data.MasterResult
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import com.stockregister.app.qr.LabelTarget
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.report.ReportType
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.reports.reportGroups
import com.stockregister.app.ui.showDate
import com.stockregister.app.ui.inventory.customValid
import com.stockregister.app.ui.stock.defaultDestination
import com.stockregister.app.ui.theme.StockTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** Short forms: rare fields wait behind More details, and nothing that matters is hidden with them. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi", sdk = [34])
class SimpleTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = Fixture()
    private lateinit var graph: AppGraph
    private lateinit var nav: NavHostController
    @After fun close() = f.db.close()

    private fun start(dark: Boolean = false) {
        graph = AppGraph(rule.activity, f.db, f.clock)
        rule.setContent { StockTheme(dark) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
    }

    private fun go(route: String) {
        rule.runOnUiThread { nav.navigate(route) }
        rule.waitForIdle()
    }

    private fun await(tag: String) = rule.waitUntilAtLeastOneExists(hasTestTag(tag), 10_000)

    private fun tap(tag: String) {
        await(tag)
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

    @Test fun datesAreReadableAndOtherTextIsLeftAlone() {
        assertEquals("5 Jan 2027", showDate("2027-01-05", Locale.ENGLISH))
        assertEquals("22 Dec 2026 10:05", showDate("2026-12-22 10:05", Locale.ENGLISH))
        val hindi = showDate("2027-01-05", Locale.forLanguageTag("hi"))
        assertTrue(hindi, hindi.startsWith("5 ज") && hindi.endsWith(" 2027"))
        for (text in listOf("", "soon", "2027-02-30", "2027-01-05T10:00", "2027-01-0510")) assertEquals(text, showDate(text, Locale.ENGLISH))
    }

    @Test fun everyReportIsInExactlyOneGroup() {
        assertEquals(ReportType.entries.toList(), reportGroups.flatMap { it.second })
    }

    @Test fun onlyASingleOtherPlaceIsChosenForATransfer() {
        val here = UNASSIGNED_LOCATION_ID
        assertEquals("rack", defaultDestination(listOf(here, "rack"), setOf(here)))
        assertEquals(here, defaultDestination(listOf(here, "rack"), setOf("rack")))
        assertEquals("", defaultDestination(listOf(here, "rack", "shop"), setOf(here)))
        assertEquals("", defaultDestination(listOf(here, "rack"), setOf(here, "rack")))
        assertEquals("", defaultDestination(listOf(here), setOf(here)))
    }

    @Test fun transferGoesToTheOnlyOtherPlace() {
        val item = f.item(); f.receive(item, "5", "kg"); f.location("Rack 1")
        start(); go("move/TRANSFER/$item")
        rule.waitUntilAtLeastOneExists(hasTestTag("destination") and hasText("Rack 1"), 10_000)
        rule.onNodeWithTag("source").assertExists()
    }

    @Test fun transferWithSeveralPlacesAsksWhereInsteadOfShowingNoStock() {
        val item = f.item(); f.receive(item, "5", "kg"); f.location("Rack 1"); f.location("Rack 2")
        start(); go("move/TRANSFER/$item"); await("quantity")
        rule.onNodeWithText("Available: 5 kg").assertExists()
        rule.onNodeWithTag("quantity").performTextReplacement("2"); tap("save")
        rule.onNodeWithText("Choose where the stock goes.").assertExists()
        rule.onNodeWithTag("confirm_source").assertDoesNotExist()
    }

    @Test fun foundStockCanBeAddedEvenWhenTheListIsEmpty() {
        val session = kotlinx.coroutines.runBlocking { com.stockregister.app.stock.CountService(f.db, f.stock, f.clock).start(f.location("Rack 1")) }
        start(); go("count/$session"); await("add_found")
        rule.onNodeWithTag("add_found").assertIsEnabled()
        shot("22-count-found")
    }

    @Test fun customFieldsThatWouldBeLostAreRefused() {
        assertTrue(customValid(listOf("Colour", "Red", "", "", "Size", "")))
        assertFalse(customValid(listOf("", "Red")))
        assertFalse(customValid(listOf("Colour", "Red", "Colour ", "Blue")))
    }

    @Test fun aRestoredLabelShowsTheStockOfNow() {
        fun label(name: String, qty: String) = com.stockregister.app.ui.qr.LabelDraft.from(listOf(
            QrPayload.Key.NAME to name, QrPayload.Key.QUANTITY to qty))
        val now = label("Rice", "8")
        val saved = label("Rice", "10").copy(widthMm = "50")
        assertEquals("8", saved.refreshed(now)[QrPayload.Key.QUANTITY])
        assertEquals("50", saved.refreshed(now).widthMm)
        assertEquals("My title", saved.copy(title = "My title").refreshed(now).title)
        assertEquals("Brown rice", saved.refreshed(label("Brown rice", "8")).title)
    }

    @Test fun issueShowsWhatIsTakenAndKeepsTheRestBehindMoreDetails() {
        val item = f.item(); val rack = f.location("Rack 1")
        f.receive(item, "5", "kg", rack, expiry = "2027-01-05", batch = "B1")
        f.receive(item, "7", "kg", expiry = "2027-03-05", batch = "B2")
        start(); go("move/ISSUE/$item"); await("quantity")
        rule.onNodeWithText("Available: 12 kg").assertExists()
        listOf("source", "reference", "reason").forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
        rule.onNodeWithTag("quantity").performTextReplacement("6")
        rule.onNodeWithText("Rack 1 · B1 · Expiry 5 Jan 2027 · 5 kg").assertExists()
        rule.onNodeWithText("B2 · Expiry 5 Mar 2027 · 1 kg", substring = true).assertExists()
        tap("more_details")
        listOf("source", "reference", "reason").forEach { rule.onNodeWithTag(it).assertExists() }
        tap("save"); await("confirm")
        val taken = rule.onAllNodesWithTag("confirm_source").assertCountEquals(2)
        taken[0].assert(hasText("Rack 1 · B1", substring = true))
        taken[1].assert(hasText("B2", substring = true))
        shot("20-confirm-issue")
    }

    @Test fun aRequiredReasonIsAlwaysInSight() {
        val item = f.item(); f.receive(item, "5", "kg")
        start(); go("move/DAMAGE/$item"); await("quantity")
        rule.onNodeWithTag("reason").assertExists()
        rule.onNodeWithTag("reference").assertDoesNotExist()
        tap("more_details")
        rule.onAllNodesWithTag("reason").assertCountEquals(1)
        rule.onNodeWithTag("reference").assertExists()
    }

    @Test fun newItemAndItsFirstStockAreSavedTogether() {
        start(); go("itemForm"); await("name")
        listOf("category", "unit", "quantity", "minimum", "remarks").forEach { rule.onNodeWithTag(it).assertExists() }
        rule.onNodeWithTag("name").performTextReplacement("Tea")
        rule.onNodeWithTag("category").performTextReplacement("Grocery")
        rule.onNodeWithTag("quantity").performScrollTo().performTextReplacement("many")
        tap("save"); await("error")
        rule.onNodeWithTag("quantity").performScrollTo().performTextReplacement("12")
        rule.onNodeWithTag("minimum").performScrollTo().performTextReplacement("3")
        rule.onNodeWithTag("remarks").performScrollTo().performTextReplacement("Top shelf")
        rule.onNodeWithTag("name").performScrollTo(); shot("21-new-item")
        tap("save"); await("available")
        val item = runBlocking { f.db.items().all().single() }
        assertEquals(listOf("Tea", "Grocery", "Top shelf"), listOf(item.name, item.category, item.notes))
        assertEquals(f.q("3"), item.minMicro); assertEquals(f.q("12"), f.total(item.id))
    }

    @Test fun editingAnItemShowsWhatWasFilledIn() {
        val item = f.item("Rice", min = "30"); val plain = f.item("Tea")
        start(); go("itemForm?id=$item")
        rule.waitUntilAtLeastOneExists(hasTestTag("minimum") and hasText("30"), 10_000)
        go("itemForm?id=$plain")
        rule.waitUntilAtLeastOneExists(hasTestTag("name") and hasText("Tea"), 10_000)
        rule.onNodeWithTag("box").assertDoesNotExist()
    }

    @Test fun reportFilesAreSavedOrSharedFromOneButtonEach() {
        start(); go("report/STOCK")
        tap("export_pdf")
        rule.onNodeWithText("Save PDF").assertExists(); rule.onNodeWithText("Share PDF").assertExists()
    }

    @Test fun excelButtonOffersBothToo() {
        start(); go("report/STOCK")
        tap("export_excel")
        rule.onNodeWithText("Save Excel").assertExists(); rule.onNodeWithText("Share Excel").assertExists()
    }

    @Test fun scannedLabelKeepsItsIdBehindMoreDetails() {
        val item = f.item(); f.receive(item, "5", "kg", batch = "B1", expiry = "2027-05-01")
        start()
        graph.scanned.value = runBlocking { (QrPayload.encode(graph.labels.forTarget(LabelTarget.Batch(item, "B1")).fields) as QrPayload.Encoded.Ok).text }
        go("result"); await("show_printed")
        rule.onNodeWithText("One batch").assertExists()
        rule.onNodeWithText("1 May 2027").assertExists()
        rule.onNodeWithText("Label ID").assertDoesNotExist()
        tap("more_details")
        rule.onNodeWithText("Label ID").assertExists()
        rule.onNodeWithText("Unit").assertDoesNotExist()
        tap("show_printed")
        rule.onNodeWithText("Unit").assertExists()
    }

    private fun walk(name: String, dark: Boolean = false) {
        val item = runBlocking {
            (f.master.saveItem(ItemDraft("Basmati Rice Premium", category = "Grocery", baseUnit = "kg", packMicro = f.q("2.5"), minMicro = f.q("50"))) as MasterResult.Saved).id
        }
        val rack = f.location("Store 01 / Rack A-05")
        f.receive(item, "8", "Packet", rack, expiry = "2027-01-05", batch = "LOT-2026-12")
        f.issue(item, "5", "kg")
        val op = runBlocking { f.db.stock().ledgerPart(Long.MAX_VALUE, "", "9999-12-31", item, "", "", "", com.stockregister.app.data.OpType.entries.toSet(), 1).single().movement.opId }
        val count = runBlocking { f.counts.start(rack) }
        start(dark)
        go("itemForm"); await("quantity"); shot("$name-item-new")
        go("itemForm?id=$item"); await("minimum"); shot("$name-item-edit")
        go("receive?item=$item"); await("quantity"); shot("$name-receive")
        go("move/ISSUE/$item"); await("quantity")
        rule.onNodeWithTag("quantity").performTextReplacement("5"); tap("more_details"); rule.onNodeWithTag("save").performScrollTo(); shot("$name-issue-more")
        go("move/TRANSFER/$item"); await("destination"); shot("$name-transfer")
        go("history"); rule.waitUntilAtLeastOneExists(hasText("LOT-2026-12", substring = true), 10_000); shot("$name-history")
        go("op/$op"); shot("$name-entry")
        go("count/$count"); await("count"); shot("$name-count")
        go("reports"); await("report_STOCK"); shot("$name-reports")
        go("report/STOCK"); await("export_pdf"); shot("$name-report")
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun formsOnASmallHindiPhone() = walk("small-hindi")

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun formsWithLargeText() {
        RuntimeEnvironment.setFontScale(1.8f)
        walk("large-text")
    }

    @Test @Config(qualifiers = "w393dp-h851dp-night-xhdpi") fun formsInTheDark() = walk("dark", dark = true)
}
