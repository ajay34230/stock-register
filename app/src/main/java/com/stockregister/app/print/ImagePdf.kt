package com.stockregister.app.print

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Minimal streaming PDF of full-page greyscale images. Used instead of PdfDocument so that pages look
 * the same on every phone (including Hindi shaping) and can be checked off the device.
 */
class ImagePdf(private val out: OutputStream) {
    private var position = 0L
    private val offsets = mutableMapOf<Int, Long>()
    private val pages = mutableListOf<Int>()
    private var next = 3 // 1 is the catalogue and 2 the page tree, both written last.

    private companion object {
        const val STRIP = 512
    }

    init {
        write("%PDF-1.4\n")
    }

    private fun write(bytes: ByteArray) {
        out.write(bytes)
        position += bytes.size
    }

    private fun write(text: String) = write(text.toByteArray(Charsets.US_ASCII))

    private fun obj(id: Int, body: String, stream: ByteArray? = null) {
        offsets[id] = position
        write("$id 0 obj\n$body\n")
        if (stream != null) {
            write("stream\n")
            write(stream)
            write("\nendstream\n")
        }
        write("endobj\n")
    }

    /** Asks [draw] for one strip at a time, so a large page never needs one large bitmap. */
    private fun compress(width: Int, height: Int, draw: (Int, Bitmap) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        val strip = Bitmap.createBitmap(width, minOf(STRIP, height), Bitmap.Config.ARGB_8888)
        val row = IntArray(width)
        val grey = ByteArray(width)
        DeflaterOutputStream(bytes, deflater).use { zip ->
            for (top in 0 until height step STRIP) {
                strip.eraseColor(Color.WHITE)
                draw(top, strip)
                for (y in 0 until minOf(STRIP, height - top)) {
                    strip.getPixels(row, 0, width, 0, y, width, 1)
                    for (x in row.indices) {
                        val p = row[x]
                        grey[x] = ((Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000).toByte()
                    }
                    zip.write(grey)
                }
            }
        }
        deflater.end()
        strip.recycle()
        return bytes.toByteArray()
    }

    /**
     * Page size in points (1/72 inch); the image fills it. [draw] receives the first pixel row of a white
     * strip and paints that part of the page.
     */
    fun addPage(widthPt: Float, heightPt: Float, widthPx: Int, heightPx: Int, draw: (Int, Bitmap) -> Unit) {
        val imageId = next++
        val contentId = next++
        val pageId = next++
        val data = compress(widthPx, heightPx, draw)
        obj(imageId, "<< /Type /XObject /Subtype /Image /Width $widthPx /Height $heightPx " +
            "/ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode /Length ${data.size} >>", data)
        val content = "q $widthPt 0 0 $heightPt 0 0 cm /Im0 Do Q".toByteArray(Charsets.US_ASCII)
        obj(contentId, "<< /Length ${content.size} >>", content)
        obj(pageId, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $widthPt $heightPt] " +
            "/Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>")
        pages += pageId
    }

    fun finish() {
        obj(2, "<< /Type /Pages /Count ${pages.size} /Kids [${pages.joinToString(" ") { "$it 0 R" }}] >>")
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        val xref = position
        write("xref\n0 $next\n0000000000 65535 f \n")
        for (id in 1 until next) write(offsets.getValue(id).toString().padStart(10, '0') + " 00000 n \n")
        write("trailer\n<< /Size $next /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }
}
