package com.stockregister.app.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.stockregister.app.core.Qty
import com.stockregister.app.print.ImagePdf
import java.io.OutputStream

/** A4 landscape table, one page image at a time so large ledgers stay within memory. */
object PdfTable {
    private const val DPI = 150f
    private const val PAGE_W = 842f
    private const val PAGE_H = 595f

    fun write(out: OutputStream, table: Table) {
        val scale = DPI / 72f
        val bitmap = Bitmap.createBitmap((PAGE_W * scale).toInt(), (PAGE_H * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val margin = 28f * scale
        val pad = 3f * scale
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 8f * scale }
        val head = TextPaint(body).apply { isFakeBoldText = true }
        val title = TextPaint(head).apply { textSize = 14f * scale }
        val line = Paint().apply { color = Color.LTGRAY; strokeWidth = scale * 0.6f }
        val usable = bitmap.width - 2 * margin
        val weights = table.columns.map { if (it.numeric) 1f else 1.6f }
        val widths = weights.map { usable * it / weights.sum() }
        val bottom = bitmap.height - margin - 12f * scale
        val pdf = ImagePdf(out)
        var page = 0
        var y = 0f

        fun layout(text: String, paint: TextPaint, width: Float, right: Boolean) =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, (width - 2 * pad).toInt().coerceAtLeast(1))
                .setAlignment(if (right) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

        fun drawRow(cells: List<StaticLayout>) {
            var x = margin
            val height = cells.maxOf { it.height } + 2 * pad
            cells.forEachIndexed { i, cell ->
                canvas.save()
                canvas.translate(x + pad, y + pad)
                cell.draw(canvas)
                canvas.restore()
                x += widths[i]
            }
            y += height
            canvas.drawLine(margin, y, margin + usable, y, line)
        }

        fun startPage() {
            page++
            bitmap.eraseColor(Color.WHITE)
            y = margin
            canvas.drawText(table.title, margin, y + title.textSize, title)
            y += title.textSize * 1.5f
            table.subtitle.forEach { canvas.drawText(it, margin, y + body.textSize, body); y += body.textSize * 1.4f }
            y += pad
            drawRow(table.columns.mapIndexed { i, c -> layout(c.title, head, widths[i], c.numeric) })
        }

        fun endPage() {
            canvas.drawText(page.toString(), bitmap.width - margin - body.measureText(page.toString()), bitmap.height - margin / 2, body)
            pdf.addPage(PAGE_W, PAGE_H, bitmap.width, bitmap.height) { top, strip ->
                Canvas(strip).drawBitmap(bitmap, 0f, -top.toFloat(), null)
            }
        }

        startPage()
        for (row in table.rows) {
            val cells = row.mapIndexed { i, cell ->
                val text = when (cell) { is Cell.Text -> cell.value; is Cell.Number -> Qty.format(cell.micro) }
                layout(text, body, widths[i], table.columns[i].numeric)
            }
            if (y + cells.maxOf { it.height } + 2 * pad > bottom) {
                endPage()
                startPage()
            }
            drawRow(cells)
        }
        endPage()
        pdf.finish()
        bitmap.recycle()
    }
}
