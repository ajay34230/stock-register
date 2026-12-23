package com.stockregister.app.print

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.stockregister.app.R
import com.stockregister.app.qr.QrCodec
import kotlin.math.floor
import kotlin.math.sqrt

enum class Density { OK, DENSE, TOO_DENSE }

data class RenderReport(val moduleMm: Float, val density: Density, val clipped: Boolean)

/**
 * Draws one label. The canvas is in device units; [unitsPerMm] maps millimetres onto them, so the same
 * code serves PNG (dots) and PDF (points).
 */
class LabelRenderer(private val context: Context) {
    companion object {
        const val PREVIEW_PIXELS = 2_000_000
        const val MAX_PIXELS = 16_000_000
    }

    private val regularFace by lazy { typeface(false) }
    private val boldFace by lazy { typeface(true) }

    /** Copies of one label share a payload and a page is drawn in strips, so the last pages' codes are kept. */
    private val codes = object : LinkedHashMap<String, com.stockregister.app.qr.QrMatrix>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.stockregister.app.qr.QrMatrix>?) = size > 256
    }
    private fun code(payload: String) = synchronized(codes) { codes.getOrPut(payload) { QrCodec.encode(payload) } }

    private fun typeface(bold: Boolean): Typeface {
        val latin = ResourcesCompat.getFont(context, if (bold) R.font.noto_sans_bold else R.font.noto_sans_regular)!!
        if (android.os.Build.VERSION.SDK_INT < 29) return latin
        val devanagari = if (bold) R.font.noto_devanagari_bold else R.font.noto_devanagari_regular
        return runCatching {
            Typeface.CustomFallbackBuilder(
                android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(context.resources,
                    if (bold) R.font.noto_sans_bold else R.font.noto_sans_regular).build()).build(),
            ).addCustomFallback(
                android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(context.resources, devanagari).build()).build(),
            ).build()
        }.getOrDefault(latin)
    }

    private data class Geometry(val qrX: Float, val qrY: Float, val qrBox: Float, val textX: Float, val textY: Float, val textW: Float, val textH: Float)

    /** Wide labels put text beside the code; others put it underneath. All values in millimetres. */
    private fun geometry(spec: LabelSpec): Geometry {
        val pad = 1.5f
        val w = spec.widthMm - 2 * pad
        val h = spec.heightMm - 2 * pad
        return if (spec.widthMm >= spec.heightMm * 1.3f) {
            val box = minOf(h, w * 0.55f)
            Geometry(pad, pad + (h - box) / 2, box, pad + box + 1f, pad, w - box - 1f, h)
        } else {
            val box = minOf(w, h * 0.68f)
            Geometry(pad + (w - box) / 2, pad, box, pad, pad + box + 0.5f, w, h - box - 0.5f)
        }
    }

    fun draw(canvas: Canvas, spec: LabelSpec, unitsPerMm: Float, originXmm: Float = 0f, originYmm: Float = 0f): RenderReport {
        val u = unitsPerMm
        val g = geometry(spec)
        val qr = code(spec.payload)
        val modules = qr.size + 2 * QrCodec.QUIET
        val box = g.qrBox * u
        // Whole device units per module keep edges square and sharp.
        val module = floor(box / modules).coerceAtLeast(1f).takeIf { box / modules >= 1f } ?: (box / modules)
        val moduleMm = module / u
        val density = when {
            moduleMm < 0.20f -> Density.TOO_DENSE
            moduleMm < 0.33f -> Density.DENSE
            else -> Density.OK
        }

        canvas.save()
        // Start on a whole device unit, or the modules of labels further along a sheet become uneven.
        canvas.translate(Math.round(originXmm * u).toFloat(), Math.round(originYmm * u).toFloat())
        canvas.clipRect(0f, 0f, spec.widthMm * u, spec.heightMm * u)
        canvas.drawRect(0f, 0f, spec.widthMm * u, spec.heightMm * u, Paint().apply { color = Color.WHITE })

        val dark = Paint().apply { color = Color.BLACK; isAntiAlias = false }
        val side = module * modules
        val left = floor(g.qrX * u + (box - side) / 2) + QrCodec.QUIET * module
        val top = floor(g.qrY * u + (box - side) / 2) + QrCodec.QUIET * module
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (qr[x, y]) canvas.drawRect(left + x * module, top + y * module, left + (x + 1) * module, top + (y + 1) * module, dark)
        }

        // Font size is in points: 1 pt = 25.4 / 72 mm.
        val px = spec.fontPt * 25.4f / 72f * u
        val regular = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = px; typeface = regularFace }
        val bold = TextPaint(regular).apply { typeface = boldFace; textSize = px * 1.25f }

        var y = g.textY * u
        val limit = (g.textY + g.textH) * u
        var clipped = false
        val width = (g.textW * u).toInt().coerceAtLeast(1)

        spec.logoPath?.let { BitmapFactory.decodeFile(it) }?.let { logo ->
            // The logo sits with the text, never over the code.
            val h = px * 2.4f
            val w = minOf(width.toFloat(), h * logo.width / logo.height)
            canvas.drawBitmap(logo, null, RectF(g.textX * u, y, g.textX * u + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            y += h
        }

        fun block(text: String, paint: TextPaint) {
            if (text.isBlank()) return
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            if (y + layout.height > limit + 0.5f) {
                clipped = true
                return
            }
            canvas.save()
            canvas.translate(g.textX * u, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height
        }
        block(spec.title, bold)
        spec.lines.forEach { if (!clipped) block(if (it.label.isEmpty()) it.value else "${it.label}: ${it.value}", regular) }
        canvas.restore()
        return RenderReport(moduleMm, density, clipped)
    }

    /** Big labels are drawn at a lower resolution, so the picture never has more than [maxPixels]. */
    fun bitmap(spec: LabelSpec, dpi: Int = 300, maxPixels: Int = MAX_PIXELS): Pair<Bitmap, RenderReport> {
        val perMm = minOf(dpi / 25.4f, sqrt(maxPixels / (spec.widthMm * spec.heightMm)))
        val bitmap = Bitmap.createBitmap((spec.widthMm * perMm).toInt(), (spec.heightMm * perMm).toInt(), Bitmap.Config.ARGB_8888)
        val report = draw(Canvas(bitmap), spec, perMm)
        return bitmap to report
    }
}
