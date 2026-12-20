package com.tracking.cashally.export

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class Line(val xml: String) { THIN("thin"), MEDIUM("medium") }

data class Borders(val left: Line? = null, val right: Line? = null, val top: Line? = null, val bottom: Line? = null) {
    companion object {
        val NONE = Borders()
        val THIN = Borders(Line.THIN, Line.THIN, Line.THIN, Line.THIN)
    }
}

/** [id] is the number format id Excel uses. Ids under 164 are built in. */
enum class NumberFormat(val id: Int) {
    GENERAL(0),
    /** 10,000 */
    INTEGER(3),
    TEXT(49),
    /** Accounting style without decimals: a zero shows as "-". */
    ACCOUNTING(164),
}

enum class Align(val xml: String) { LEFT("left"), CENTER("center") }

/** How a cell looks. [fill] is an ARGB hex colour such as "FFFFFF00". */
data class Style(
    val fill: String? = null,
    val borders: Borders = Borders.NONE,
    val format: NumberFormat = NumberFormat.GENERAL,
    val align: Align? = null,
)

/** [value] is a [String], a [Number] or null for an empty cell that still has a style. */
data class Cell(val value: Any?, val style: Style = Style())

/** Conditional formatting: cells in [range] whose text equals [text] are filled with [color]. */
data class ConditionalFill(val range: String, val text: String, val color: String)

/** An Excel table without a header row over [ref], drawn with a built-in table style. */
data class Table(val ref: String, val columns: Int, val style: String)

/**
 * One worksheet. A null cell is skipped. [columnWidths] are in Excel's character units,
 * with null leaving a column at the default width. [merges] are ranges such as "A2:G2".
 */
class Sheet(
    val name: String,
    val rows: List<List<Cell?>>,
    val columnWidths: List<Double?> = emptyList(),
    val merges: List<String> = emptyList(),
    val freezeHeader: Boolean = false,
    val zoom: Int? = null,
    val conditionalFills: List<ConditionalFill> = emptyList(),
    val table: Table? = null,
)

/**
 * A minimal .xlsx writer. An xlsx file is a zip of XML parts, and this app only needs
 * text, whole numbers, fills, borders, column widths, one table style and simple
 * conditional fills, so a full spreadsheet library is not worth its size.
 */
object XlsxWriter {

    fun write(sheets: List<Sheet>, out: OutputStream) {
        require(sheets.isNotEmpty()) { "A workbook needs at least one sheet" }
        val styles = StyleTable(sheets)
        ZipOutputStream(out).use { zip ->
            // Tables are numbered across the whole workbook.
            val tableNumbers = HashMap<Int, Int>()
            sheets.forEachIndexed { i, s -> if (s.table != null) tableNumbers[i] = tableNumbers.size + 1 }
            zip.part("[Content_Types].xml", contentTypes(sheets.size, tableNumbers.size))
            zip.part("_rels/.rels", ROOT_RELS)
            zip.part("xl/workbook.xml", workbook(sheets))
            zip.part("xl/_rels/workbook.xml.rels", workbookRels(sheets.size))
            zip.part("xl/styles.xml", styles.xml())
            sheets.forEachIndexed { i, sheet ->
                zip.part("xl/worksheets/sheet${i + 1}.xml", worksheet(sheet, styles))
                val table = sheet.table ?: return@forEachIndexed
                val n = tableNumbers.getValue(i)
                zip.part("xl/worksheets/_rels/sheet${i + 1}.xml.rels", sheetRels(n))
                zip.part("xl/tables/table$n.xml", table(table, n))
            }
        }
    }

    private fun ZipOutputStream.part(name: String, xml: String) {
        putNextEntry(ZipEntry(name))
        write(xml.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    /** 0 -> A, 25 -> Z, 26 -> AA */
    fun columnName(index: Int): String {
        var n = index
        val sb = StringBuilder()
        do {
            sb.append('A' + n % 26)
            n = n / 26 - 1
        } while (n >= 0)
        return sb.reverse().toString()
    }

    fun escape(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                // XML 1.0 forbids most control characters.
                c < ' ' && c != '\t' && c != '\n' && c != '\r' -> {}
                c == '￾' || c == '￿' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Every distinct style used in the workbook, numbered the way styles.xml lists them. */
    private class StyleTable(sheets: List<Sheet>) {
        private val styles = LinkedHashMap<Style, Int>()
        private val fills = LinkedHashMap<String, Int>()
        private val borders = LinkedHashMap<Borders, Int>()
        private val conditionalColors = LinkedHashMap<String, Int>()

        init {
            // Index 0 of each list must be the plain default.
            styles[Style()] = 0
            borders[Borders.NONE] = 0
            for (sheet in sheets) for (row in sheet.rows) for (cell in row) {
                val style = cell?.style ?: continue
                styles.getOrPut(style) { styles.size }
                // Fill ids 0 and 1 are reserved by Excel.
                style.fill?.let { fills.getOrPut(it) { fills.size + 2 } }
                borders.getOrPut(style.borders) { borders.size }
            }
            for (sheet in sheets) for (rule in sheet.conditionalFills) {
                conditionalColors.getOrPut(rule.color) { conditionalColors.size }
            }
        }

        fun indexOf(style: Style): Int = styles.getValue(style)

        /** Index of the differential style that fills a cell with [color]. */
        fun conditionalIndexOf(color: String): Int = conditionalColors.getValue(color)

        fun xml(): String {
            val sb = StringBuilder(XML_HEADER)
            sb.append("""<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            sb.append("""<numFmts count="1"><numFmt numFmtId="164" formatCode="_(* #,##0_);_(* \(#,##0\);_(* &quot;-&quot;_);_(@_)"/></numFmts>""")
            sb.append("""<fonts count="1"><font><sz val="11"/><name val="Calibri"/><family val="2"/></font></fonts>""")
            sb.append("""<fills count="${fills.size + 2}"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>""")
            for (color in fills.keys) {
                sb.append("""<fill><patternFill patternType="solid"><fgColor rgb="$color"/><bgColor indexed="64"/></patternFill></fill>""")
            }
            sb.append("""</fills><borders count="${borders.size}">""")
            for (b in borders.keys) {
                sb.append("<border>")
                sb.append(side("left", b.left)).append(side("right", b.right))
                sb.append(side("top", b.top)).append(side("bottom", b.bottom))
                sb.append("<diagonal/></border>")
            }
            sb.append("</borders>")
            sb.append("""<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""")
            sb.append("""<cellXfs count="${styles.size}">""")
            for (s in styles.keys) {
                sb.append("""<xf numFmtId="${s.format.id}" fontId="0" fillId="${s.fill?.let { fills.getValue(it) } ?: 0}" """)
                sb.append("""borderId="${borders.getValue(s.borders)}" xfId="0" applyNumberFormat="1" applyBorder="1"""")
                // A cell without its own fill must not claim one, or it would hide a table's stripes.
                if (s.fill != null) sb.append(""" applyFill="1"""")
                if (s.align != null) {
                    sb.append(""" applyAlignment="1"><alignment horizontal="${s.align.xml}"/></xf>""")
                } else {
                    sb.append("/>")
                }
            }
            sb.append("</cellXfs>")
            sb.append("""<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""")
            sb.append("""<dxfs count="${conditionalColors.size}">""")
            for (color in conditionalColors.keys) {
                sb.append("""<dxf><fill><patternFill><bgColor rgb="$color"/></patternFill></fill></dxf>""")
            }
            sb.append("</dxfs>")
            sb.append("</styleSheet>")
            return sb.toString()
        }

        private fun side(name: String, line: Line?) =
            if (line == null) "<$name/>" else """<$name style="${line.xml}"><color indexed="64"/></$name>"""
    }

    private fun worksheet(sheet: Sheet, styles: StyleTable): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append(
            """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""",
        )
        sb.append("""<sheetViews><sheetView workbookViewId="0"""")
        sheet.zoom?.let { sb.append(""" zoomScale="$it" zoomScaleNormal="$it"""") }
        if (sheet.freezeHeader) {
            sb.append("""><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView>""")
        } else {
            sb.append("/>")
        }
        sb.append("</sheetViews>")
        if (sheet.columnWidths.any { it != null }) {
            sb.append("<cols>")
            sheet.columnWidths.forEachIndexed { i, w ->
                if (w != null) sb.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""")
            }
            sb.append("</cols>")
        }
        sb.append("<sheetData>")
        sheet.rows.forEachIndexed { r, row ->
            if (row.all { it == null }) return@forEachIndexed
            sb.append("""<row r="${r + 1}">""")
            row.forEachIndexed { c, cell ->
                if (cell == null) return@forEachIndexed
                val ref = columnName(c) + (r + 1)
                val s = styles.indexOf(cell.style)
                when (val v = cell.value) {
                    null -> sb.append("""<c r="$ref" s="$s"/>""")
                    is Number -> sb.append("""<c r="$ref" s="$s"><v>${v.toLong()}</v></c>""")
                    else -> sb.append(
                        """<c r="$ref" s="$s" t="inlineStr"><is><t xml:space="preserve">${escape(v.toString())}</t></is></c>""",
                    )
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        if (sheet.merges.isNotEmpty()) {
            sb.append("""<mergeCells count="${sheet.merges.size}">""")
            sheet.merges.forEach { sb.append("""<mergeCell ref="$it"/>""") }
            sb.append("</mergeCells>")
        }
        // Rules on the same range share one block. Earlier rules win.
        var priority = 1
        for ((range, rules) in sheet.conditionalFills.groupBy { it.range }) {
            sb.append("""<conditionalFormatting sqref="$range">""")
            for (rule in rules) {
                val text = escape("\"" + rule.text.replace("\"", "\"\"") + "\"")
                sb.append("""<cfRule type="cellIs" dxfId="${styles.conditionalIndexOf(rule.color)}" priority="${priority++}" operator="equal">""")
                sb.append("<formula>$text</formula></cfRule>")
            }
            sb.append("</conditionalFormatting>")
        }
        if (sheet.table != null) sb.append("""<tableParts count="1"><tablePart r:id="rId1"/></tableParts>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun sheetRels(tableNumber: Int) = XML_HEADER +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/table" Target="../tables/table$tableNumber.xml"/>""" +
        """</Relationships>"""

    private fun table(table: Table, number: Int): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append(
            """<table xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" id="$number" name="Table$number" """ +
                """displayName="Table$number" ref="${table.ref}" headerRowCount="0" totalsRowShown="0">""",
        )
        sb.append("""<tableColumns count="${table.columns}">""")
        for (i in 1..table.columns) sb.append("""<tableColumn id="$i" name="Column$i"/>""")
        sb.append("</tableColumns>")
        sb.append("""<tableStyleInfo name="${table.style}" showFirstColumn="0" showLastColumn="0" showRowStripes="1" showColumnStripes="0"/>""")
        sb.append("</table>")
        return sb.toString()
    }

    private fun workbook(sheets: List<Sheet>): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append(
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                """<bookViews><workbookView/></bookViews><sheets>""",
        )
        sheets.forEachIndexed { i, s ->
            sb.append("""<sheet name="${escape(sheetName(s.name))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""")
        }
        sb.append("</sheets></workbook>")
        return sb.toString()
    }

    /** Excel limits sheet names to 31 characters and forbids a few symbols. */
    private fun sheetName(name: String) = name.replace(Regex("""[\[\]:*?/\\]"""), " ").take(31)

    private fun workbookRels(count: Int): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..count) {
            sb.append(
                """<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""",
            )
        }
        sb.append(
            """<Relationship Id="rId${count + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""",
        )
        sb.append("</Relationships>")
        return sb.toString()
    }

    private fun contentTypes(count: Int, tables: Int): String {
        val sb = StringBuilder(XML_HEADER)
        sb.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        sb.append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        sb.append("""<Default Extension="xml" ContentType="application/xml"/>""")
        sb.append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        sb.append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        for (i in 1..count) {
            sb.append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        for (i in 1..tables) {
            sb.append("""<Override PartName="/xl/tables/table$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.table+xml"/>""")
        }
        sb.append("</Types>")
        return sb.toString()
    }

    private const val XML_HEADER = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""

    private const val ROOT_RELS = XML_HEADER +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
        """</Relationships>"""
}
