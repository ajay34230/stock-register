package com.stockregister.app.print

/** One line printed beside or below the code. */
data class PrintLine(val label: String, val value: String)

data class LabelSpec(
    val widthMm: Float,
    val heightMm: Float,
    val title: String,
    val lines: List<PrintLine>,
    val payload: String,
    val fontPt: Float = 8f,
    val logoPath: String? = null,
)

/** Label size and how labels are placed on paper. A null page means one label per page (thermal roll). */
data class SheetSpec(
    val page: Pair<Float, Float>? = 210f to 297f,
    val marginMm: Float = 8f,
    val gapMm: Float = 3f,
    val copies: Int = 1,
    val startPosition: Int = 0,
)

data class Placement(val page: Int, val xMm: Float, val yMm: Float)

object SheetLayout {
    fun columns(label: LabelSpec, sheet: SheetSpec): Int = fit(sheet.page?.first, label.widthMm, sheet)
    fun rows(label: LabelSpec, sheet: SheetSpec): Int = fit(sheet.page?.second, label.heightMm, sheet)

    private fun fit(page: Float?, size: Float, sheet: SheetSpec): Int {
        if (page == null) return 1
        // A small tolerance keeps exact sheet stock (for example 2 × 105 mm) from losing a column to rounding.
        return ((page - 2 * sheet.marginMm + sheet.gapMm + 0.01f) / (size + sheet.gapMm)).toInt().coerceAtLeast(0)
    }

    /** Position of every copy, or empty when the label does not fit the page. */
    fun place(label: LabelSpec, sheet: SheetSpec, count: Int = sheet.copies): List<Placement> {
        if (sheet.page == null) return List(count) { Placement(it, 0f, 0f) }
        val cols = columns(label, sheet)
        val rows = rows(label, sheet)
        if (cols == 0 || rows == 0) return emptyList()
        val perPage = cols * rows
        val start = sheet.startPosition.coerceIn(0, perPage - 1)
        return List(count) { i ->
            val slot = start + i
            val cell = slot % perPage
            Placement(
                slot / perPage,
                sheet.marginMm + (cell % cols) * (label.widthMm + sheet.gapMm),
                sheet.marginMm + (cell / cols) * (label.heightMm + sheet.gapMm),
            )
        }
    }

    fun pages(placements: List<Placement>) = (placements.maxOfOrNull { it.page } ?: -1) + 1
}
