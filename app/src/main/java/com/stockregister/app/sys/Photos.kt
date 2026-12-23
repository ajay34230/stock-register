package com.stockregister.app.sys

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID

/** Item photos are copied into app-private storage and scaled down. */
object Photos {
    private const val MAX_SIDE = 1024

    fun dir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }
    fun file(context: Context, name: String) = File(dir(context), File(name).name)

    /** Returns the stored file name, or null if the image cannot be read or saved. */
    fun import(context: Context, uri: Uri): String? = runCatching {
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val side = maxOf(info.size.width, info.size.height)
                if (side > MAX_SIDE) {
                    decoder.setTargetSize(info.size.width * MAX_SIDE / side, info.size.height * MAX_SIDE / side)
                }
            }
        } else {
            decodeLegacy(context, uri)
        }
        val name = "${UUID.randomUUID()}.jpg"
        file(context, name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it))
            it.fd.sync()
        }
        name
    }.getOrNull()

    private fun decodeLegacy(context: Context, uri: Uri): Bitmap {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, options)!! }
        val rotation = context.contentResolver.openInputStream(uri)!!.use {
            androidx.exifinterface.media.ExifInterface(it).rotationDegrees
        }
        if (rotation == 0) return bitmap
        val matrix = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
