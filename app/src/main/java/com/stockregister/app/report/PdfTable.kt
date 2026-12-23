package com.stockregister.app.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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
                .setIncludePad(false).build()

        /** Nothing is cut: text taller than [room] continues in further pieces, one page each. */
        fun split(cells: List<StaticLayout>, room: Float): List<List<StaticLayout>> {
            val height = cells.maxOf { cell -> (0 until cell.lineCount).maxOf { cell.getLineBottom(it) - cell.getLineTop(it) } }
            val lines = ((room - 2 * pad) / height).toInt().coerceAtLeast(1)
            val pieces = (cells.maxOf { it.lineCount } + lines - 1) / lines
            if (pieces == 1) return listOf(cells)
            return List(pieces) { piece ->
                cells.mapIndexed { i, cell ->
                    val from = piece * lines
                    val to = minOf(from + lines, cell.lineCount)
                    val text = if (from >= to) "" else cell.text.substring(cell.getLineStart(from), cell.getLineEnd(to - 1))
                    layout(text, body, widths[i], table.columns[i].numeric)
                }
            }
        }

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
            (listOf(table.title to title) + table.subtitle.map { it to body }).forEach { (text, paint) ->
                val block = layout(text, paint, usable + 2 * pad, false)
                canvas.save()
                canvas.translate(margin, y)
                block.draw(canvas)
                canvas.restore()
                y += block.height + paint.textSize * 0.3f
            }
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
        val room = bottom - y
        for (row in table.rows) {
            val cells = row.mapIndexed { i, cell ->
                val text = when (cell) { is Cell.Text -> cell.value; is Cell.Number -> Qty.format(cell.micro) }
                layout(text, body, widths[i], table.columns[i].numeric)
            }
            split(cells, room).forEach { piece ->
                if (y + piece.maxOf { it.height } + 2 * pad > bottom) {
                    endPage()
                    startPage()
                }
                drawRow(piece)
            }
        }
        endPage()
        pdf.finish()
        bitmap.recycle()
    }
}
