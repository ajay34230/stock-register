package com.stockregister.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.stockregister.app.core.AppClock
import com.stockregister.app.core.Qty
import com.stockregister.app.data.*
import com.stockregister.app.stock.*
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.UUID

class TestClock(var date: LocalDate = LocalDate.parse("2026-12-22")) : AppClock {
    var time = 1_000L
    override fun today() = date
    override fun now() = time++
}

class Fixture {
    val context: Context = ApplicationProvider.getApplicationContext()
    val db = AppDatabase.inMemory(context)
    val clock = TestClock()
    val master = MasterRepository(db, clock)
    val stock = StockService(db, clock)
    val counts = CountService(db, stock, clock)

    fun id() = UUID.randomUUID().toString()
    fun q(text: String) = Qty.parse(text)!!

    fun item(name: String = "Basmati Rice", unit: String = "kg", pack: String? = null, min: String = "0") = runBlocking {
        (master.saveItem(ItemDraft(name = name, baseUnit = unit, packMicro = pack?.let(::q), minMicro = q(min))) as MasterResult.Saved).id
    }

    fun location(name: String) = runBlocking { (master.saveLocation(Location("", name)) as MasterResult.Saved).id }

    fun receive(
        item: String, qty: String, unit: String, at: String = UNASSIGNED_LOCATION_ID, expiry: String? = null,
        batch: String = "", received: String = "2026-12-22", serials: List<String> = emptyList(),
    ): PostResult = runBlocking {
        stock.receive(id(), ReceiveRequest(item, q(qty), unit, at, received, batch = batch, expiryDate = expiry, packetSerials = serials))
    }

    fun rows(item: String) = runBlocking { db.stock().stock(item) }
    fun total(item: String, location: String? = null) =
        rows(item).filter { location == null || it.balance.locationId == location }.sumOf { it.balance.qtyMicro }

    fun issue(item: String, qty: String, unit: String, op: String = id()): PostResult = runBlocking {
        val rows = Allocation.eligible(rows(item), clock.date)
        val portions = Allocation.split(rows, q(qty)) ?: return@runBlocking PostResult.Stale(rows.sumOf { it.balance.qtyMicro })
        stock.move(op, MoveRequest(OpType.ISSUE, item, portions, unit))
    }

    fun summary(item: String) = runBlocking {
        db.items().list(clock.date.toString(), clock.date.plusDays(30).toString(), "", "", "ALL", "NAME").single { it.item.id == item }
    }
}
