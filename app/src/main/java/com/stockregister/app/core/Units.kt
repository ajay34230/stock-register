package com.stockregister.app.core

enum class Dimension { COUNT, MASS, VOLUME, CUSTOM }

object Units {
    const val PACKET = "Packet"
    const val BOX = "Box"

    data class Builtin(val code: String, val dimension: Dimension, val allowsDecimal: Boolean)

    val builtins = listOf(
        Builtin("Nos", Dimension.COUNT, false),
        Builtin(PACKET, Dimension.COUNT, false),
        Builtin(BOX, Dimension.COUNT, false),
        Builtin("kg", Dimension.MASS, true),
        Builtin("g", Dimension.MASS, true),
        Builtin("L", Dimension.VOLUME, true),
        Builtin("mL", Dimension.VOLUME, true),
    )

    /** Size of one unit in the smallest unit of its dimension. */
    private val scale = mapOf("kg" to 1000L, "g" to 1L, "L" to 1000L, "mL" to 1L)
    private val family = mapOf("kg" to Dimension.MASS, "g" to Dimension.MASS, "L" to Dimension.VOLUME, "mL" to Dimension.VOLUME)

    /**
     * Base units (micro) contained in one [entered] unit, or null when no conversion exists.
     * [packMicro] and [boxMicro] are the item's confirmed packet and box sizes in base units.
     */
    fun factorMicro(entered: String, base: String, packMicro: Long?, boxMicro: Long? = null): Long? {
        if (entered == base) return Qty.ONE
        val from = family[entered]
        if (from != null && from == family[base]) return scale.getValue(entered) * Qty.ONE / scale.getValue(base)
        if (entered == PACKET) return packMicro?.takeIf { it > 0 }
        if (entered == BOX) return boxMicro?.takeIf { it > 0 }
        return null
    }

    fun defaultPrecision(dimension: Dimension, allowsDecimal: Boolean): Int = if (allowsDecimal) 3 else 0
}
