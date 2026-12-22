package com.stockregister.app

import android.app.Application
import com.stockregister.app.data.AppDatabase
import com.stockregister.app.port.Backup

class StockApp : Application() {
    val graph: AppGraph by lazy {
        Backup(this).recover()
        AppGraph(this, AppDatabase.build(this))
    }
}
