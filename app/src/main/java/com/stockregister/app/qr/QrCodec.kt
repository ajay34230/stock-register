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

    fun encode(text: String): QrMatrix {
        val hints = mutableMapOf<EncodeHintType, Any>()
        // ECI is added only when needed, for the widest reader support.
        if (text.any { it.code > 127 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix
        val size = matrix.width
        return QrMatrix(size, BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 })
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
        return read(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    }

    /** Camera luminance plane; [rowStride] may exceed the visible width. */
    fun decodeLuminance(data: ByteArray, rowStride: Int, width: Int, height: Int): String? =
        read(PlanarYUVLuminanceSource(data, rowStride, height, 0, 0, width, height, false))
}
