package com.stockregister.app

import android.app.Application
import com.stockregister.app.data.AppDatabase

class StockApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this, AppDatabase.build(this)) }
}
