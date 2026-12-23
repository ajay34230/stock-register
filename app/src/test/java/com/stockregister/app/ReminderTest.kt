package com.stockregister.app

import android.app.NotificationChannel
import android.app.NotificationManager
import com.stockregister.app.sys.Reminders
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderTest {
    private val f = Fixture()
    @After fun close() = f.db.close()

    private fun due(day: String) = runBlocking {
        Reminders.due(f.db, LocalDate.parse(day), setOf(30, 7, 1), true, 0).also { Reminders.record(f.db, it) }
    }

    @Test fun eachWindowAndLowSpellIsReportedOnce() {
        val item = f.item("Curd", "L")
        f.receive(item, "10", "L", expiry = "2027-01-15")
        assertEquals(1, due("2026-12-22").expiring.size)
        assertEquals(0, due("2026-12-23").expiring.size)
        assertEquals(1, due("2027-01-10").expiring.size)
        assertEquals(0, due("2027-01-10").expiring.size)
        assertEquals(1, due("2027-01-16").expiring.size)
        assertEquals(0, due("2027-01-17").expiring.size)

        val milk = f.item("Milk", "L", min = "5")
        f.receive(milk, "10", "L")
        f.issue(milk, "6", "L")
        assertTrue("Milk" in due("2026-12-22").low)
        assertFalse("Milk" in due("2026-12-22").low)
        f.receive(milk, "20", "L")
        due("2026-12-22")
        f.issue(milk, "20", "L")
        assertTrue("Milk" in due("2026-12-22").low)
    }

    @Test fun aCorrectedExpiryDateIsRemindedAgain() = runBlocking {
        val item = f.item("Curd", "L")
        f.receive(item, "10", "L", expiry = "2026-12-23")
        assertEquals(1, due("2026-12-22").expiring.size)
        val r = f.db.stock().receipts(item).single()
        f.master.editReceipt(r.id, "", "", "", null, "2027-06-23")
        assertEquals(0, due("2026-12-22").expiring.size)
        assertEquals(1, due("2027-06-22").expiring.size)
    }

    @Test fun deniedPermissionSendsNothingAndMarksNothing() = runBlocking {
        val item = f.item("Milk", "L")
        f.receive(item, "1", "L", expiry = "2026-12-23")
        assertFalse(Reminders.run(f.context, f.db, LocalDate.parse("2026-12-22")))
        shadowOf(f.context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(Reminders.run(f.context, f.db, LocalDate.parse("2026-12-22")))
        val manager = f.context.getSystemService(android.app.NotificationManager::class.java)
        assertEquals(1, shadowOf(manager).size())
    }

    private val manager get() = f.context.getSystemService(NotificationManager::class.java)
    private fun run(day: String) = runBlocking { Reminders.run(f.context, f.db, LocalDate.parse(day)) }
    private fun grant() = shadowOf(f.context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

    @Test fun notificationsTurnedOffMarkNothing() {
        f.receive(f.item("Milk", "L"), "1", "L", expiry = "2026-12-23")
        grant()
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(run("2026-12-22"))
        assertEquals(0, shadowOf(manager).size())
        shadowOf(manager).setNotificationsEnabled(true)
        assertTrue(run("2026-12-22"))
        assertEquals(1, shadowOf(manager).size())
    }

    @Test fun blockedChannelMarksNothing() {
        f.receive(f.item("Milk", "L"), "1", "L", expiry = "2026-12-23")
        grant()
        manager.createNotificationChannel(NotificationChannel("stock", "x", NotificationManager.IMPORTANCE_NONE))
        assertFalse(Reminders.allowed(f.context))
        assertFalse(run("2026-12-22"))
        manager.deleteNotificationChannel("stock")
        assertTrue(run("2026-12-22"))
    }

    /** Skipped days report only the window reached; a date set back repeats nothing. */
    @Test fun dateChangesReportEachWindowOnce() {
        f.receive(f.item("Milk", "L"), "1", "L", expiry = "2027-01-20")
        assertEquals(1, due("2026-12-22").expiring.size)
        assertEquals(1, due("2027-01-19").expiring.size)
        assertEquals(0, due("2027-01-18").marks.count { it.threshold == 1 })
        assertEquals(0, due("2026-12-22").expiring.size)
        // Valid through its expiry date, expired the day after.
        assertEquals(0, due("2027-01-20").expiring.size)
        assertEquals(1, due("2027-01-21").expiring.size)
    }

    /** Stock that was issued or thrown away is no longer reminded, without any extra step. */
    @Test fun usedUpStockIsNotReminded() {
        val item = f.item("Milk", "L", min = "2")
        f.receive(item, "5", "L", expiry = "2026-12-23")
        f.issue(item, "5", "L")
        val due = due("2026-12-22")
        assertEquals(emptyList<String>(), due.expiring)
        assertEquals(listOf("Milk"), due.low)
        assertEquals(emptyList<String>(), due("2026-12-22").low)
    }
}
