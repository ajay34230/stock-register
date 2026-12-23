package com.stockregister.app.qr

import java.text.Normalizer
import java.util.UUID

/** The plain-text "STOCK QR v1" format described in docs/QR_SPEC.md. No Android imports. */
object QrPayload {
    const val HEADER = "STOCK QR v1"
    const val MAX_ENCODE_BYTES = 1200
    const val MAX_VALUE = 300
    const val MAX_KEY = 40
    const val MAX_CUSTOM = 20
    const val MAX_PARSE_BYTES = 4096
    const val MAX_LINES = 64

    object Key {
        const val NAME = "Nomenclature"
        const val QUANTITY = "Quantity"
        const val UNIT = "Unit"
        const val RECEIVED = "Received"
        const val MANUFACTURED = "Manufactured"
        const val EXPIRY = "Expiry"
        const val BATCH = "Batch"
        const val LOCATION = "Location"
        const val SUPPLIER = "Supplier"
        const val SUPPLY_REF = "Supply Ref"
        const val ITEM_ID = "Item ID"
        const val SCOPE = "Scope"
        const val REFERENCE = "Reference"
        const val GENERATED = "Generated"
        const val NOTE = "Note"
    }

    private val before = listOf(
        Key.NAME, Key.QUANTITY, Key.UNIT, Key.RECEIVED, Key.MANUFACTURED, Key.EXPIRY, Key.BATCH, Key.LOCATION,
        Key.SUPPLIER, Key.SUPPLY_REF, Key.ITEM_ID,
    )
    private val after = listOf(Key.SCOPE, Key.REFERENCE, Key.GENERATED)
    val fixedKeys = before + after

    val scopes = listOf("Item", "Batch", "Receipt", "Location", "Packet", "Snapshot")

    sealed interface Encoded {
        data class Ok(val text: String) : Encoded
        /** Nothing is truncated; the caller is told which fields are longest. */
        data class TooLong(val longest: List<String>) : Encoded
        data class BadKey(val key: String) : Encoded
    }

    sealed interface Parsed {
        /** All fields in their printed order, including unknown ones. */
        data class Valid(val fields: List<Pair<String, String>>) : Parsed {
            operator fun get(key: String): String? = fields.firstOrNull { it.first.equals(key, true) }?.second
        }
        data class UnsupportedVersion(val text: String) : Parsed
        data class Malformed(val text: String) : Parsed
        data class PlainText(val text: String) : Parsed
    }

    internal fun clean(value: String) = Normalizer.normalize(value.replace("\r\n", "\n").replace('\r', '\n'), Normalizer.Form.NFC)

    private fun escape(value: String) = value.replace("\\", "\\\\").replace("\n", "\\n")

    private fun unescape(value: String): String? {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c != '\\') out.append(c) else {
                when (value.getOrNull(++i)) {
                    '\\' -> out.append('\\')
                    'n' -> out.append('\n')
                    else -> return null
                }
            }
            i++
        }
        return out.toString()
    }

    /** Orders fixed keys as specified, keeps custom ones between them and drops empty values. */
    fun encode(fields: List<Pair<String, String>>): Encoded {
        val present = fields.map { it.first.trim() to clean(it.second).trim() }.filter { it.second.isNotEmpty() }
        val fixed = fixedKeys.associateWith { key -> present.firstOrNull { it.first == key }?.second }
        val custom = present.filter { it.first !in fixedKeys }
        val seen = mutableSetOf<String>()
        for ((key, _) in custom) {
            val bad = key.isEmpty() || key.length > MAX_KEY || ':' in key || '\n' in key || '\r' in key ||
                fixedKeys.any { it.equals(key, true) } || !seen.add(key.lowercase())
            if (bad) return Encoded.BadKey(key)
        }
        val ordered = before.mapNotNull { k -> fixed[k]?.let { k to it } } + custom +
            after.mapNotNull { k -> fixed[k]?.let { k to it } }
        val text = (listOf(HEADER) + ordered.map { "${it.first}: ${escape(it.second)}" }).joinToString("\n")
        val tooLong = custom.size > MAX_CUSTOM || ordered.any { it.second.length > MAX_VALUE } ||
            text.toByteArray(Charsets.UTF_8).size > MAX_ENCODE_BYTES
        if (tooLong) return Encoded.TooLong(ordered.sortedByDescending { it.second.toByteArray().size }.take(3).map { it.first })
        return Encoded.Ok(text)
    }

    // Written out because \d also matches other scripts' digits on Android.
    private val QUANTITY = Regex("""[0-9]{1,15}(\.[0-9]{1,6})?""")
    fun isQuantity(text: String) = QUANTITY.matches(text)

    /** Never throws: scanned content is untrusted. */
    fun parse(raw: String): Parsed {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_PARSE_BYTES) return Parsed.PlainText(raw.take(MAX_PARSE_BYTES))
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.trimEnd('\n').split('\n')
        val header = lines.first().trim()
        if (header != HEADER) {
            return if (header.startsWith("STOCK QR v")) Parsed.UnsupportedVersion(text) else Parsed.PlainText(text)
        }
        if (lines.size > MAX_LINES) return Parsed.Malformed(text)
        val fields = mutableListOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) return Parsed.Malformed(text)
            val key = line.substring(0, colon).trim()
            val value = unescape(line.substring(colon + 1).removePrefix(" ")) ?: return Parsed.Malformed(text)
            if (key.isEmpty() || !seen.add(key.lowercase())) return Parsed.Malformed(text)
            fields += key to value
        }
        val valid = Parsed.Valid(fields)
        val reference = valid[Key.REFERENCE]
        if (reference != null && runCatching { UUID.fromString(reference).toString().equals(reference, true) }.getOrDefault(false).not()) {
            return Parsed.Malformed(text)
        }
        val quantity = valid[Key.QUANTITY]
        if (quantity != null && !isQuantity(quantity)) return Parsed.Malformed(text)
        return valid
    }

    /** Invisible characters. U+200C and U+200D are left alone because Hindi spelling needs them. */
    private const val INVISIBLE = "\u200B\u200E\u200F\u061C\u2060\uFEFF"

    /** Makes control, invisible and bidirectional override characters visible so scanned text cannot disguise itself. */
    fun visible(text: String): String = buildString {
        text.forEach { c ->
            val hidden = (c.isISOControl() && c != '\n') || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c in INVISIBLE
            if (hidden) append("\\u%04X".format(c.code)) else append(c)
        }
    }
}
