package com.stockregister.app

import com.stockregister.app.data.*
import com.stockregister.app.stock.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class StockTest {
    private val f = Fixture()
    @After fun close() = f.db.close()

    private fun checkLedger() = runBlocking { assertEquals(0, Reconciler.mismatches(f.db)) }
    private fun rejected(r: PostResult) = (r as PostResult.Rejected).error

    private fun portionsAt(item: String, location: String, amount: String) =
        Allocation.split(f.rows(item).filter { it.balance.locationId == location }, f.q(amount))!!

    @Test fun scenarioB_packetsIssueTransferReverse() = runBlocking {
        val item = f.item(pack = "2.5"); val a = f.location("A"); val b = f.location("B")
        f.receive(item, "10", "Packet", a)
        assertEquals(f.q("25"), f.total(item))
        val issue = Allocation.splitPackets(Allocation.eligible(f.rows(item), f.clock.date), f.q("2"))!!
        assertTrue(f.stock.move(f.id(), MoveRequest(OpType.ISSUE, item, issue, "Packet")) is PostResult.Posted)
        val transfer = f.id()
        f.stock.move(transfer, MoveRequest(OpType.TRANSFER, item, portionsAt(item, a, "7.5"), "Packet", toLocationId = b))
        assertEquals(f.q("12.5"), f.total(item, a)); assertEquals(f.q("7.5"), f.total(item, b)); assertEquals(f.q("20"), f.total(item))
        assertTrue(f.stock.reverse(f.id(), transfer, "wrong rack") is PostResult.Posted)
        assertEquals(f.q("20"), f.total(item, a)); assertEquals(0L, f.total(item, b))
        assertEquals(StockError.AlreadyReversed, rejected(f.stock.reverse(f.id(), transfer, "again")))
        checkLedger()
    }

    @Test fun scenarioC_exactVolumesAndRejections() = runBlocking {
        val oil = f.item("Oil", "L"); val nos = f.item("Soap", "Nos")
        f.receive(oil, "1.25", "L")
        assertTrue(f.issue(oil, "0.25", "mL") is PostResult.Posted)
        assertEquals(f.q("1"), f.total(oil))
        assertEquals(StockError.TooPrecise, rejected(f.receive(nos, "1.5", "Nos")))
        assertEquals(StockError.NoConversion, rejected(f.receive(nos, "1", "kg")))
        assertEquals(StockError.NoConversion, rejected(f.receive(oil, "1", "Packet")))
        assertEquals(StockError.InvalidQuantity, rejected(f.receive(nos, "0", "Nos")))
        checkLedger()
    }

    @Test fun simultaneousOverIssueCannotGoNegative() = runBlocking {
        val item = f.item(); f.receive(item, "5", "kg")
        val portions = Allocation.split(f.rows(item), f.q("4"))!!
        val results = listOf(1, 2).map { async { f.stock.move(f.id(), MoveRequest(OpType.ISSUE, item, portions, "kg")) } }.awaitAll()
        assertEquals(1, results.count { it is PostResult.Posted })
        assertEquals(1, results.count { it is PostResult.Stale })
        assertEquals(f.q("1"), f.total(item))
        checkLedger()
    }

    @Test fun doubleSubmitPostsOnce() = runBlocking {
        val item = f.item(); f.receive(item, "5", "kg")
        val op = f.id()
        assertTrue(f.issue(item, "1", "kg", op) is PostResult.Posted)
        assertTrue(f.issue(item, "1", "kg", op) is PostResult.AlreadyPosted)
        assertEquals(f.q("4"), f.total(item))
    }

    @Test fun expiryBoundaryAndFefo() {
        val item = f.item()
        f.receive(item, "1", "kg", batch = "none")
        f.receive(item, "1", "kg", batch = "later", expiry = "2027-01-10")
        f.receive(item, "1", "kg", batch = "today", expiry = "2026-12-22")
        f.receive(item, "1", "kg", batch = "yesterday", expiry = "2026-12-21")
        val order = Allocation.eligible(f.rows(item), f.clock.date).map { it.batch }
        assertEquals(listOf("today", "later", "none"), order)
        val s = f.summary(item)
        assertEquals(f.q("3"), s.availableMicro); assertEquals(f.q("1"), s.expiredMicro); assertEquals(f.q("1"), s.heldMicro)
        f.clock.date = LocalDate.parse("2026-12-23")
        assertEquals(f.q("2"), f.summary(item).availableMicro)
    }

    @Test fun expiredAndHeldStockCannotBeIssuedNormally() = runBlocking {
        val item = f.item(); f.receive(item, "2", "kg", expiry = "2026-12-01")
        val row = f.rows(item).single()
        val portion = listOf(Portion(Allocation.bucketOf(row), f.q("1")))
        assertEquals(StockError.Expired, rejected(f.stock.move(f.id(), MoveRequest(OpType.ISSUE, item, portion, "kg"))))
        assertTrue(f.stock.move(f.id(), MoveRequest(OpType.DISPOSE, item, portion, "kg", reason = "expired")) is PostResult.Posted)
        assertEquals(StockError.ExpiryBeforeMfg, rejected(f.stock.receive(f.id(),
            ReceiveRequest(item, f.q("1"), "kg", UNASSIGNED_LOCATION_ID, "2026-12-22", mfgDate = "2026-02-01", expiryDate = "2026-01-01"))))
        checkLedger()
    }

    @Test fun returnsAreLimitedAndQuarantined() = runBlocking {
        val item = f.item(); f.receive(item, "10", "kg")
        val issueOp = f.id(); f.issue(item, "4", "kg", issueOp)
        val line = f.db.stock().movements(issueOp).single()
        suspend fun giveBack(amount: String) =
            f.stock.returnIssued(f.id(), ReturnRequest(line.id, f.q(amount), "kg", UNASSIGNED_LOCATION_ID))
        assertEquals(StockError.ReturnTooLarge(f.q("4")), rejected(giveBack("5")))
        assertTrue(giveBack("3") is PostResult.Posted)
        assertEquals(StockError.ReturnTooLarge(f.q("1")), rejected(giveBack("2")))
        assertEquals(f.q("6"), f.summary(item).availableMicro)
        assertEquals(f.q("9"), f.summary(item).onHandMicro)
        assertEquals(StockError.HasReturns, rejected(f.stock.reverse(f.id(), issueOp, "x")))
        val held = f.rows(item).single { it.balance.status == StockStatus.QUARANTINE }
        f.stock.move(f.id(), MoveRequest(OpType.RELEASE, item, listOf(Portion(Allocation.bucketOf(held), f.q("3"))), "kg", reason = "inspected"))
        assertEquals(f.q("9"), f.summary(item).availableMicro)
        checkLedger()
    }

    @Test fun aReturnKeepsWhoAndWhy() = runBlocking {
        val item = f.item(); f.receive(item, "10", "kg")
        val issueOp = f.id(); f.issue(item, "4", "kg", issueOp)
        val op = f.id()
        f.stock.returnIssued(op, ReturnRequest(f.db.stock().movements(issueOp).single().id, f.q("1"), "kg", UNASSIGNED_LOCATION_ID,
            reference = "R-7", party = "Kitchen", reason = "Not needed"))
        val row = f.db.stock().ledgerForOp(op).single()
        assertEquals(listOf("R-7", "Kitchen", "Not needed"), listOf(row.opReference, row.party, row.reason))
    }

    @Test fun boxesConvertExactlyAndOldEntriesKeepTheirSize() = runBlocking {
        suspend fun save(size: String?, id: String? = null) =
            f.master.saveItem(ItemDraft("Soap", baseUnit = "Nos", boxMicro = size?.let(f::q)), id)
        val item = (save("12") as MasterResult.Saved).id
        assertTrue(f.receive(item, "3", "Box") is PostResult.Posted)
        assertEquals(f.q("36"), f.total(item))
        assertEquals("half a box cannot be received", StockError.TooPrecise, rejected(f.receive(item, "0.5", "Box")))
        val op = f.id()
        assertTrue(f.issue(item, "12", "Box", op) is PostResult.Posted)
        assertEquals(f.q("24"), f.total(item))
        save("10", item)
        assertEquals("the entry keeps the size of its day", f.q("12"), f.db.stock().movements(op).single().factorMicro)
        assertTrue(f.stock.reverse(f.id(), op, "mistake") is PostResult.Posted)
        assertEquals(f.q("36"), f.total(item))
        f.receive(item, "1", "Box")
        assertEquals(f.q("46"), f.total(item))
        save(null, item)
        assertEquals(StockError.NoConversion, rejected(f.receive(item, "1", "Box")))
        assertEquals(MasterResult.Failed(MasterError.BAD_VALUE), save("2.5"))
        assertEquals(MasterResult.Failed(MasterError.BAD_VALUE), save("0"))
        checkLedger()
    }

    @Test fun foundStockIsAddedToACountAndToTheLedger() = runBlocking {
        val rack = f.location("Rack 1"); val item = f.item()
        val receipt = (f.receive(item, "5", "kg", batch = "B1") as PostResult.Posted).receiptId!!
        val undone = f.id()
        val gone = (f.stock.receive(undone, ReceiveRequest(item, f.q("1"), "kg", UNASSIGNED_LOCATION_ID, "2026-12-22")) as PostResult.Posted).receiptId!!
        f.stock.reverse(f.id(), undone, "mistake")
        val counts = CountService(f.db, f.stock, f.clock)
        val session = counts.start(rack)
        assertEquals(listOf(receipt), f.db.counts().addable(session, item).map { it.id })
        assertFalse("an undone delivery never came", counts.addFound(session, gone))
        assertTrue(counts.addFound(session, receipt))
        assertFalse("only once", counts.addFound(session, receipt))
        val line = f.db.counts().lines(session).single()
        assertEquals(0L, line.expectedMicro); assertNull(line.countedMicro)
        assertTrue(counts.setCounted(line, f.q("2")))
        assertEquals(CountResult.Posted(1), counts.approve(session, f.id(), "count"))
        assertEquals(f.q("2"), f.total(item, rack)); assertEquals(f.q("7"), f.total(item))
        assertFalse("the count is closed", counts.addFound(session, receipt))
        checkLedger()
    }

    @Test fun anItemIsNeverLeftWithoutItsRefusedFirstStock() = runBlocking {
        val op = f.id(); val draft = ItemDraft("Eggs", baseUnit = "Nos")
        suspend fun add(quantity: String) = f.stock.addItem(op, f.master, draft) { ReceiveRequest(it, f.q(quantity), "Nos", UNASSIGNED_LOCATION_ID, "2026-12-22") }
        assertEquals(AddResult.BadStock(StockError.TooPrecise), add("1.5"))
        assertEquals("nothing is kept", 0, f.db.items().all().size)
        val added = add("6") as AddResult.Added
        assertEquals("a second tap adds nothing", added, add("6"))
        assertEquals(1, f.db.items().all().size); assertEquals(f.q("6"), f.total(added.itemId))
        assertEquals(AddResult.BadItem(MasterError.NAME_REQUIRED),
            f.stock.addItem(f.id(), f.master, draft.copy(name = " ")) { error("not asked") })
        checkLedger()
    }

    @Test fun reversalCannotBreakLaterStock() = runBlocking {
        val item = f.item()
        val op = f.id()
        f.stock.receive(op, ReceiveRequest(item, f.q("5"), "kg", UNASSIGNED_LOCATION_ID, "2026-12-22"))
        f.issue(item, "1", "kg")
        assertEquals(StockError.StockMovedSince, rejected(f.stock.reverse(f.id(), op, "mistake")))
        assertEquals(f.q("4"), f.total(item))
        checkLedger()
    }

    @Test fun lowStockBoundary() {
        val item = f.item(min = "5"); f.receive(item, "6", "kg")
        assertFalse(f.summary(item).isLow)
        f.issue(item, "1", "kg"); assertTrue(f.summary(item).isLow)
        f.issue(item, "5", "kg"); assertTrue(f.summary(item).isZero); assertFalse(f.summary(item).isLow)
    }

    @Test fun packetSerialsStayDistinct() {
        val item = f.item(pack = "2.5")
        assertTrue(f.receive(item, "2", "Packet", serials = listOf("P1", "P2")) is PostResult.Posted)
        assertEquals(2, f.rows(item).size)
        assertEquals(StockError.DuplicatePacket, rejected(f.receive(item, "1", "Packet", serials = listOf("p1"))))
        assertEquals(StockError.PacketMismatch, rejected(f.receive(item, "3", "Packet", serials = listOf("P9"))))
        checkLedger()
    }

    @Test fun countKeepsUncountedApartFromZeroAndRechecks() = runBlocking {
        val item = f.item()
        f.receive(item, "5", "kg", batch = "a"); f.receive(item, "3", "kg", batch = "b")
        val session = f.counts.start(UNASSIGNED_LOCATION_ID)
        suspend fun line(expected: String) = f.db.counts().lines(session).single { it.expectedMicro == f.q(expected) }
        f.counts.setCounted(line("5"), 0L)
        f.issue(item, "1", "kg")
        f.counts.setCounted(line("3"), f.q("3"))
        assertEquals(CountResult.Refreshed, f.counts.approve(session, f.id(), "count"))
        assertEquals(f.q("7"), f.total(item))
        val result = f.counts.approve(session, f.id(), "count")
        assertTrue(result is CountResult.Posted)
        assertEquals(CountResult.NotDraft, f.counts.approve(session, f.id(), "count"))
        checkLedger()
    }

    @Test fun ledgerRowsCannotBeChanged() = runBlocking {
        val item = f.item(); f.receive(item, "1", "kg")
        listOf("UPDATE movement SET qtyMicro = 5", "DELETE FROM movement", "DELETE FROM stock_op").forEach { sql ->
            assertTrue(sql, runCatching { f.db.openHelper.writableDatabase.execSQL(sql) }.isFailure)
        }
    }

    @Test fun usedItemKeepsUnitAndEditsAreAudited() = runBlocking {
        val item = f.item(); f.receive(item, "1", "kg")
        assertEquals(MasterResult.Failed(MasterError.UNIT_LOCKED), f.master.saveItem(ItemDraft("Rice", baseUnit = "g"), item))
        f.master.saveItem(ItemDraft("Rice", baseUnit = "kg"), item)
        assertTrue(f.db.master().audit(item).any { it.field == "name" })
    }

    /** Scenario E: a packet scanned twice counts once; other labels ask for a quantity. */
    @Test fun scanningDuringACountNeverCountsAPacketTwice() = kotlinx.coroutines.runBlocking {
        val item = f.item("Rice", "kg", pack = "2.5")
        val posted = f.stock.receive(f.id(), com.stockregister.app.stock.ReceiveRequest(
            item, f.q("2"), "Packet", com.stockregister.app.data.UNASSIGNED_LOCATION_ID, "2026-12-22", batch = "B", packetSerials = listOf("P1", "P2")))
        assertTrue(posted.toString(), posted is com.stockregister.app.stock.PostResult.Posted)
        val labels = com.stockregister.app.qr.Labels(f.db, f.clock)
        val row = f.db.stock().stock(item).first()
        val packet = labels.forTarget(com.stockregister.app.qr.LabelTarget.Packet(item, row.balance.receiptId, row.balance.packetKey)).label
        val batch = labels.forTarget(com.stockregister.app.qr.LabelTarget.Batch(item, "B")).label
        val count = f.counts.start(com.stockregister.app.data.UNASSIGNED_LOCATION_ID)
        assertTrue(f.counts.scan(count, packet) is com.stockregister.app.stock.CountService.Scan.Counted)
        assertEquals(com.stockregister.app.stock.CountService.Scan.AlreadyCounted, f.counts.scan(count, packet))
        assertTrue(f.counts.scan(count, batch) is com.stockregister.app.stock.CountService.Scan.EnterQuantity)
        assertEquals(1, f.db.counts().lines(count).count { it.countedMicro != null })
    }

    @Test fun itemWithStockCannotBeArchived() = kotlinx.coroutines.runBlocking {
        val item = f.item("Rice"); f.receive(item, "5", "kg")
        assertFalse(f.master.setArchived(item, true))
        f.issue(item, "5", "kg")
        assertTrue(f.master.setArchived(item, true))
        assertEquals(1, f.db.items().list("2026-12-22", "2027-01-21", "", "", "ARCHIVED", "NAME").size)
        assertEquals(0, f.db.items().list("2026-12-22", "2027-01-21", "", "", "ALL", "NAME").size)
    }

    /** The dialog itself is checked on an emulator: a text field in a dialog never goes idle under Robolectric. */
    @Test fun batchDetailsCanBeCorrectedWithoutTouchingStock() = kotlinx.coroutines.runBlocking {
        val item = f.item("Rice"); f.receive(item, "25", "kg", batch = "OLD")
        val r = f.db.stock().receipts(item).single()
        val bad = f.master.editReceipt(r.id, "", "", "NEW", "2026-12-01", "2026-11-01")
        assertTrue(bad is com.stockregister.app.data.MasterResult.Failed)
        assertEquals("OLD", f.db.stock().receipts(item).single().batch)
        f.master.editReceipt(r.id, "", "", "NEW", null, null)
        assertEquals("NEW", f.db.stock().receipts(item).single().batch)
        assertEquals(f.q("25"), f.total(item))
        assertTrue(f.db.master().audit(r.id).any { it.field == "batch" && it.oldValue == "OLD" })
    }

    private fun countLines(session: String) = runBlocking { f.db.counts().lines(session) }

    @Test fun countSeesStockThatArrivedOrChangedStatusAfterItBegan() = runBlocking {
        val item = f.item(); f.receive(item, "5", "kg", batch = "a")
        val session = f.counts.start(UNASSIGNED_LOCATION_ID)
        f.counts.setCounted(countLines(session).single(), f.q("5"))
        f.receive(item, "2", "kg", batch = "late")
        assertEquals(CountResult.Refreshed, f.counts.approve(session, f.id(), "count"))
        assertEquals(2, countLines(session).size)

        val first = f.rows(item).single { it.batch == "a" }
        f.stock.move(f.id(), MoveRequest(OpType.DAMAGE, item, listOf(Portion(Allocation.bucketOf(first), f.q("1"))), "kg", reason = "torn"))
        assertEquals(CountResult.Refreshed, f.counts.approve(session, f.id(), "count"))
        val lines = countLines(session)
        assertEquals(f.q("1"), lines.single { it.status == StockStatus.DAMAGED }.expectedMicro)
        // What was counted before the change does not describe the shelf any more.
        assertTrue(lines.filter { it.receiptId == first.balance.receiptId }.all { it.countedMicro == null })
        assertEquals(CountResult.Posted(0), f.counts.approve(session, f.id(), "count"))
        assertEquals(f.q("7"), f.total(item))
        checkLedger()
    }

    @Test fun typingIntoAnOldCountLineNeverRestoresItsOldExpectedQuantity() = runBlocking {
        val item = f.item(); f.receive(item, "5", "kg")
        val session = f.counts.start(UNASSIGNED_LOCATION_ID)
        val stale = countLines(session).single()
        f.counts.setCounted(stale, f.q("5"))
        f.issue(item, "1", "kg")
        assertEquals(CountResult.Refreshed, f.counts.approve(session, f.id(), "count"))
        assertTrue(f.counts.setCounted(stale, f.q("4")))
        assertEquals(f.q("4"), countLines(session).single().expectedMicro)
        assertEquals(CountResult.Posted(0), f.counts.approve(session, f.id(), "count"))
        assertFalse("a posted count is closed", f.counts.setCounted(stale, f.q("9")))
        checkLedger()
    }

    @Test fun stockComingBackReopensAnArchivedItem() = runBlocking {
        val item = f.item(); f.receive(item, "2", "kg")
        val op = f.id(); f.issue(item, "2", "kg", op)
        assertTrue(f.master.setArchived(item, true))
        assertTrue(f.stock.reverse(f.id(), op, "mistake") is PostResult.Posted)
        assertFalse(f.db.items().get(item)!!.archived)
        checkLedger()
    }

    @Test fun packetIdsCanBeUsedAgainAfterTheirReceiptIsReversed() = runBlocking {
        val item = f.item(pack = "2.5")
        val op = f.id()
        f.stock.receive(op, ReceiveRequest(item, f.q("1"), "Packet", UNASSIGNED_LOCATION_ID, "2026-12-22", packetSerials = listOf("P1")))
        assertTrue(f.stock.reverse(f.id(), op, "wrong") is PostResult.Posted)
        assertTrue(f.receive(item, "1", "Packet", serials = listOf("P1")) is PostResult.Posted)
        checkLedger()
    }

    @Test fun packSizeRaisesPrecisionAndHugeAmountsAreRefused() = runBlocking {
        val item = f.item(pack = "0.0125")
        assertTrue(f.receive(item, "1", "Packet") is PostResult.Posted)
        assertEquals(f.q("0.0125"), f.total(item))
        val drum = f.item("Drum", pack = "1000000")
        assertEquals(StockError.InvalidQuantity, rejected(f.receive(drum, "1000000", "Packet")))
        checkLedger()
    }

    /** "Automatic" and "all stock at" take only free stock that is not already at the destination. */
    @Test fun automaticTransferLeavesHeldExpiredAndDestinationStockAlone() = runBlocking {
        val item = f.item(); val store = f.location("Store 01")
        f.receive(item, "5", "kg", batch = "good")
        f.receive(item, "2", "kg", batch = "old", expiry = "2026-12-01")
        f.receive(item, "3", "kg", at = store, batch = "there")
        val rows = f.rows(item)
        fun taken(key: String) = com.stockregister.app.ui.stock.usable(OpType.TRANSFER, key, rows, store, f.clock.date).map { it.batch }
        assertEquals(listOf("good"), taken("auto"))
        assertEquals(listOf("good"), taken("loc:$UNASSIGNED_LOCATION_ID"))
        val old = rows.single { it.batch == "old" }
        assertEquals("expired stock moves only when chosen itself", listOf("old"), taken(com.stockregister.app.ui.stock.rowKey(old)))
        assertEquals(emptyList<String>(), taken("scan:batch:old"))
    }

    @Test fun heldStockIsNeverIssuedEvenWhenAskedForDirectly() = runBlocking {
        for (hold in listOf(OpType.QUARANTINE, OpType.DAMAGE)) {
            val item = f.item("Held $hold"); f.receive(item, "5", "kg")
            f.stock.move(f.id(), MoveRequest(hold, item, listOf(Portion(Allocation.bucketOf(f.rows(item).single()), f.q("5"))), "kg", reason = "wet"))
            val held = Portion(Allocation.bucketOf(f.rows(item).single()), f.q("1"))
            assertTrue(f.stock.move(f.id(), MoveRequest(OpType.ISSUE, item, listOf(held), "kg")) is PostResult.Rejected)
            assertEquals(f.q("5"), f.total(item))
        }
        checkLedger()
    }
}
