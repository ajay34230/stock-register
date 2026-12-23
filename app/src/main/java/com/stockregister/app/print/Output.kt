package com.stockregister.app.print

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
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
import com.stockregister.app.R
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Output {
    private const val PT_PER_MM = 72f / 25.4f
    private const val DPI = 300f

    fun writePdf(renderer: LabelRenderer, labels: List<LabelSpec>, sheet: SheetSpec, out: OutputStream) {
        val first = labels.first()
        require(labels.all { it.widthMm == first.widthMm && it.heightMm == first.heightMm }) { "Labels differ in size" }
        // Copies of each label follow one another.
        val all = labels.flatMap { label -> List(sheet.copies) { label } }
        val places = SheetLayout.place(first, sheet, all.size)
        require(places.isNotEmpty()) { "Label does not fit the page" }
        val pageW = sheet.page?.first ?: first.widthMm
        val pageH = sheet.page?.second ?: first.heightMm
        val perMm = DPI / 25.4f
        val pdf = ImagePdf(out)
        for (onPage in places.withIndex().groupBy { it.value.page }.toSortedMap().values) {
            pdf.addPage(pageW * PT_PER_MM, pageH * PT_PER_MM, (pageW * perMm).toInt(), (pageH * perMm).toInt()) { top, strip ->
                val canvas = Canvas(strip)
                canvas.translate(0f, -top.toFloat())
                val from = top / perMm
                val to = (top + strip.height) / perMm
                onPage.forEach { (i, p) ->
                    if (p.yMm <= to && p.yMm + first.heightMm >= from) renderer.draw(canvas, all[i], perMm, p.xMm, p.yMm)
                }
            }
        }
        pdf.finish()
    }

    private const val KEEP_MS = 24 * 60 * 60 * 1000L

    /**
     * Files handed to other apps live in one cache folder exposed through FileProvider. Every job gets a folder of
     * its own, because another app may still be reading the last file; folders older than a day are removed.
     */
    fun shareFile(context: Context, name: String): File {
        val root = File(context.cacheDir, "share")
        val limit = System.currentTimeMillis() - KEEP_MS
        root.listFiles().orEmpty().filter { it.lastModified() < limit }.forEach { it.deleteRecursively() }
        return File(root, UUID.randomUUID().toString()).apply { mkdirs() }.resolve(name)
    }

    fun share(context: Context, file: File, mime: String) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** True when the paper is the PDF page, either way round, within 1 mm. */
    fun samePaper(media: PrintAttributes.MediaSize, page: Pair<Float, Float>): Boolean {
        val paper = listOf(media.widthMils, media.heightMils).map { it * 25.4f / 1000 }.sorted()
        return paper.zip(page.toList().sorted()).all { (a, b) -> kotlin.math.abs(a - b) <= 1f }
    }

    /** Copies until done; false when [cancelled] turned true first. */
    fun copy(input: InputStream, out: OutputStream, cancelled: () -> Boolean): Boolean {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            if (cancelled()) return false
            val count = input.read(buffer)
            if (count < 0) return true
            out.write(buffer, 0, count)
        }
    }

    /** Hands a ready PDF to the Android print framework. [context] must be an activity. */
    fun print(context: Context, pdf: File, jobName: String, sheet: SheetSpec, label: LabelSpec, pages: Int) {
        // Ask for the exact paper so the printer does not rescale the labels.
        val (w, h) = sheet.page ?: (label.widthMm to label.heightMm)
        fun mils(mm: Float) = Math.round(mm / 25.4f * 1000)
        val media = listOf(
            PrintAttributes.MediaSize.ISO_A3, PrintAttributes.MediaSize.ISO_A4, PrintAttributes.MediaSize.ISO_A5,
            PrintAttributes.MediaSize.ISO_A6, PrintAttributes.MediaSize.NA_LETTER, PrintAttributes.MediaSize.NA_LEGAL,
            PrintAttributes.MediaSize.NA_INDEX_4X6,
        ).flatMap { listOf(it, it.asLandscape()) }.firstOrNull {
            // Standard sizes are rounded differently by different makers; 1 mm is close enough to be the same paper.
            kotlin.math.abs(it.widthMils - mils(w)) < 40 && kotlin.math.abs(it.heightMils - mils(h)) < 40
        } ?: PrintAttributes.MediaSize("custom", "Custom", mils(w), mils(h))
        val attributes = PrintAttributes.Builder().setMediaSize(media).setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME).build()
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(jobName, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel.isCanceled) return callback.onLayoutCancelled()
                // On other paper the labels would be scaled or cut.
                if (new.mediaSize?.let { samePaper(it, w to h) } == false) {
                    return callback.onLayoutFailed(context.getString(R.string.err_print_paper, Math.round(w), Math.round(h)))
                }
                callback.onLayoutFinished(
                    PrintDocumentInfo.Builder(pdf.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new,
                )
            }

            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
                CoroutineScope(Dispatchers.Main).launch {
                    val done = withContext(Dispatchers.IO) {
                        runCatching {
                            ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                                pdf.inputStream().use { copy(it, out) { cancel.isCanceled } }
                            }
                        }
                    }
                    when {
                        cancel.isCanceled || done.getOrNull() == false -> callback.onWriteCancelled()
                        done.isSuccess -> callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        else -> callback.onWriteFailed(context.getString(R.string.err_print))
                    }
                }
            }
        }, attributes)
    }
}
