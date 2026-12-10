package app.balancetracker.data.export

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Minimal .xlsx writer (no library): inline strings, numbers, formulas with cached values. */
class XlsxWriter {

    enum class Style(val id: Int) { NORMAL(0), BOLD(1), MONEY(2), MONEY_BOLD(3), TITLE(4) }

    sealed interface Cell {
        val style: Style
    }

    data class Text(val text: String, override val style: Style = Style.NORMAL) : Cell
    data class Num(val value: Long, override val style: Style = Style.MONEY) : Cell

    /** [formula] without "="; [cached] is shown until Excel recalculates. */
    data class Formula(val formula: String, val cached: Long, override val style: Style = Style.MONEY) : Cell

    class Sheet(val name: String) {
        internal val cells = sortedMapOf<Int, MutableMap<Int, Cell>>()
        internal val widths = mutableMapOf<Int, Double>()

        /** [col] 0 = A, [row] 1-based like Excel. */
        fun set(col: Int, row: Int, cell: Cell) {
            cells.getOrPut(row) { sortedMapOf() }[col] = cell
        }

        fun width(col: Int, chars: Double) { widths[col] = chars }
    }

    private val sheets = mutableListOf<Sheet>()

    fun sheet(name: String): Sheet {
        require(name.length <= 31 && name.none { it in "[]:*?/\\" }) { "Bad sheet name: $name" }
        return Sheet(name).also { sheets += it }
    }

    fun write(out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            fun put(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", contentTypes())
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", workbook())
            put("xl/_rels/workbook.xml.rels", workbookRels())
            put("xl/styles.xml", STYLES)
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s)) }
        }
    }

    private fun contentTypes() = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        sheets.indices.forEach {
            append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("</Types>")
    }

    private fun workbook() = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        // recalculate formulas when opened, cached values are only a preview
        append("<sheets>")
        sheets.forEachIndexed { i, s -> append("""<sheet name="${esc(s.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
        append("""</sheets><calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>""")
    }

    private fun workbookRels() = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        sheets.indices.forEach {
            append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""")
        }
        append("""<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("</Relationships>")
    }

    private fun sheetXml(s: Sheet) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        if (s.widths.isNotEmpty()) {
            append("<cols>")
            s.widths.toSortedMap().forEach { (c, w) -> append("""<col min="${c + 1}" max="${c + 1}" width="$w" customWidth="1"/>""") }
            append("</cols>")
        }
        append("<sheetData>")
        s.cells.forEach { (row, cols) ->
            append("""<row r="$row">""")
            cols.forEach { (col, cell) ->
                val ref = colName(col) + row
                val st = if (cell.style.id != 0) """ s="${cell.style.id}"""" else ""
                when (cell) {
                    is Text -> append("""<c r="$ref"$st t="inlineStr"><is><t xml:space="preserve">${esc(cell.text)}</t></is></c>""")
                    is Num -> append("""<c r="$ref"$st><v>${cell.value}</v></c>""")
                    is Formula -> append("""<c r="$ref"$st><f>${esc(cell.formula)}</f><v>${cell.cached}</v></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    companion object {
        fun colName(index: Int): String {
            var n = index + 1
            val sb = StringBuilder()
            while (n > 0) {
                val r = (n - 1) % 26
                sb.append('A' + r)
                n = (n - 1) / 26
            }
            return sb.reverse().toString()
        }

        fun esc(s: String): String = buildString {
            s.forEach { ch ->
                when {
                    ch == '&' -> append("&amp;")
                    ch == '<' -> append("&lt;")
                    ch == '>' -> append("&gt;")
                    ch == '"' -> append("&quot;")
                    ch == '\t' || ch == '\n' || ch == '\r' -> append(ch)
                    ch < ' ' -> Unit // control chars are not allowed in XML
                    else -> append(ch)
                }
            }
        }

        private const val ROOT_RELS =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                "</Relationships>"

        // fonts: 0 normal, 1 bold, 2 bold 14pt; numFmt 3 = "#,##0"
        private const val STYLES =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<fonts count="3"><font><sz val="11"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="11"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="14"/><name val="Calibri"/></font></fonts>""" +
                """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
                """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
                """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                """<cellXfs count="5">""" +
                """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
                """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
                """<xf numFmtId="3" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
                """<xf numFmtId="3" fontId="1" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/>""" +
                """<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
                """</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
                """</styleSheet>"""
    }
}
