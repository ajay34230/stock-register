package com.stockregister.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.inventory.nameKey
import com.stockregister.app.ui.theme.StockTheme
import com.stockregister.app.data.UNASSIGNED_LOCATION_ID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi", sdk = [34])
class UiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = Fixture()
    private val graph = AppGraph(f.context, f.db, f.clock)

    @After fun close() = f.db.close()

    private fun start(dark: Boolean = false) = rule.setContent { StockTheme(dark) { AppRoot(graph) } }

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) {
        await(hasTestTag(tag))
        rule.onNodeWithTag(tag).performScrollToIfPossible().performClick()
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToIfPossible() = apply { runCatching { performScrollTo() } }

    private fun type(tag: String, text: String) {
        await(hasTestTag(tag))
        rule.onNodeWithTag(tag).performScrollToIfPossible().performTextReplacement(text)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun addReceiveIssueThroughTheScreens() {
        start()
        await(hasTestTag("add_item")); shot("01-first-launch")
        tap("add_item")
        type("name", "Basmati Rice")
        tap("save")
        await(hasTestTag("available"))
        tap("tab_inventory")
        type("search", "basm")
        tap("item_Basmati Rice")
        tap("receive")
        type("quantity", "25")
        tap("save"); tap("confirm")
        await(hasTestTag("available") and hasText("25 Nos"))
        tap("issue")
        type("quantity", "5")
        tap("save")
        await(hasTestTag("confirm"))
        rule.onNodeWithTag("confirm").performClick()
        rule.onAllNodesWithTag("confirm").onFirst().runCatching { performClick() }
        await(hasTestTag("available") and hasText("20 Nos"))
        shot("04-item")
        val item = kotlinx.coroutines.runBlocking { f.db.items().all().single() }
        assertEquals(f.q("20"), f.total(item.id))
    }

    @Test fun overIssueShowsMessageAndPostsNothing() {
        val item = f.item("Oil", "L"); f.receive(item, "2", "L")
        start()
        tap("tab_inventory"); tap("item_Oil"); tap("issue")
        type("quantity", "3"); tap("save")
        await(hasTestTag("error"))
        assertEquals(f.q("2"), f.total(item))
    }

    private fun sample() {
        val rice = f.item("Basmati Rice", "kg", pack = "2.5", min = "30")
        val rack = f.location("Store 01 / Rack A-05")
        f.receive(rice, "10", "Packet", rack, expiry = "2027-01-05", batch = "BR-2026-05")
        val oil = f.item("सरसों का तेल (Mustard Oil)", "L"); f.receive(oil, "12.5", "L", expiry = "2026-12-01")
        val soap = f.item("Washing Soap", "Nos"); f.receive(soap, "240", "Nos", UNASSIGNED_LOCATION_ID)
        f.item("Tea Leaves", "kg", min = "5")
    }

    @Test fun screensRender() {
        sample()
        start()
        await(hasTestTag("stat_LOW")); shot("02-home")
        tap("tab_inventory"); await(hasTestTag("item_Basmati Rice")); shot("03-inventory")
        tap("item_Basmati Rice"); await(hasTestTag("available")); shot("05-item-packets")
        tap("issue"); type("quantity", "7.5"); shot("06-issue")
        tap("tab_settings"); shot("07-settings")
    }

    @Test fun darkHomeRenders() {
        sample()
        start(dark = true)
        await(hasTestTag("stat_LOW")); shot("08-home-dark")
    }

    @Test fun manualLabelPreviewsItsTextAndAddsNoStock() {
        start()
        tap("tab_qr"); shot("09-qr-home"); tap("qr_manual")
        type("field_Nomenclature", "Basmati Rice")
        type("field_Quantity", "25")
        type("field_Unit", "kg")
        await(hasTestTag("preview"))
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasTestTag("decoded") and hasText("Quantity: 25", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        // The buttons wait for a preview of exactly what is typed now.
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("print") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("fill_page").performScrollTo(); shot("17-paper")
        rule.onNodeWithTag("fill_page").performClick()
        await(hasText("Labels: 12", substring = true))
        rule.onNodeWithTag("preview").performScrollTo(); shot("10-label-editor")
        assertEquals(0, kotlinx.coroutines.runBlocking { f.db.items().all().size })
    }

    @Test fun scannedLabelShowsCurrentStockBesidePrintedAndChangesNothing() {
        val item = f.item("Basmati Rice"); f.receive(item, "25", "kg", batch = "BR-1", expiry = "2027-12-22")
        val payload = kotlinx.coroutines.runBlocking {
            val receipt = f.db.stock().receipts(item).single()
            val data = graph.labels.forTarget(com.stockregister.app.qr.LabelTarget.Receipt(item, receipt.id))
            (com.stockregister.app.qr.QrPayload.encode(data.fields) as com.stockregister.app.qr.QrPayload.Encoded.Ok).text
        }
        f.issue(item, "5", "kg")
        graph.scanned.value = payload
        lateinit var nav: androidx.navigation.NavHostController
        rule.setContent { StockTheme(false) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
        rule.runOnUiThread { nav.navigate("result") }
        await(hasTestTag("scan_quantity") and hasText("20 kg"))
        shot("11-scan-result")
        assertEquals(f.q("20"), f.total(item))
    }

    @Test fun settingsAndReportsOpen() {
        val item = f.item("Basmati Rice"); f.receive(item, "25", "kg", expiry = "2027-01-10")
        start()
        tap("tab_reports"); shot("12-reports"); tap("report_STOCK")
        await(hasText("INV-000001")); shot("13-report")
        tap("tab_settings"); shot("14-settings-full")
        rule.onNodeWithText("Import from Excel").performScrollTo().assertIsDisplayed()
        shot("15-settings-data")
        rule.onNodeWithText("Import from Excel").performClick()
        await(hasText("Choose an Excel file"))
    }

    /** Tapping a tab always leads to that tab's own first page. */
    @Test fun tabsAndHomeCardsLeadToTheirOwnPage() {
        val item = f.item("Basmati Rice", min = "50"); f.receive(item, "25", "kg")
        start()
        tap("tab_inventory"); await(hasTestTag("item_Basmati Rice")); tap("item_Basmati Rice"); await(hasTestTag("available"))
        tap("tab_inventory"); await(hasTestTag("search"))
        tap("item_Basmati Rice"); await(hasTestTag("available"))
        tap("tab_home"); await(hasTestTag("stat_LOW"))
        tap("stat_LOW"); await(hasTestTag("search"))
    }

    /** An unreadable count must not leave an earlier number behind. */
    @Test fun unreadableCountIsNotCounted() {
        val item = f.item("Basmati Rice"); f.receive(item, "25", "kg")
        val id = kotlinx.coroutines.runBlocking { f.counts.start(com.stockregister.app.data.UNASSIGNED_LOCATION_ID) }
        lateinit var nav: androidx.navigation.NavHostController
        rule.setContent { StockTheme(false) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
        rule.runOnUiThread { nav.navigate("count/$id") }
        await(hasTestTag("count"))
        fun counted() = kotlinx.coroutines.runBlocking { f.db.counts().lines(id).single().countedMicro }
        rule.onNodeWithTag("count").performTextReplacement("24")
        rule.waitUntil(10_000) { counted() == f.q("24") }
        rule.onNodeWithTag("count").performTextReplacement("24x")
        rule.waitUntil(10_000) { counted() == null }
        shot("16-count")
    }

    private fun startAt(route: String): StateRestorationTester {
        lateinit var nav: androidx.navigation.NavHostController
        val restoration = StateRestorationTester(rule)
        restoration.setContent { StockTheme(false) { AppRoot(graph) { nav = it } } }
        rule.waitForIdle()
        rule.runOnUiThread { nav.navigate(route) }
        rule.waitForIdle()
        return restoration
    }

    private fun back() {
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
    }

    @Test fun itemFormKeepsTypedTextWhenThePhoneIsTurnedAndAsksBeforeLeaving() {
        val restoration = startAt("itemForm")
        type("name", "Basmati Rice")
        restoration.emulateSavedInstanceStateRestore()
        await(hasTestTag("name") and hasText("Basmati Rice"))
        back()
        await(hasTestTag("discard"))
        rule.onNodeWithTag("discard").performClick()
        await(hasTestTag("stat_ALL") or hasTestTag("add_item"))
    }

    @Test fun unchangedItemFormClosesWithoutAsking() {
        val item = f.item("Basmati Rice", "kg", pack = "2.5", min = "30")
        startAt("itemForm?id=$item")
        await(hasTestTag("name") and hasText("Basmati Rice"))
        type("name", "Rice"); type("name", "Basmati Rice")
        back()
        rule.onNodeWithTag("discard").assertDoesNotExist()
        await(hasTestTag("stat_ALL"))
    }

    /** A form made from a scanned label starts with a name and unit the user did not type. */
    @Test fun seededItemFormClosesWithoutAsking() {
        startAt("itemForm?name=Rice&unit=kg")
        await(hasTestTag("unit") and hasText("kg (kilogram)"))
        back()
        rule.onNodeWithTag("discard").assertDoesNotExist()
        await(hasTestTag("add_item"))
    }

    @Test fun similarNameWarnsButStillSaves() {
        f.item("Basmati Rice")
        startAt("itemForm")
        type("name", "basmati-RICE")
        await(hasTestTag("duplicate"))
        tap("save")
        await(hasTestTag("available"))
        assertEquals(2, kotlinx.coroutines.runBlocking { f.db.items().all().size })
    }

    @Test fun nameKeyIgnoresOnlyCaseSpacesAndPunctuation() {
        assertEquals(nameKey("Basmati Rice"), nameKey(" basmati-rice. "))
        assertEquals(nameKey("सरसों का तेल"), nameKey("सरसों-का तेल"))
        assertNotEquals(nameKey("काली"), nameKey("कल"))
        assertNotEquals(nameKey("Bolt 1.5"), nameKey("Bolt 15"))
    }

    @Test fun unitNameSurvivesTurningThePhone() {
        val restoration = startAt("units")
        type("unit_code", "Bundle"); tap("unit_decimals")
        restoration.emulateSavedInstanceStateRestore()
        await(hasTestTag("unit_code") and hasText("Bundle"))
        rule.onNodeWithTag("unit_decimals").assertIsOn()
        shot("18-units")
    }

    @Test fun emptyRegisterOffersTheFirstItemAndASearchWithoutResultDoesNot() {
        start()
        tap("tab_inventory"); await(hasTestTag("add_first")); shot("19-inventory-empty")
        f.item("Tea Leaves")
        await(hasTestTag("item_Tea Leaves"))
        type("search", "zzz")
        await(hasText("No items match."))
        rule.onNodeWithTag("add_first").assertDoesNotExist()
        tap("clear_filters"); await(hasTestTag("item_Tea Leaves"))
    }

    @Test fun itemMenuOpensLabelChoices() {
        val item = f.item("Basmati Rice")
        startAt("item/$item")
        tap("more")
        rule.onNodeWithText("Print label").performClick()
        await(hasText("What is this label for?"))
    }
}
