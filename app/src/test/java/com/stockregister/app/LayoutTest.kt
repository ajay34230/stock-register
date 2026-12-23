package com.stockregister.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import com.stockregister.app.data.ItemDraft
import com.stockregister.app.data.MasterResult
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.theme.StockTheme
import kotlinx.coroutines.runBlocking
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

/** Main pages on a small phone in Hindi, with large text and in dark colours. Pictures go to build/screens. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = Fixture()

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** No text of these controls is clipped, shortened or broken inside a word. */
    private fun wordsFit(vararg tags: String) = tags.forEach { tag ->
        val texts = rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("$tag has text", texts.isNotEmpty())
        texts.forEach { node ->
            val found = mutableListOf<TextLayoutResult>()
            rule.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action!!(found) }
            val layout = found.single()
            val text = layout.layoutInput.text.text
            // hasVisualOverflow itself cannot be used: this layout is rebuilt for the test, and its width test then
            // compares the text box with the free space around it. Its parts are checked against the box instead.
            assertFalse("$tag cuts \"$text\"", layout.didOverflowHeight)
            for (line in 0 until layout.lineCount) {
                assertFalse("$tag shortens \"$text\"", layout.isLineEllipsized(line))
                assertTrue("$tag clips \"$text\"", layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1)
            }
            for (line in 0 until layout.lineCount - 1) {
                assertTrue("$tag breaks a word of \"$text\"", text[layout.getLineEnd(line) - 1].isWhitespace())
            }
        }
    }

    private fun sameHeight(first: String, second: String) {
        val (a, b) = listOf(first, second).map { rule.onNodeWithTag(it).fetchSemanticsNode().size.height }
        assertEquals("$first and $second", a, b)
    }

    private fun walk(name: String, dark: Boolean) {
        val item = runBlocking {
            val draft = ItemDraft("Basmati Rice Premium Long Grain", category = "खाद्यान्न Grocery", baseUnit = "kg", packMicro = f.q("2.5"), minMicro = f.q("50"))
            (f.master.saveItem(draft) as MasterResult.Saved).id
        }
        f.receive(item, "8", "Packet", expiry = "2027-01-05", batch = "LOT-2026-12")
        rule.setContent { StockTheme(dark) { AppRoot(AppGraph(rule.activity, f.db, f.clock)) } }
        fun open(tag: String, wait: String) {
            rule.onNodeWithTag(tag).performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag(wait), 10_000)
        }
        rule.waitUntilAtLeastOneExists(hasTestTag("stat_LOW"), 10_000); shot("$name-home")
        wordsFit("stat_ALL", "stat_LOW", "stat_ZERO",
            "stat_EXPIRING", "stat_EXPIRED", "stat_received", "stat_issued", "quick_receive", "quick_issue", "quick_add")
        if (name != "large-text") wordsFit("tab_home", "tab_inventory", "tab_scan", "tab_qr", "tab_reports", "tab_settings")
        sameHeight("stat_LOW", "stat_ZERO"); sameHeight("stat_EXPIRING", "stat_EXPIRED"); sameHeight("stat_received", "stat_issued")
        rule.onNodeWithTag("quick_add").performScrollTo(); shot("$name-home-end")
        open("tab_inventory", "item_Basmati Rice Premium Long Grain"); shot("$name-inventory")
        open("item_Basmati Rice Premium Long Grain", "available"); shot("$name-item")
        wordsFit("item_name", "receive", "issue", "transfer")
        open("issue", "quantity"); shot("$name-issue")
        wordsFit("save")
        rule.onNodeWithTag("tab_settings").performClick(); shot("$name-settings")
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun smallHindi() = walk("small-hindi", false)

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun largeText() {
        RuntimeEnvironment.setFontScale(1.8f)
        walk("large-text", false)
    }

    @Test @Config(qualifiers = "w393dp-h851dp-night-xhdpi") fun dark() = walk("dark", true)
}
