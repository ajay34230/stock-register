package com.stockregister.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.stockregister.app.ui.AppRoot
import com.stockregister.app.ui.theme.StockTheme

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as StockApp).graph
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
