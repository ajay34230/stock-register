package com.stockregister.app.print

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream

object Output {
    private const val PT_PER_MM = 72f / 25.4f
    private const val DPI = 300f

    fun writePdf(renderer: LabelRenderer, labels: List<LabelSpec>, sheet: SheetSpec, out: OutputStream) {
        val first = labels.first()
        // Copies of each label follow one another.
        val all = labels.flatMap { label -> List(sheet.copies) { label } }
        val places = SheetLayout.place(first, sheet, all.size)
        require(places.isNotEmpty()) { "Label does not fit the page" }
        val pageW = sheet.page?.first ?: first.widthMm
        val pageH = sheet.page?.second ?: first.heightMm
        val perMm = DPI / 25.4f
        val bitmap = Bitmap.createBitmap((pageW * perMm).toInt(), (pageH * perMm).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pdf = ImagePdf(out)
        try {
            for (number in 0 until SheetLayout.pages(places)) {
                bitmap.eraseColor(Color.WHITE)
                places.forEachIndexed { i, p ->
                    if (p.page == number) renderer.draw(canvas, all[i], perMm, p.xMm, p.yMm)
                }
                pdf.addPage(pageW * PT_PER_MM, pageH * PT_PER_MM, bitmap)
            }
            pdf.finish()
        } finally {
            bitmap.recycle()
        }
    }

    /** Files handed to other apps live in one cache folder exposed through FileProvider. */
    fun shareFile(context: Context, name: String): File = File(context.cacheDir, "share").apply { mkdirs() }.resolve(name)

    fun share(context: Context, file: File, mime: String) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Hands a ready PDF to the Android print framework. [context] must be an activity. */
    fun print(context: Context, pdf: File, jobName: String) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(jobName, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel.isCanceled) return callback.onLayoutCancelled()
                callback.onLayoutFinished(
                    PrintDocumentInfo.Builder(pdf.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new,
                )
            }

            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out -> pdf.inputStream().use { it.copyTo(out) } }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: java.io.IOException) {
                    callback.onWriteFailed(e.message)
                }
            }
        }, null)
    }
}
