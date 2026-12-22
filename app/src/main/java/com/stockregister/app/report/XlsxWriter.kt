package com.stockregister.app.report

import com.stockregister.app.core.Qty
import java.io.OutputStream
import java.io.Writer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Small streaming .xlsx writer. Text is always stored as an inline string, never as a formula, and text
 * that a spreadsheet could later read as a formula also gets the quote-prefix style.
 */
object XlsxWriter {
    data class Sheet(val name: String, val header: List<String>, val rows: Sequence<List<Cell>>)

    fun write(out: OutputStream, sheets: List<Sheet>) {
        val zip = ZipOutputStream(out)
        val writer = zip.writer(Charsets.UTF_8)
        fun entry(name: String, body: Writer.() -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            writer.body()
            writer.flush()
            zip.closeEntry()
        }
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        entry("[Content_Types].xml") {
            write("$xml<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
            write("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
            write("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
            val base = "application/vnd.openxmlformats-officedocument.spreadsheetml"
            write("<Override PartName=\"/xl/workbook.xml\" ContentType=\"$base.sheet.main+xml\"/>")
            write("<Override PartName=\"/xl/styles.xml\" ContentType=\"$base.styles+xml\"/>")
            sheets.indices.forEach { write("<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$base.worksheet+xml\"/>") }
            write("</Types>")
        }
        entry("_rels/.rels") {
            write("$xml<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
            write("<Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
        }
        entry("xl/workbook.xml") {
            write("$xml<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"$rel\"><sheets>")
            sheets.forEachIndexed { i, s -> write("<sheet name=\"${escape(s.name.take(31))}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>") }
            write("</sheets></workbook>")
        }
        entry("xl/_rels/workbook.xml.rels") {
            write("$xml<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
            sheets.indices.forEach { write("<Relationship Id=\"rId${it + 1}\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>") }
            write("<Relationship Id=\"rId${sheets.size + 1}\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>")
        }
        entry("xl/styles.xml") {
            write("$xml<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
            write("<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>")
            write("<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>")
            write("<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>")
            write("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>")
            // 0 plain, 1 bold header, 2 text format (keeps leading zeros), 3 text that looks like a formula.
            write("<cellXfs count=\"4\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>")
            write("<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>")
            write("<xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>")
            write("<xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" quotePrefix=\"1\"/>")
            write("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>")
        }
        sheets.forEachIndexed { index, sheet ->
            entry("xl/worksheets/sheet${index + 1}.xml") {
                write("$xml<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                write("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" state=\"frozen\"/></sheetView></sheetViews>")
                // Columns default to text so typed codes keep leading zeros and quantities stay exact.
                write("<cols><col min=\"1\" max=\"${sheet.header.size.coerceAtLeast(1)}\" width=\"18\" style=\"2\" customWidth=\"1\"/></cols><sheetData>")
                fun text(value: String, style: Int) =
                    write("<c t=\"inlineStr\" s=\"$style\"><is><t xml:space=\"preserve\">${escape(value)}</t></is></c>")
                write("<row>")
                sheet.header.forEach { text(it, 1) }
                write("</row>")
                sheet.rows.forEach { row ->
                    write("<row>")
                    row.forEach { cell ->
                        when (cell) {
                            is Cell.Number -> write("<c><v>${Qty.format(cell.micro)}</v></c>")
                            is Cell.Text -> text(cell.value, if (looksLikeFormula(cell.value)) 3 else 2)
                        }
                    }
                    write("</row>")
                }
                write("</sheetData></worksheet>")
            }
        }
        zip.finish()
    }

    fun looksLikeFormula(value: String) = value.isNotEmpty() && value[0] in "=+-@\t\r"

    private fun escape(value: String): String = buildString {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate() -> { append(c).append(value[i + 1]); i++ }
                // Characters that XML 1.0 cannot carry are dropped.
                c.isSurrogate() || c == '\uFFFE' || c == '\uFFFF' || (c < ' ' && c != '\t' && c != '\n' && c != '\r') -> Unit
                else -> append(c)
            }
            i++
        }
    }
}
