package com.tracking.cashally

import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import com.tracking.cashally.export.Align
import com.tracking.cashally.export.Borders
import com.tracking.cashally.export.ConditionalFill
import com.tracking.cashally.export.ExportBuilder
import com.tracking.cashally.export.ExportData
import com.tracking.cashally.export.Line
import com.tracking.cashally.export.NumberFormat
import com.tracking.cashally.export.Table
import com.tracking.cashally.export.XlsxWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExportTest {
    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).toEpochDay()

    private val data = ExportData(
        wallets = listOf(
            Wallet(id = 1, name = "Cash", initialBalance = 1000),
            Wallet(id = 2, name = "Bank"),
            Wallet(id = 3, name = "Gold", isAsset = true),
        ),
        categories = listOf(Category(id = 1, name = "Food", color = 0), Category(id = 2, name = "Hobby", color = 0xFF29B6F6.toInt())),
        transactions = listOf(
            // September, before the exported quarter.
            Tx(id = 1, date = day(9, 30), type = TxType.INCOME, amount = 5000, walletId = 2, categoryId = 2),
            // Q4. Entered out of order on purpose: sortIndex decides the order within a day.
            Tx(id = 3, date = day(10, 5), type = TxType.TRANSFER, amount = 700, walletId = 2, toWalletId = 1, sortIndex = 2),
            Tx(id = 2, date = day(10, 5), type = TxType.EXPENSE, amount = 300, walletId = 1, categoryId = 1, description = "Lunch & <tea>", sortIndex = 1),
            Tx(id = 4, date = day(12, 1), type = TxType.EXPENSE, amount = 100, walletId = 3, categoryId = 2),
        ),
        depositoItems = listOf(
            DepositoItem(id = 1, name = "Deposit Blu (tanggal 1)"),
            DepositoItem(id = 2, name = "Deposit Blu (tanggal 8)"),
            DepositoItem(id = 3, name = "Deposit Blu (tanggal 16)"),
        ),
        depositoEntries = listOf(
            DepositoEntry(id = 1, itemId = 1, date = day(9, 1), amount = 9_000),
            DepositoEntry(id = 2, itemId = 1, date = day(11, 1), amount = 10_000),
            DepositoEntry(id = 3, itemId = 2, date = day(10, 8), amount = 2_000),
            DepositoEntry(id = 4, itemId = 2, date = day(11, 8), amount = 2_500),
        ),
    )

    private val quarter = Period(PeriodType.QUARTER, LocalDate.of(2026, 12, 11))
    private val export = ExportBuilder.build(data, quarter, today = LocalDate.of(2026, 12, 11))

    private fun sheet(name: String) = export.sheets.single { it.name == name }

    /** Cell values only, to compare the content without the styling. */
    private fun values(name: String) = sheet(name).rows.map { row -> row.map { it?.value } }

    @Test
    fun sheetsMatchTheTemplate() {
        assertEquals(listOf("Data", "Summary", "Deposit", "FinalValue"), export.sheets.map { it.name })
        assertEquals(listOf(2L, 3L, 4L), export.exportedTransactions.map { it.id })
    }

    @Test
    fun dataSheetCarriesBalancesForward() {
        val rows = values("Data")
        assertEquals(
            listOf("Tanggal", "Pemasukan", "Pengeluaran", "Pindah dana", "Wallet", "Kategori", "Keterangan", "Cash", "Bank"),
            rows[0],
        )
        // Initial values include September's income. The asset has no column.
        assertEquals(listOf("Initial Value", null, null, null, null, null, null, 1000L, 5000L), rows[1])
        assertEquals(listOf("5/10/2026", null, 300L, null, "Cash", "Food", "Lunch & <tea>", 700L, null), rows[2])
        assertEquals(listOf("5/10/2026", null, null, 700L, "Bank -> Cash", null, null, 1400L, 4300L), rows[3])
        // Spending from an asset is logged but changes no balance.
        assertEquals(listOf("1/12/2026", null, 100L, null, "Gold", "Hobby", null, null, null), rows[4])
        // The rest of the table, down to row 500, is empty.
        assertEquals(500, rows.size)
        assertTrue(rows.drop(5).all { row -> row.all { it == null } })
    }

    @Test
    fun dataSheetIsStyledLikeTheTemplate() {
        val sheet = sheet("Data")
        assertEquals(
            listOf(12.109375, 13.33203125, 13.33203125, 13.33203125, 17.77734375, 14.109375, 24.0, 15.109375, 15.109375),
            sheet.columnWidths,
        )
        // A striped table from the first transaction row to row 500, as in the template.
        assertEquals(Table("A3:I500", 9, "TableStyleLight15"), sheet.table)
        assertEquals(listOf("A2:G2"), sheet.merges)

        val header = sheet.rows[0].map { it!!.style }
        assertTrue(header.all { it.fill == "FFFFFF00" })
        assertEquals(Borders(Line.MEDIUM, Line.THIN, Line.MEDIUM, Line.MEDIUM), header.first().borders)
        assertEquals(Borders(Line.THIN, Line.MEDIUM, Line.MEDIUM, Line.MEDIUM), header.last().borders)

        val initial = sheet.rows[1][0]!!.style
        assertEquals("FF92D050", initial.fill)
        assertEquals(Align.CENTER, initial.align)

        // Categories are coloured by conditional formatting: the template's colour for its
        // own category names, and the app's colour for any other name.
        assertEquals(
            listOf(ConditionalFill("F3:F500", "Food", "FFA9D08E"), ConditionalFill("F3:F500", "Hobby", "FF29B6F6")),
            sheet.conditionalFills,
        )
        // Table cells have no fill of their own, so the stripes show through.
        assertNull(sheet.rows[2][5]!!.style.fill)
        assertEquals(Borders.THIN, sheet.rows[499][0]!!.style.borders)
        // Empty cells of a row still carry the border and number format.
        assertEquals(Borders.THIN, sheet.rows[2][1]!!.style.borders)
        assertEquals(NumberFormat.INTEGER, sheet.rows[2][7]!!.style.format)
    }

    @Test
    fun summarySheetHasOneRowPerMonthOfThePeriod() {
        val rows = values("Summary")
        assertEquals(listOf("Bulan/Tahun", "Total Pemasukan", "Total Pengeluaran", "Food", "Hobby"), rows[0])
        assertEquals(listOf("10/2026", 0L, 300L, 300L, 0L), rows[1])
        assertEquals(listOf("11/2026", 0L, 0L, 0L, 0L), rows[2])
        assertEquals(listOf("12/2026", 0L, 100L, 0L, 100L), rows[3])
        assertEquals("FF00B0F0", sheet("Summary").rows[0][0]!!.style.fill)
        assertEquals(listOf(13.44140625, 15.77734375, 15.77734375, 15.77734375, 15.77734375), sheet("Summary").columnWidths)
    }

    @Test
    fun depositTablesSitSideBySideWithOneEmptyColumnBetween() {
        val rows = values("Deposit")
        assertEquals(
            listOf(
                "Bulan/Tahun", "Saldo Deposit Blu (tanggal 1)", null,
                "Bulan/Tahun", "Saldo Deposit Blu (tanggal 8)", null,
                "Bulan/Tahun", "Saldo Deposit Blu (tanggal 16)",
            ),
            rows[0],
        )
        // Only entries inside the exported quarter are listed.
        assertEquals(listOf("11/2026", 10_000L, null, "10/2026", 2_000L, null, null, null), rows[1])
        assertEquals(listOf(null, null, null, "11/2026", 2_500L, null, null, null), rows[2])
        assertEquals(3, rows.size)
        assertEquals(
            listOf(11.33203125, 25.44140625, null, 11.33203125, 25.44140625, null, 11.33203125, 25.44140625),
            sheet("Deposit").columnWidths,
        )
        assertEquals("FF92D050", sheet("Deposit").rows[0][3]!!.style.fill)
        // The gap column has no cell at all, so it stays blank and unbordered.
        assertNull(sheet("Deposit").rows[0][2])
    }

    @Test
    fun finalValueTotals() {
        val final = values("FinalValue")
        assertEquals(listOf("Cash", "Bank"), final[0])
        assertEquals(listOf(1400L, 4300L), final[1])
        assertEquals(listOf("Total immediate available", null, "Total fund (no asset)", null), final[7])
        // Deposito counts each item's latest entry up to today: 10.000 + 2.500 + nothing.
        assertEquals(listOf(5700L, null, 18_200L, null), final[8])
        assertEquals(listOf("A8:B8", "C8:D8", "A9:B9", "C9:D9"), sheet("FinalValue").merges)
    }

    @Test
    fun writesAZipOfWellFormedXml() {
        val bytes = ByteArrayOutputStream().also { XlsxWriter.write(export.sheets, it) }.toByteArray()
        // Kept so the result can be opened in Excel to check how it looks.
        File("build/export-sample.xlsx").apply { parentFile?.mkdirs() }.writeBytes(bytes)

        val parts = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(parts.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet4.xml")))
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        parts.values.forEach { parser.parse(ByteArrayInputStream(it.toByteArray())) }

        val dataXml = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(dataXml.contains("""<t xml:space="preserve">Lunch &amp; &lt;tea&gt;</t>"""))
        assertTrue(Regex("""<c r="H4" s="\d+"><v>1400</v></c>""").containsMatchIn(dataXml))
        assertTrue(dataXml.contains("""<mergeCell ref="A2:G2"/>"""))
        assertTrue(dataXml.contains("""<col min="7" max="7" width="24.0" customWidth="1"/>"""))
        assertTrue(dataXml.contains("""state="frozen""""))
        assertTrue(parts.getValue("xl/styles.xml").contains("""<fgColor rgb="FFFFFF00"/>"""))
        assertTrue(dataXml.contains("""<cfRule type="cellIs" dxfId="0" priority="1" operator="equal"><formula>&quot;Food&quot;</formula></cfRule>"""))
        assertTrue(dataXml.contains("""<tablePart r:id="rId1"/>"""))
        assertTrue(parts.getValue("xl/tables/table1.xml").contains("""ref="A3:I500""""))
        assertTrue(parts.getValue("xl/worksheets/_rels/sheet1.xml.rels").contains("../tables/table1.xml"))
    }

    @Test
    fun columnNames() {
        assertEquals("A", XlsxWriter.columnName(0))
        assertEquals("Z", XlsxWriter.columnName(25))
        assertEquals("AA", XlsxWriter.columnName(26))
        assertEquals("AZ", XlsxWriter.columnName(51))
        assertEquals("BA", XlsxWriter.columnName(52))
    }
}
