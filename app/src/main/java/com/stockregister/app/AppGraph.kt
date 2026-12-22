package com.stockregister.app

import android.content.Context
import com.stockregister.app.core.AppClock
import com.stockregister.app.data.AppDatabase
import com.stockregister.app.data.MasterRepository
import com.stockregister.app.print.LabelRenderer
import com.stockregister.app.qr.Labels
import com.stockregister.app.stock.CountService
import com.stockregister.app.stock.StockService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** Hand-wired dependencies; one instance per process. */
class AppGraph(val context: Context, val db: AppDatabase, val clock: AppClock = AppClock.System) {
    val master = MasterRepository(db, clock)
    val stock = StockService(db, clock)
    val counts = CountService(db, stock, clock)
    val labels = Labels(db, clock)
    val renderer by lazy { LabelRenderer(context) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Lets Home open the inventory list already filtered. */
    val inventoryFilter = MutableStateFlow("ALL")

    /** Text of the last scanned code, shown by the result screen. */
    val scanned = MutableStateFlow("")

    /** A code scanned for an open stock count. */
    val countScan = MutableStateFlow<String?>(null)

    /** One-shot confirmation shown by the root scaffold. */
    val message = MutableStateFlow<String?>(null)

    fun today(): String = clock.today().toString()
    fun soon(days: Long = 30): String = clock.today().plusDays(days).toString()
}
