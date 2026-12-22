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

    private fun compress(bitmap: Bitmap): ByteArray {
        val bytes = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        DeflaterOutputStream(bytes, deflater).use { zip ->
            val row = IntArray(bitmap.width)
            val grey = ByteArray(bitmap.width)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (x in row.indices) {
                    val p = row[x]
                    grey[x] = ((Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000).toByte()
                }
                zip.write(grey)
            }
        }
        deflater.end()
        return bytes.toByteArray()
    }

    /** Page size in points (1/72 inch); the image is stretched to fill it. */
    fun addPage(widthPt: Float, heightPt: Float, image: Bitmap) {
        val imageId = next++
        val contentId = next++
        val pageId = next++
        val data = compress(image)
        obj(imageId, "<< /Type /XObject /Subtype /Image /Width ${image.width} /Height ${image.height} " +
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
