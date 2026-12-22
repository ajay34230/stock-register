package com.stockregister.app.print

import java.io.ByteArrayOutputStream

/** Black-and-white raster: true means print a dot. */
class Raster(val width: Int, val height: Int, private val dots: BooleanArray) {
    operator fun get(x: Int, y: Int) = dots[y * width + x]

    fun packed(invert: Boolean): ByteArray {
        val stride = (width + 7) / 8
        val out = ByteArray(stride * height)
        for (y in 0 until height) for (x in 0 until stride * 8) {
            val dot = x < width && get(x, y)
            if (dot != invert) out[y * stride + x / 8] = (out[y * stride + x / 8].toInt() or (0x80 shr (x % 8))).toByte()
        }
        return out
    }
}

/** Command builders for the two common Bluetooth printer families. Not verified on physical hardware. */
object PrinterCommands {
    /** TSPL (most label printers). A 0 bit prints in BITMAP data. */
    fun tspl(raster: Raster, widthMm: Float, heightMm: Float, copies: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun line(text: String) = out.write("$text\r\n".toByteArray(Charsets.US_ASCII))
        line("SIZE $widthMm mm,$heightMm mm")
        line("GAP 2 mm,0 mm")
        line("CLS")
        out.write("BITMAP 0,0,${(raster.width + 7) / 8},${raster.height},0,".toByteArray(Charsets.US_ASCII))
        out.write(raster.packed(invert = true))
        line("")
        line("PRINT 1,$copies")
        return out.toByteArray()
    }

    /** ESC/POS raster (receipt printers), sent in bands to suit small buffers. */
    fun escPos(raster: Raster, copies: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val stride = (raster.width + 7) / 8
        val data = raster.packed(invert = false)
        out.write(byteArrayOf(0x1B, 0x40))
        repeat(copies) {
            var y = 0
            while (y < raster.height) {
                val band = minOf(128, raster.height - y)
                out.write(byteArrayOf(0x1D, 0x76, 0x30, 0, (stride and 0xFF).toByte(), (stride shr 8).toByte(), (band and 0xFF).toByte(), (band shr 8).toByte()))
                out.write(data, y * stride, band * stride)
                y += band
            }
            out.write(byteArrayOf(0x1B, 0x64, 4))
        }
        return out.toByteArray()
    }
}
