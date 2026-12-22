package com.stockregister.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.theme.StockTheme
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

    private fun walk(name: String, dark: Boolean) {
        val item = f.item("Basmati Rice Premium Long Grain", pack = "2.5", min = "50")
        f.receive(item, "8", "Packet", expiry = "2027-01-05", batch = "LOT-2026-12")
        rule.setContent { StockTheme(dark) { AppRoot(AppGraph(rule.activity, f.db, f.clock)) } }
        fun open(tag: String, wait: String) {
            rule.onNodeWithTag(tag).performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag(wait), 10_000)
        }
        rule.waitUntilAtLeastOneExists(hasTestTag("stat_LOW"), 10_000); shot("$name-home")
        open("tab_inventory", "item_Basmati Rice Premium Long Grain"); shot("$name-inventory")
        open("item_Basmati Rice Premium Long Grain", "available"); shot("$name-item")
        open("issue", "quantity"); shot("$name-issue")
        rule.onNodeWithTag("tab_settings").performClick(); shot("$name-settings")
    }

    @Test @Config(qualifiers = "hi-w320dp-h568dp-xhdpi") fun smallHindi() = walk("small-hindi", false)

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun largeText() {
        RuntimeEnvironment.setFontScale(1.8f)
        walk("large-text", false)
    }

    @Test @Config(qualifiers = "w393dp-h851dp-night-xhdpi") fun dark() = walk("dark", true)
}
