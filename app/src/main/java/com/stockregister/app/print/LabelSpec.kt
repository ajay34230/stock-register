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

/** Paper choices in millimetres, portrait. ROLL is one label per page; CUSTOM takes the user's own size. */
enum class Paper(val label: String, val widthMm: Float, val heightMm: Float) {
    A4("A4", 210f, 297f), A3("A3", 297f, 420f), A5("A5", 148f, 210f), A6("A6", 105f, 148f),
    LETTER("Letter", 215.9f, 279.4f), LEGAL("Legal", 215.9f, 355.6f), PHOTO_4X6("4 × 6 in", 101.6f, 152.4f),
    CUSTOM("", 0f, 0f), ROLL("", 0f, 0f);

    companion object {
        const val MIN_MM = 20f
        const val MAX_MM = 1189f
    }
}

data class Placement(val page: Int, val xMm: Float, val yMm: Float)

object SheetLayout {
    fun columns(label: LabelSpec, sheet: SheetSpec): Int = fit(sheet.page?.first, label.widthMm, sheet)
    fun rows(label: LabelSpec, sheet: SheetSpec): Int = fit(sheet.page?.second, label.heightMm, sheet)

    /** Labels on one page, 0 when not even one fits. */
    fun perPage(widthMm: Float, heightMm: Float, sheet: SheetSpec): Int =
        fit(sheet.page?.first, widthMm, sheet) * fit(sheet.page?.second, heightMm, sheet)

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

    /** Pages needed for [count] labels, without placing each one; 0 when the label does not fit. */
    fun pages(label: LabelSpec, sheet: SheetSpec, count: Int): Int {
        val perPage = perPage(label.widthMm, label.heightMm, sheet)
        if (sheet.page == null || perPage == 0) return if (perPage == 0) 0 else count
        return (sheet.startPosition.coerceIn(0, perPage - 1) + count + perPage - 1) / perPage
    }

    fun pages(placements: List<Placement>) = (placements.maxOfOrNull { it.page } ?: -1) + 1
}
