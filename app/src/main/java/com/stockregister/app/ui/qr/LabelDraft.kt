package com.stockregister.app.ui.qr

import android.net.Uri
import com.stockregister.app.print.LabelSpec
import com.stockregister.app.print.Paper
import com.stockregister.app.print.PrintLine
import com.stockregister.app.print.SheetSpec
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.QrPayload.Key
import org.json.JSONArray
import org.json.JSONObject

data class DraftField(val key: String, val value: String, val print: Boolean, val inQr: Boolean)

/** Everything the label editor can change; also the content of a saved template. */
data class LabelDraft(
    val title: String = "",
    val fields: List<DraftField> = emptyList(),
    val widthMm: String = "70",
    val heightMm: String = "40",
    val paper: Paper = Paper.A4,
    val pageWidthMm: String = "210",
    val pageHeightMm: String = "297",
    val landscape: Boolean = false,
    val copies: String = "1",
    val start: String = "1",
    val marginMm: String = "7",
    val gapMm: String = "2.5",
    val fontPt: Int = 8,
    val logo: String = "",
) {
    fun toJson(): String = JSONObject()
        .put("title", title).put("w", widthMm).put("h", heightMm).put("paper", paper.name).put("pw", pageWidthMm).put("ph", pageHeightMm).put("land", landscape).put("copies", copies)
        .put("start", start).put("margin", marginMm).put("gap", gapMm).put("font", fontPt).put("logo", logo)
        .put("fields", JSONArray(fields.map { JSONObject().put("k", it.key).put("v", it.value).put("p", it.print).put("q", it.inQr) }))
        .toString()

    val roll: Boolean get() = paper == Paper.ROLL

    /** Page size as printed, or null when a custom size is missing or out of range. */
    private fun page(): Pair<Float, Float>? {
        val portrait = if (paper != Paper.CUSTOM) paper.widthMm to paper.heightMm else {
            val range = Paper.MIN_MM..Paper.MAX_MM
            val w = pageWidthMm.toFloatOrNull()?.takeIf { it in range } ?: return null
            val h = pageHeightMm.toFloatOrNull()?.takeIf { it in range } ?: return null
            w to h
        }
        return if (landscape) portrait.second to portrait.first else portrait
    }

    val paperValid: Boolean get() = roll || page() != null

    fun sheet(): SheetSpec = SheetSpec(
        page = if (roll) null else page() ?: (Paper.A4.widthMm to Paper.A4.heightMm),
        marginMm = marginMm.toFloatOrNull()?.coerceIn(0f, 50f) ?: 7f,
        gapMm = gapMm.toFloatOrNull()?.coerceIn(0f, 30f) ?: 2.5f,
        copies = copies.toIntOrNull()?.coerceIn(1, 500) ?: 1,
        startPosition = (start.toIntOrNull() ?: 1).coerceAtLeast(1) - 1,
    )

    val sizeValid: Boolean get() = (widthMm.toFloatOrNull() ?: 0f) in 15f..210f && (heightMm.toFloatOrNull() ?: 0f) in 15f..297f

    fun payload(): QrPayload.Encoded = QrPayload.encode(fields.filter { it.inQr }.map { it.key to it.value })

    /** [titleText] is printed large; [label] turns a payload key into the display language. */
    fun spec(payload: String, logoPath: String?, label: (String) -> String): LabelSpec = LabelSpec(
        widthMm = widthMm.toFloat(),
        heightMm = heightMm.toFloat(),
        title = title,
        lines = fields.filter { it.print && it.value.isNotBlank() && it.key != Key.NAME }.map { PrintLine(label(it.key), it.value) },
        payload = payload,
        fontPt = fontPt.toFloat(),
        logoPath = logoPath,
    )

    companion object {
        fun fromJson(text: String): LabelDraft = runCatching {
            val o = JSONObject(text)
            val array = o.getJSONArray("fields")
            LabelDraft(
                title = o.getString("title"), widthMm = o.getString("w"), heightMm = o.getString("h"),
                paper = Paper.valueOf(o.getString("paper")), pageWidthMm = o.getString("pw"), pageHeightMm = o.getString("ph"),
                landscape = o.getBoolean("land"),
                copies = o.getString("copies"), start = o.getString("start"), marginMm = o.getString("margin"),
                gapMm = o.getString("gap"), fontPt = o.getInt("font"), logo = o.getString("logo"),
                fields = (0 until array.length()).map {
                    val f = array.getJSONObject(it)
                    DraftField(f.getString("k"), f.getString("v"), f.getBoolean("p"), f.getBoolean("q"))
                },
            )
        }.getOrDefault(LabelDraft())

        /** Fields a standard reader needs; they are always inside the code. */
        val locked = setOf(Key.NAME, Key.SCOPE, Key.REFERENCE)
        private val notPrinted = setOf(Key.SCOPE, Key.REFERENCE, Key.GENERATED, Key.SUPPLIER, Key.SUPPLY_REF)
        private val notEncoded = setOf(Key.SUPPLIER, Key.SUPPLY_REF)

        fun from(values: List<Pair<String, String>>): LabelDraft = LabelDraft(
            title = values.firstOrNull { it.first == Key.NAME }?.second.orEmpty(),
            fields = values.map { (k, v) -> DraftField(k, v, k !in notPrinted, k !in notEncoded) },
        )
    }
}

fun editorRoute(kind: String, vararg parts: String): String =
    "editor/" + Uri.encode((listOf(kind) + parts).joinToString("\u001F"))
