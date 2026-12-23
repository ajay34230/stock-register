package com.stockregister.app.ui.qr

import android.net.Uri
import com.stockregister.app.core.Qty
import com.stockregister.app.print.LabelSpec
import com.stockregister.app.print.Paper
import com.stockregister.app.print.PrintLine
import com.stockregister.app.print.SheetLayout
import com.stockregister.app.print.SheetSpec
import com.stockregister.app.qr.QrPayload
import com.stockregister.app.qr.QrPayload.Key
import org.json.JSONArray
import org.json.JSONObject

/** [added] marks a field typed in the editor; in a bulk job its value goes on every label. */
data class DraftField(val key: String, val value: String, val print: Boolean, val inQr: Boolean, val added: Boolean = false)

private val MM = Regex("""[0-9]{1,5}(\.[0-9]*)?|\.[0-9]+""")

private val COUNT = Regex("[0-9]{1,6}")

private fun ascii(text: String) = text.trim().map { if (it in '०'..'९') '0' + (it - '०') else it }.joinToString("")

/** A typed length: decimal point or comma, Latin or Devanagari digits. */
fun parseMm(text: String): Float? = ascii(text).replace(',', '.').takeIf { MM.matches(it) }?.toFloatOrNull()

private fun parseCount(text: String): Int? = ascii(text).takeIf { COUNT.matches(it) }?.toInt()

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
    private fun layout(): JSONObject = JSONObject()
        .put("w", widthMm).put("h", heightMm).put("paper", paper.name).put("pw", pageWidthMm).put("ph", pageHeightMm).put("land", landscape)
        .put("margin", marginMm).put("gap", gapMm).put("font", fontPt).put("logo", logo)

    /** Size, paper and look without any content; remembered for the next new label. */
    fun layoutJson(): String = layout().toString()

    fun toJson(): String = layout().put("title", title).put("copies", copies).put("start", start)
        .put("fields", JSONArray(fields.map { JSONObject().put("k", it.key).put("v", it.value).put("p", it.print).put("q", it.inQr).put("a", it.added) }))
        .toString()

    operator fun get(key: String): String = fields.firstOrNull { it.key == key }?.value.orEmpty()
    val reference: String get() = get(Key.REFERENCE)
    val named: Boolean get() = get(Key.NAME).isNotBlank()

    /** What the user typed, without layout, ticks, identity or time. */
    val typed: String get() = (listOf(title) + fields.filter { it.key != Key.REFERENCE && it.key != Key.GENERATED }.flatMap { listOf(it.key, it.value) }).joinToString("\u001F")

    val roll: Boolean get() = paper == Paper.ROLL

    /** Page size as printed, or null when a custom size is missing or out of range. */
    private fun page(): Pair<Float, Float>? {
        val portrait = if (paper != Paper.CUSTOM) paper.widthMm to paper.heightMm else {
            val range = Paper.MIN_MM..Paper.MAX_MM
            val w = parseMm(pageWidthMm)?.takeIf { it in range } ?: return null
            val h = parseMm(pageHeightMm)?.takeIf { it in range } ?: return null
            w to h
        }
        return if (landscape) portrait.second to portrait.first else portrait
    }

    private fun side(text: String) = parseMm(text)?.takeIf { it in MIN_SIDE..Paper.MAX_MM }

    val paperValid: Boolean get() = roll || page() != null
    val widthValid: Boolean get() = side(widthMm) != null
    val heightValid: Boolean get() = side(heightMm) != null
    val sizeValid: Boolean get() = widthValid && heightValid
    val marginValid: Boolean get() = roll || parseMm(marginMm)?.let { it <= MAX_MARGIN } == true
    val gapValid: Boolean get() = roll || parseMm(gapMm)?.let { it <= MAX_GAP } == true
    /** A full page is always allowed, however many labels it holds. */
    val maxCopies: Int get() = if (roll) MAX_COPIES else maxOf(MAX_COPIES, perPage)
    val copiesValid: Boolean get() = parseCount(copies)?.let { it in 1..maxCopies } == true
    val startValid: Boolean get() = roll || parseCount(start)?.let { it >= 1 && (perPage == 0 || it <= perPage) } == true

    /** Paper with its margins, or null while one of these values is wrong. */
    private fun paperSheet(): SheetSpec? {
        if (roll) return SheetSpec(page = null)
        if (!marginValid || !gapValid) return null
        return SheetSpec(page = page() ?: return null, marginMm = parseMm(marginMm)!!, gapMm = parseMm(gapMm)!!)
    }

    /** Labels on one page; 0 when none fits or a value is wrong. */
    val perPage: Int get() {
        val sheet = paperSheet() ?: return 0
        return SheetLayout.perPage(side(widthMm) ?: return 0, side(heightMm) ?: return 0, sheet)
    }

    /** Space inside the margins, or null for a roll or a wrong value. */
    val usable: Pair<Float, Float>? get() = paperSheet()?.let { s -> s.page?.let { it.first - 2 * s.marginMm to it.second - 2 * s.marginMm } }

    /** The sheet to print on, or null while any value is wrong or the label does not fit. */
    fun sheet(): SheetSpec? {
        if (perPage == 0 || !copiesValid || !startValid) return null
        return paperSheet()?.copy(copies = parseCount(copies)!!, startPosition = if (roll) 0 else parseCount(start)!! - 1)
    }

    fun payload(): QrPayload.Encoded = QrPayload.encode(fields.filter { it.inQr }.map { it.key to if (it.key == Key.QUANTITY) quantity(it.value) else it.value })

    private fun quantity(text: String) = Qty.parse(text)?.let(Qty::format) ?: text

    val quantityValid: Boolean get() = get(Key.QUANTITY).let { it.isBlank() || QrPayload.isQuantity(quantity(it)) }

    /** The payload, only when this app would read it back as a stock label. */
    fun payloadText(): String? = (payload() as? QrPayload.Encoded.Ok)?.text?.takeIf { QrPayload.parse(it) is QrPayload.Parsed.Valid }

    /** The label to draw, or null while something is wrong. [label] turns a payload key into the display language. */
    fun spec(logoPath: String?, label: (String) -> String): LabelSpec? {
        if (!named || !quantityValid) return null
        return LabelSpec(
            widthMm = side(widthMm) ?: return null,
            heightMm = side(heightMm) ?: return null,
            title = title,
            lines = fields.filter { it.print && it.value.isNotBlank() && it.key != Key.NAME }.map { PrintLine(label(it.key), it.value) },
            payload = payloadText() ?: return null,
            fontPt = fontPt.toFloat(),
            logoPath = logoPath,
        )
    }

    /** This label's layout and choices on [other]'s values. Fields added in the editor go on every label. */
    fun appliedTo(other: LabelDraft): LabelDraft {
        val own = other.fields.map { f -> fields.firstOrNull { it.key.equals(f.key, true) }?.let { f.copy(print = it.print, inQr = it.inQr) } ?: f }
        // An added field cannot meet one of the same name here: [lead] lists every name that is in use.
        val added = fields.filter { it.added && own.none { f -> f.key.equals(it.key, true) } }
        return copy(title = other.title, fields = ordered(own + added))
    }

    /** This restored label with the [now] current stock values; the choices and an own title stay. */
    fun refreshed(now: LabelDraft): LabelDraft =
        appliedTo(now).copy(title = if (title == get(Key.NAME)) now.title else title)

    /**
     * A label already in use under [printed] keeps its Reference only while its text stays the same. Otherwise two
     * different labels would claim to be one.
     */
    fun freshIfChanged(printed: String?, reference: () -> String, generated: () -> String): LabelDraft {
        if (printed == null || payloadText() == printed) return this
        return copy(fields = fields.map {
            when (it.key) {
                Key.REFERENCE -> it.copy(value = reference())
                Key.GENERATED -> it.copy(value = generated())
                else -> it
            }
        })
    }

    /** Layout from [json]; values it lacks, or that do not make sense, stay as they are. */
    fun withLayout(json: String?): LabelDraft = runCatching { read(JSONObject(json ?: return this)) }.getOrDefault(this)

    private fun read(o: JSONObject) = copy(
        widthMm = o.optString("w", widthMm), heightMm = o.optString("h", heightMm),
        // Templates of the first version had only a yes or no for roll paper.
        paper = Paper.entries.firstOrNull { it.name == o.optString("paper") } ?: if (o.optBoolean("roll")) Paper.ROLL else Paper.A4,
        pageWidthMm = o.optString("pw", pageWidthMm), pageHeightMm = o.optString("ph", pageHeightMm),
        landscape = o.optBoolean("land", landscape), marginMm = o.optString("margin", marginMm), gapMm = o.optString("gap", gapMm),
        fontPt = o.optInt("font", fontPt).coerceIn(4, 24), logo = o.optString("logo", logo),
    )

    companion object {
        const val MIN_SIDE = 15f
        const val MAX_MARGIN = 50f
        const val MAX_GAP = 30f
        const val MAX_COPIES = 500

        fun fromJson(text: String): LabelDraft = runCatching {
            val o = JSONObject(text)
            val array = o.optJSONArray("fields") ?: JSONArray()
            LabelDraft().read(o).copy(
                title = o.optString("title"), copies = o.optString("copies", "1"), start = o.optString("start", "1"),
                fields = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.filter { it.optString("k").isNotBlank() }.map {
                    DraftField(it.optString("k"), it.optString("v"), it.optBoolean("p", true), it.optBoolean("q", true), it.optBoolean("a"))
                },
            )
        }.getOrDefault(LabelDraft())

        /** Fields a standard reader needs; they are always inside the code. */
        val locked = setOf(Key.NAME, Key.SCOPE, Key.REFERENCE)
        private val notPrinted = setOf(Key.SCOPE, Key.REFERENCE, Key.GENERATED, Key.SUPPLIER, Key.SUPPLY_REF)
        private val notEncoded = setOf(Key.SUPPLIER, Key.SUPPLY_REF)

        private fun ordered(fields: List<DraftField>): List<DraftField> {
            val scope = QrPayload.fixedKeys.indexOf(Key.SCOPE)
            // Custom fields stand just before Scope, as in the code.
            return fields.sortedBy { f -> QrPayload.fixedKeys.indexOf(f.key).let { if (it < 0) 2 * scope - 1 else 2 * it } }
        }

        /** [custom] fields belong to the item or receipt. They are only offered: nothing extra is shown unasked. */
        fun from(values: List<Pair<String, String>>, custom: List<Pair<String, String>> = emptyList()): LabelDraft = LabelDraft(
            title = values.firstOrNull { it.first == Key.NAME }?.second.orEmpty(),
            fields = ordered(
                values.map { (k, v) -> DraftField(k, v, k !in notPrinted, k !in notEncoded) } +
                    custom.map { (k, v) -> k.trim() to v }
                        .filter { (k, _) -> k.isNotEmpty() && QrPayload.fixedKeys.none { it.equals(k, true) } }
                        .distinctBy { it.first.lowercase() }.map { (k, v) -> DraftField(k, v, print = false, inQr = false) },
            ),
        )

        /** A template with every field a standalone label needs; [fresh] supplies this label's identity and time. */
        fun fromTemplate(json: String, fresh: LabelDraft): LabelDraft {
            val template = fromJson(json)
            if (template.fields.none { it.key == Key.NAME }) return template.copy(title = template.title.ifEmpty { fresh.title }, fields = fresh.fields)
            val own = setOf(Key.SCOPE, Key.REFERENCE, Key.GENERATED)
            // A template keeps its wording and layout but never an earlier label's identity or time.
            val kept = template.fields.map { if (it.key in own) it.copy(value = fresh[it.key]) else it }
            return template.copy(fields = ordered(kept + fresh.fields.filter { f -> f.key in own && kept.none { it.key == f.key } }))
        }

        /** The first label of a bulk job also lists the fields that only other labels have, so they can be ticked. */
        fun lead(all: List<LabelDraft>): LabelDraft? {
            val first = all.firstOrNull() ?: return null
            val missing = all.drop(1).flatMap { it.fields }.distinctBy { it.key.lowercase() }
                .filter { f -> first.fields.none { it.key.equals(f.key, true) } }
            return first.copy(fields = ordered(first.fields + missing.map { it.copy(value = "") }))
        }
    }
}

fun editorRoute(kind: String, vararg parts: String): String =
    "editor/" + Uri.encode((listOf(kind) + parts).joinToString("\u001F"))
