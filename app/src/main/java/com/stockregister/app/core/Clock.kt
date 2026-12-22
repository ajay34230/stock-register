package com.stockregister.app.core

import java.time.LocalDate

interface AppClock {
    fun today(): LocalDate
    fun now(): Long

    object System : AppClock {
        override fun today(): LocalDate = LocalDate.now()
        override fun now(): Long = java.lang.System.currentTimeMillis()
    }
}

/** A batch is valid through its expiry date. Dates are ISO yyyy-MM-dd local calendar dates. */
fun isExpired(expiry: String?, today: LocalDate): Boolean = expiry != null && expiry < today.toString()

fun isIsoDate(text: String): Boolean =
    Regex("""\d{4}-\d{2}-\d{2}""").matches(text) && runCatching { LocalDate.parse(text) }.isSuccess
