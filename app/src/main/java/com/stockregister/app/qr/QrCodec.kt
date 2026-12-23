package com.stockregister.app.qr

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Square module grid without the quiet zone. */
class QrMatrix(val size: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int) = dark[y * size + x]
}

object QrCodec {
    const val QUIET = 4

    /**
     * About one code in thirty has data that looks like a corner mark, which this reader and others then miss.
     * Another of the eight standard masks gives the same text a different pattern, so the first readable one is used.
     */
    fun encode(text: String): QrMatrix {
        val usual = encode(text, null)
        if (readable(usual, text)) return usual
        return (0..7).asSequence().map { encode(text, it) }.firstOrNull { readable(it, text) } ?: usual
    }

    private fun encode(text: String, mask: Int?): QrMatrix {
        val hints = mutableMapOf<EncodeHintType, Any>()
        // ECI is added only when needed, for the widest reader support.
        if (text.any { it.code > 127 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        if (mask != null) hints[EncodeHintType.QR_MASK_PATTERN] = mask
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix
        val size = matrix.width
        return QrMatrix(size, BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 })
    }

    /** Reads the code back from a small sharp picture of it. */
    private fun readable(code: QrMatrix, text: String): Boolean {
        val dots = 4
        val side = (code.size + 2 * QUIET) * dots
        val pixels = IntArray(side * side) {
            val x = it % side / dots - QUIET
            val y = it / side / dots - QUIET
            if (x in 0 until code.size && y in 0 until code.size && code[x, y]) 0 else 0xFFFFFF
        }
        return decode(pixels, side, side) == text
    }

    private val decodeHints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    private fun read(source: LuminanceSource): String? {
        for (candidate in listOf(source, source.invert())) {
            val result = runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(candidate)), decodeHints) }.getOrNull()
            if (result != null) return result.text
        }
        return null
    }

    fun decode(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return decode(pixels, bitmap.width, bitmap.height)
    }

    /** RGB pixels, row by row. */
    fun decode(pixels: IntArray, width: Int, height: Int): String? = read(RGBLuminanceSource(width, height, pixels))

    /** Camera luminance plane; [rowStride] may exceed the visible width. */
    fun decodeLuminance(data: ByteArray, rowStride: Int, width: Int, height: Int): String? =
        read(PlanarYUVLuminanceSource(data, rowStride, height, 0, 0, width, height, false))
}
