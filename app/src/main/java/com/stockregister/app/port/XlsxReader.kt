package com.stockregister.app.port

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigDecimal
import java.math.MathContext
import java.util.zip.ZipInputStream

class BadSpreadsheet(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_XLSX, TOO_LARGE, FORMULA, MACRO, MALFORMED }
}

/** Reads cell text from an .xlsx file. The file is untrusted: size is bounded and formulas are refused. */
object XlsxReader {
    private const val MAX_TOTAL = 20L * 1024 * 1024
    private const val MAX_ENTRIES = 200
    const val MAX_ROWS = 10_000
    private const val MAX_SHEETS = 50
    private const val MAX_COLUMNS = 100

    /** Sheet name to rows; each row is a list of cell texts. */
    fun read(input: InputStream): Map<String, List<List<String>>> {
        val parts = unzip(input)
        val workbook = parts["xl/workbook.xml"] ?: throw BadSpreadsheet(BadSpreadsheet.Reason.NOT_XLSX)
        try {
            val targets = mutableMapOf<String, String>()
            parse(parts["xl/_rels/workbook.xml.rels"] ?: throw BadSpreadsheet(BadSpreadsheet.Reason.NOT_XLSX)) { p ->
                if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship") {
                    targets[p.getAttributeValue(null, "Id")] = p.getAttributeValue(null, "Target")
                }
            }
            val sheets = mutableListOf<Pair<String, String>>()
            parse(workbook) { p ->
                if (p.eventType == XmlPullParser.START_TAG && p.name.substringAfter(':') == "sheet") {
                    val id = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).endsWith("id") && p.getAttributeValue(it).startsWith("rId") }
                        ?.let { p.getAttributeValue(it) }
                    sheets += p.getAttributeValue(null, "name") to (targets[id] ?: throw BadSpreadsheet(BadSpreadsheet.Reason.MALFORMED))
                }
            }
            val shared = parts["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
            if (sheets.size > MAX_SHEETS) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
            return sheets.associate { (name, target) ->
                val path = if (target.startsWith("/")) target.drop(1) else "xl/$target"
                name to rows(parts[path] ?: throw BadSpreadsheet(BadSpreadsheet.Reason.MALFORMED), shared)
            }
        } catch (e: BadSpreadsheet) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
        } catch (e: Exception) {
            throw BadSpreadsheet(BadSpreadsheet.Reason.MALFORMED)
        }
    }

    private fun unzip(input: InputStream): Map<String, ByteArray> {
        val parts = mutableMapOf<String, ByteArray>()
        var total = 0L
        var entries = 0
        try {
            ZipInputStream(input).use { zip ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > MAX_ENTRIES) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                    if (entry.name.endsWith("vbaProject.bin", true)) throw BadSpreadsheet(BadSpreadsheet.Reason.MACRO)
                    val out = ByteArrayOutputStream()
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_TOTAL) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                        out.write(buffer, 0, n)
                    }
                    if (entry.name.startsWith("xl/")) parts[entry.name] = out.toByteArray()
                }
            }
        } catch (e: BadSpreadsheet) {
            throw e
        } catch (e: Exception) {
            throw BadSpreadsheet(BadSpreadsheet.Reason.NOT_XLSX)
        }
        return parts
    }

    private fun parse(bytes: ByteArray, onEvent: (XmlPullParser) -> Unit) {
        // Entity tricks need a document type declaration, which spreadsheets never contain.
        // A zero byte means a wide encoding, in which such a declaration would go unnoticed.
        if (bytes.any { it == 0.toByte() } || String(bytes, Charsets.ISO_8859_1).contains("<!DOCTYPE")) throw BadSpreadsheet(BadSpreadsheet.Reason.MALFORMED)
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), null)
        while (parser.next() != XmlPullParser.END_DOCUMENT) onEvent(parser)
    }

    private fun sharedStrings(bytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        var current: StringBuilder? = null
        var inText = false
        var phonetic = false
        parse(bytes) { p ->
            val name = p.name?.substringAfter(':')
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (name) {
                    "si" -> current = StringBuilder()
                    "t" -> inText = !phonetic
                    "rPh" -> phonetic = true
                }
                XmlPullParser.TEXT -> if (inText) current?.append(p.text)
                XmlPullParser.END_TAG -> when (name) {
                    "t" -> inText = false
                    "rPh" -> phonetic = false
                    "si" -> strings += current.toString()
                }
            }
        }
        return strings
    }

    private fun number(raw: String): String {
        if (raw.isEmpty()) return ""
        val value = BigDecimal(raw).round(MathContext(15)).stripTrailingZeros()
        // A tiny cell such as 1E+300000000 must not expand into gigabytes of digits.
        if (value.precision() - value.scale() > 30 || value.scale() > 30) throw BadSpreadsheet(BadSpreadsheet.Reason.MALFORMED)
        return value.toPlainString()
    }

    private fun column(reference: String): Int {
        var n = 0
        for (c in reference.takeWhile { it.isLetter() }) n = n * 26 + (c.uppercaseChar() - 'A' + 1)
        return n - 1
    }

    private fun rows(bytes: ByteArray, shared: List<String>): List<List<String>> {
        val rows = mutableListOf<MutableList<String>>()
        var row: MutableList<String>? = null
        var type = ""
        var index = 0
        val text = StringBuilder()
        var reading = false
        parse(bytes) { p ->
            val name = p.name?.substringAfter(':')
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (name) {
                    "row" -> {
                        // Skipped (empty) rows are kept so reported row numbers match the spreadsheet.
                        val number = p.getAttributeValue(null, "r")?.toIntOrNull() ?: (rows.size + 1)
                        if (number > MAX_ROWS) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                        while (rows.size < number - 1) rows += mutableListOf<String>()
                        row = mutableListOf()
                    }
                    "c" -> {
                        type = p.getAttributeValue(null, "t").orEmpty()
                        index = p.getAttributeValue(null, "r")?.let(::column) ?: row!!.size
                        if (index !in 0 until MAX_COLUMNS) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                        text.clear()
                    }
                    "f" -> throw BadSpreadsheet(BadSpreadsheet.Reason.FORMULA)
                    "v", "t" -> reading = true
                }
                XmlPullParser.TEXT -> if (reading) text.append(p.text)
                XmlPullParser.END_TAG -> when (name) {
                    "v", "t" -> reading = false
                    "c" -> {
                        val raw = text.toString()
                        val value = when (type) {
                            "s" -> shared[raw.toInt()]
                            "inlineStr", "str" -> raw
                            "b" -> raw
                            // Numbers are limited to the 15 digits a spreadsheet really holds, never via Double.
                            else -> number(raw)
                        }
                        while (row!!.size <= index) row!!.add("")
                        row!![index] = value
                    }
                    "row" -> {
                        if (rows.size >= MAX_ROWS) throw BadSpreadsheet(BadSpreadsheet.Reason.TOO_LARGE)
                        rows += row!!
                    }
                }
            }
        }
        return rows
    }
}
