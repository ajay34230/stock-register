package com.stockregister.app.stock

import com.stockregister.app.data.AppDatabase
import com.stockregister.app.data.BucketTotal

/** Checks every cached balance against the ledger. Returns the number of differing buckets. */
object Reconciler {
    suspend fun mismatches(db: AppDatabase): Int {
        val ledger = db.stock().ledgerTotals().toSet()
        val cached = db.stock().allBalances()
            .map { BucketTotal(it.receiptId, it.locationId, it.packetKey, it.status, it.qtyMicro) }.toSet()
        return ((ledger - cached) + (cached - ledger)).map { listOf(it.receiptId, it.locationId, it.packetKey, it.status) }.toSet().size
    }
}
