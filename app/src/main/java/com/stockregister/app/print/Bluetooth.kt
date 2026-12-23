package com.stockregister.app.print

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.core.content.ContextCompat
import com.stockregister.app.qr.QrCodec
import java.util.UUID

data class PairedPrinter(val name: String, val address: String)

/** Sends to an already paired printer over the classic serial profile. Printing never touches stock. */
object BluetoothPrinter {
    private val SERIAL = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    fun needsPermission(context: Context) = Build.VERSION.SDK_INT >= 31 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun paired(context: Context): List<PairedPrinter> {
        if (needsPermission(context)) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return adapter.bondedDevices.orEmpty().map { PairedPrinter(it.name ?: it.address, it.address) }.sortedBy { it.name }
    }

    /** Blocking; call off the main thread. Throws IOException when the printer cannot be reached. */
    @SuppressLint("MissingPermission")
    fun send(context: Context, address: String, data: Sequence<ByteArray>) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw java.io.IOException("No Bluetooth")
        adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(SERIAL).use { socket ->
            socket.connect()
            data.forEach { socket.outputStream.write(it) }
            socket.outputStream.flush()
            Thread.sleep(500)
        }
    }

    const val DPI = 203
    /** Wider or longer than any label printer takes; also keeps the picture small enough for memory. */
    const val MAX_WIDTH_MM = 216f
    const val MAX_HEIGHT_MM = 600f

    /** The dots a printer gets for one label, or null when a reader could not read them back. */
    fun checkedRaster(renderer: LabelRenderer, label: LabelSpec): Raster? {
        if (label.widthMm > MAX_WIDTH_MM || label.heightMm > MAX_HEIGHT_MM) return null
        val (bitmap, report) = renderer.bitmap(label, DPI)
        val raster = raster(bitmap)
        bitmap.recycle()
        val pixels = IntArray(raster.width * raster.height) { if (raster[it % raster.width, it / raster.width]) Color.BLACK else Color.WHITE }
        val readable = report.density != Density.TOO_DENSE && QrCodec.decode(pixels, raster.width, raster.height) == label.payload
        return raster.takeIf { readable }
    }

    fun raster(bitmap: Bitmap): Raster {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return Raster(bitmap.width, bitmap.height, BooleanArray(pixels.size) {
            val p = pixels[it]
            (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000 < 128
        })
    }
}
