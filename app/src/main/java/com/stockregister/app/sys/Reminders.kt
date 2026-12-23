package com.stockregister.app.sys

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.stockregister.app.MainActivity
import com.stockregister.app.R
import com.stockregister.app.StockApp
import com.stockregister.app.data.AlertState
import com.stockregister.app.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Lines to show: stock newly inside an expiry window, and items newly low. */
data class Due(val expiring: List<String>, val low: List<String>, val marks: List<AlertState> = emptyList())

object Reminders {
    const val ENABLED = "remind"
    const val DAYS = "remind_days"
    const val LOW = "remind_low"
    val choices = listOf(30, 15, 7, 1)
    private const val JOB = 1
    private const val CHANNEL = "stock"

    fun days(value: String?): Set<Int> = value?.split(',')?.mapNotNull { it.toIntOrNull() }?.toSet() ?: choices.toSet()

    /**
     * Each stock entry is reported once per window it enters, and once when it expires. An item is
     * reported once per spell of being low. Nothing is marked as reported until [record] is called.
     */
    suspend fun due(db: AppDatabase, today: LocalDate, days: Set<Int>, low: Boolean, now: Long): Due {
        val master = db.master()
        val expiring = mutableListOf<String>()
        val marks = mutableListOf<AlertState>()
        val stock = db.stock().allStock().filter { it.balance.qtyMicro > 0 && it.expiryDate != null }.distinctBy { it.balance.receiptId }
        val items = db.items().all().associateBy { it.id }
        for (row in stock) {
            val left = ChronoUnit.DAYS.between(today, LocalDate.parse(row.expiryDate!!))
            val window = if (left < 0) 0 else days.filter { it >= left }.minOrNull() ?: continue
            if (master.alertShown(row.balance.receiptId, "expiry", window) > 0) continue
            marks += AlertState(row.balance.receiptId, "expiry", window, now)
            expiring += listOfNotNull(items[row.balance.itemId]?.name, row.batch.ifEmpty { null }, row.expiryDate).joinToString(" · ")
        }
        val lowNames = mutableListOf<String>()
        if (low) {
            for (summary in db.items().list(today.toString(), today.toString(), "", "", "ALL", "NAME")) {
                val id = summary.item.id
                if (!summary.isLow && !(summary.isZero && summary.item.minMicro > 0)) {
                    master.clearAlert(id, "low")
                } else if (master.alertShown(id, "low", 0) == 0) {
                    marks += AlertState(id, "low", 0, now)
                    lowNames += summary.item.name
                }
            }
        }
        return Due(expiring, lowNames, marks)
    }

    suspend fun record(db: AppDatabase, due: Due) = due.marks.forEach { db.master().putAlert(it) }

    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            context.getSystemService(NotificationManager::class.java).let {
                it.areNotificationsEnabled() && it.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
            }

    @SuppressLint("MissingPermission")
    fun notify(context: Context, due: Due) {
        if (!allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.set_reminders), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun post(id: Int, title: Int, lines: List<String>) {
            if (lines.isEmpty()) return
            val more = if (lines.size > 5) "\n" + context.getString(R.string.rem_more, lines.size - 5) else ""
            manager.notify(
                id,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_warning)
                    .setContentTitle(context.getString(title))
                    .setContentText(lines.first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(lines.take(5).joinToString("\n") + more))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
        post(1, R.string.rem_expiry_title, due.expiring)
        post(2, R.string.rem_low_title, due.low)
    }

    /** Returns false when there was nothing new. Nothing is marked as shown if it cannot be shown. */
    suspend fun run(context: Context, db: AppDatabase, today: LocalDate): Boolean {
        if (!allowed(context)) return false
        val master = db.master()
        val due = due(db, today, days(master.setting(DAYS)), master.setting(LOW) != "off", System.currentTimeMillis())
        notify(context, due)
        record(db, due)
        return due.expiring.isNotEmpty() || due.low.isNotEmpty()
    }

    fun schedule(context: Context, enabled: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!enabled) return scheduler.cancel(JOB)
        if (scheduler.getPendingJob(JOB) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB, ComponentName(context, ReminderJob::class.java))
                .setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setPersisted(true)
                .build(),
        )
    }
}

class ReminderJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val graph = (application as StockApp).graph
        CoroutineScope(Dispatchers.IO).launch {
            val failed = com.stockregister.app.port.Backup.restoring || runCatching {
                if (graph.db.master().setting(Reminders.ENABLED) == "on") Reminders.run(applicationContext, graph.db, graph.clock.today())
            }.isFailure
            jobFinished(params, failed)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
