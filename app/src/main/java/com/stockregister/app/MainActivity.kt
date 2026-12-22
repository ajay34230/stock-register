package com.stockregister.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.settings.RESTORE_RESULT
import com.stockregister.app.sys.Reminders
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.stockregister.app.ui.theme.StockTheme

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as StockApp).graph
        if (savedInstanceState == null && intent.hasExtra(RESTORE_RESULT)) {
            val ok = intent.getBooleanExtra(RESTORE_RESULT, false)
            graph.message.value = getString(if (ok) R.string.restore_ok else R.string.restore_failed)
        }
        lifecycleScope.launch { Reminders.schedule(applicationContext, graph.db.master().setting(Reminders.ENABLED) == "on") }
        setContent {
            val settings by graph.db.master().settings().collectAsState(emptyList())
            val dark = when (settings.firstOrNull { it.key == "theme" }?.value) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            StockTheme(dark) { AppRoot(graph) }
        }
    }
}
