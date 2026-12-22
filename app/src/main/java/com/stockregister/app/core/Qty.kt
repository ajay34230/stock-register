package com.stockregister.app.core

import java.math.BigDecimal
import java.math.BigInteger

/** Exact quantities as Long micro-units (6 decimal places). Never converted through Double. */
object Qty {
    const val SCALE = 6
    const val ONE = 1_000_000L
    const val MAX_ENTRY = 1_000_000_000L * ONE

    private val NUMBER = Regex("""\d{1,10}(\.\d*)?|\.\d+""")

    /** Parses a non-negative entry. Returns null if it is not a number, too large or finer than [precision]. */
    fun parse(text: String, precision: Int = SCALE): Long? {
        val ascii = text.trim().map { if (it in '०'..'९') '0' + (it - '०') else it }.joinToString("")
        if (!NUMBER.matches(ascii)) return null
        val value = BigDecimal(ascii).stripTrailingZeros()
        if (value.scale() > precision.coerceIn(0, SCALE)) return null
        val micro = value.movePointRight(SCALE)
        if (micro > BigDecimal.valueOf(MAX_ENTRY)) return null
        return micro.longValueExact()
    }

    fun format(micro: Long): String {
        if (micro == 0L) return "0"
        return BigDecimal.valueOf(micro, SCALE).stripTrailingZeros().toPlainString()
    }

    fun fitsPrecision(micro: Long, precision: Int): Boolean {
        var step = 1L
        repeat(SCALE - precision.coerceIn(0, SCALE)) { step *= 10 }
        return micro % step == 0L
    }

    /** entered × factor ÷ 1e6, or null when the result is not exact or does not fit. */
    fun convert(enteredMicro: Long, factorMicro: Long): Long? {
        val (q, r) = BigInteger.valueOf(enteredMicro).multiply(BigInteger.valueOf(factorMicro))
            .divideAndRemainder(BigInteger.valueOf(ONE))
        return if (r.signum() == 0 && q.bitLength() < 63) q.toLong() else null
    }

    /** Reverse of [convert]: base quantity expressed in the entered unit, or null if not exact. */
    fun unconvert(baseMicro: Long, factorMicro: Long): Long? {
        if (factorMicro <= 0) return null
        val (q, r) = BigInteger.valueOf(baseMicro).multiply(BigInteger.valueOf(ONE))
            .divideAndRemainder(BigInteger.valueOf(factorMicro))
        return if (r.signum() == 0 && q.bitLength() < 63) q.toLong() else null
    }
}
