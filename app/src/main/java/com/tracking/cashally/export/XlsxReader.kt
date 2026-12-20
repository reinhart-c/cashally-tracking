package com.tracking.cashally.export

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** An Excel file that can't be read or doesn't have the expected layout. [message] is written for the user. */
class ExcelImportException(message: String) : Exception(message)

/** The values of one worksheet. Rows and columns count from 0. A value is a [String] or a [Double]. */
class SheetCells(val name: String, private val rows: Map<Int, Map<Int, Any>>) {
    val lastRow: Int = rows.keys.maxOrNull() ?: -1

    operator fun get(row: Int, column: Int): Any? = rows[row]?.get(column)

    /** The cell as trimmed text, or null when it is empty. A whole number reads as "12", not "12.0". */
    fun text(row: Int, column: Int): String? = when (val v = this[row, column]) {
        is String -> v.trim().ifEmpty { null }
        is Double -> if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
        else -> null
    }

    /** Every filled cell as (row, column, value). */
    fun cells(): Sequence<Triple<Int, Int, Any>> =
        rows.asSequence().flatMap { (r, cols) -> cols.asSequence().map { (c, v) -> Triple(r, c, v) } }
}

/**
 * A minimal .xlsx reader, the counterpart of [XlsxWriter]. It returns cell values only
 * (for a formula, the value Excel last calculated), which is all the importer needs.
 */
object XlsxReader {
    /** A guard against a tiny file that unzips into something enormous. */
    private const val MAX_BYTES = 64L * 1024 * 1024

    fun read(input: InputStream): List<SheetCells> {
        val parts = try {
            unzip(input)
        } catch (e: IOException) {
            throw ExcelImportException("This file is not an Excel (.xlsx) file.")
        }
        val workbook = parts["xl/workbook.xml"] ?: throw ExcelImportException("This file is not an Excel (.xlsx) file.")
        try {
            val targets = HashMap<String, String>()
            parts["xl/_rels/workbook.xml.rels"]?.let { rels ->
                parse(rels, object : DefaultHandler() {
                    override fun startElement(uri: String, local: String, q: String, a: Attributes) {
                        if (local == "Relationship") targets[a.getValue("Id") ?: return] = a.getValue("Target") ?: return
                    }
                })
            }
            // Sheet name -> relationship id, in the order of the tabs.
            val sheets = ArrayList<Pair<String, String>>()
            parse(workbook, object : DefaultHandler() {
                override fun startElement(uri: String, local: String, q: String, a: Attributes) {
                    if (local != "sheet") return
                    val id = a.getValue(RELATIONSHIPS_NS, "id") ?: a.getValue("r:id") ?: return
                    sheets += (a.getValue("name") ?: "") to id
                }
            })
            val strings = parts["xl/sharedStrings.xml"]?.let(::sharedStrings) ?: emptyList()
            return sheets.mapNotNull { (name, id) ->
                val target = targets[id] ?: return@mapNotNull null
                val path = if (target.startsWith("/")) target.drop(1) else "xl/$target"
                parts[path]?.let { SheetCells(name, sheet(it, strings)) }
            }
        } catch (e: SAXException) {
            throw ExcelImportException("This Excel file is damaged and can't be read.")
        }
    }

    /** Only the parts the reader uses are kept. */
    private fun unzip(input: InputStream): Map<String, ByteArray> {
        val parts = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                val wanted = name == "xl/workbook.xml" || name == "xl/_rels/workbook.xml.rels" ||
                    name == "xl/sharedStrings.xml" || name.startsWith("xl/worksheets/")
                if (entry.isDirectory || !wanted) continue
                val out = ByteArrayOutputStream()
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw ExcelImportException("This Excel file is too large to import.")
                    out.write(buffer, 0, n)
                }
                parts[name] = out.toByteArray()
            }
        }
        return parts
    }

    private fun parse(xml: ByteArray, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = true
        factory.newSAXParser().parse(ByteArrayInputStream(xml), handler)
    }

    /** Collects the text inside the elements it is told to listen to. */
    private abstract class TextHandler : DefaultHandler() {
        protected val text = StringBuilder()
        protected var listening = false

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (listening) text.append(ch, start, length)
        }

        // A spreadsheet has no business loading other files, so external entities resolve to nothing.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
    }

    private fun sharedStrings(xml: ByteArray): List<String> {
        val strings = ArrayList<String>()
        parse(xml, object : TextHandler() {
            private var phonetic = false

            override fun startElement(uri: String, local: String, q: String, a: Attributes) {
                when (local) {
                    "si" -> text.setLength(0)
                    // Phonetic guides (rPh) hold a reading of the text, not the text itself.
                    "rPh" -> phonetic = true
                    "t" -> listening = !phonetic
                }
            }

            override fun endElement(uri: String, local: String, q: String) {
                when (local) {
                    "t" -> listening = false
                    "rPh" -> phonetic = false
                    "si" -> strings += text.toString()
                }
            }
        })
        return strings
    }

    private fun sheet(xml: ByteArray, strings: List<String>): Map<Int, Map<Int, Any>> {
        val rows = HashMap<Int, HashMap<Int, Any>>()
        parse(xml, object : TextHandler() {
            private var ref: String? = null
            private var type: String? = null
            private var nextRow = 0
            private var nextColumn = 0

            override fun startElement(uri: String, local: String, q: String, a: Attributes) {
                when (local) {
                    "row" -> {
                        nextRow = a.getValue("r")?.toIntOrNull() ?: (nextRow + 1)
                        nextColumn = 0
                    }
                    "c" -> {
                        ref = a.getValue("r")
                        type = a.getValue("t")
                        text.setLength(0)
                    }
                    // v is the stored value, and t is the text of an inline string.
                    "v", "t" -> listening = true
                }
            }

            override fun endElement(uri: String, local: String, q: String) {
                when (local) {
                    "v", "t" -> listening = false
                    "c" -> {
                        val column = ref?.let(::columnIndex) ?: nextColumn
                        nextColumn = column + 1
                        val raw = text.toString()
                        val value: Any? = when (type) {
                            "s" -> raw.trim().toIntOrNull()?.let(strings::getOrNull)
                            "inlineStr", "str" -> raw
                            "b", "e" -> null
                            else -> raw.trim().toDoubleOrNull()
                        }
                        if (value != null && value != "") rows.getOrPut(nextRow - 1) { HashMap() }[column] = value
                    }
                }
            }
        })
        return rows
    }

    /** "A1" -> 0, "AB12" -> 27 */
    private fun columnIndex(ref: String): Int {
        var n = 0
        for (c in ref) {
            if (c !in 'A'..'Z') break
            n = n * 26 + (c - 'A' + 1)
        }
        return n - 1
    }

    private const val RELATIONSHIPS_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
}
