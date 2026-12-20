package com.tracking.cashally.export

import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.CHRONOLOGICAL
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.effectOn
import com.tracking.cashally.domain.latestEntry
import java.time.LocalDate
import java.time.YearMonth

class ExportData(
    val wallets: List<Wallet>,
    val categories: List<Category>,
    val transactions: List<Tx>,
    val depositoItems: List<DepositoItem>,
    val depositoEntries: List<DepositoEntry>,
)

class Export(val sheets: List<Sheet>, val exportedTransactions: List<Tx>)

/**
 * Builds a workbook that looks like the Excel file the app replaces
 * (.claude/references/CurrentSystem.xlsx): sheets Data, Summary, Deposit and FinalValue,
 * with its Indonesian headers, colours, borders and column widths.
 * Balances and totals are written as values, not formulas.
 */
object ExportBuilder {

    // Colours and widths below are copied from the original file.
    private const val YELLOW = "FFFFFF00"
    private const val BLUE = "FF00B0F0"
    private const val GREEN = "FF92D050"

    /** The original file's table of transactions runs to this row, whatever it holds. */
    private const val TABLE_LAST_ROW = 500

    /**
     * The original file colours the category cell by name, with conditional formatting.
     * A category with another name uses the colour it has in the app.
     */
    private val CATEGORY_FILLS = mapOf(
        "tuition" to "FFFFC000",
        "food" to "FFA9D08E",
        "utility" to "FFA6A6A6",
        "transportation" to "FFC09A9A",
        "entertainment" to "FFCC99FF",
        "gift" to "FFFDB1B1",
        "medical" to "FF9DC3E6",
        "other" to "FF64D9D6",
    )

    private val TEXT = Style(borders = Borders.THIN, format = NumberFormat.TEXT)
    private val TEXT_LEFT = TEXT.copy(align = Align.LEFT)
    private val NUMBER = Style(borders = Borders.THIN, format = NumberFormat.INTEGER)
    private val ACCOUNTING = Style(borders = Borders.THIN, format = NumberFormat.ACCOUNTING)

    /** A header row: medium lines above and below, and on the outer edges of the row. */
    private fun header(labels: List<String>, fill: String, leftAligned: Set<String> = emptySet()): List<Cell> =
        labels.mapIndexed { i, label ->
            val borders = Borders(
                left = if (i == 0) Line.MEDIUM else Line.THIN,
                right = if (i == labels.lastIndex) Line.MEDIUM else Line.THIN,
                top = Line.MEDIUM,
                bottom = Line.MEDIUM,
            )
            Cell(label, Style(fill, borders, NumberFormat.TEXT, if (label in leftAligned) Align.LEFT else null))
        }

    private fun text(value: String?) = Cell(value, TEXT)
    private fun number(value: Long?) = Cell(value, NUMBER)

    fun build(data: ExportData, period: Period, today: LocalDate): Export {
        val start = period.start?.toEpochDay() ?: Long.MIN_VALUE
        val end = period.end?.toEpochDay() ?: Long.MAX_VALUE
        val sorted = data.transactions.sortedWith(CHRONOLOGICAL)
        val exported = sorted.filter { it.date in start..end }
        val counted = data.wallets.filter { !it.isAsset }

        // Balance of each wallet just before the first exported transaction.
        val balances = counted.associateTo(LinkedHashMap()) { it.id to it.initialBalance }
        for (tx in sorted) {
            if (tx.date >= start) break
            for (id in balances.keys) balances[id] = balances.getValue(id) + tx.effectOn(id)
        }

        val dataSheet = dataSheet(data, exported, counted, balances)
        // After dataSheet, [balances] holds the balance after the last exported transaction.
        val asOf = minOf(period.end ?: today, today).toEpochDay()
        return Export(
            sheets = listOf(
                dataSheet,
                summarySheet(data, exported, period),
                depositSheet(data, start, end),
                finalValueSheet(data, counted, balances, asOf),
            ),
            exportedTransactions = exported,
        )
    }

    private fun dataSheet(
        data: ExportData,
        exported: List<Tx>,
        counted: List<Wallet>,
        balances: MutableMap<Long, Long>,
    ): Sheet {
        val walletNames = data.wallets.associate { it.id to it.name }
        val categoryNames = data.categories.associate { it.id to it.name }
        val rows = ArrayList<List<Cell?>>()
        rows += header(
            listOf("Tanggal", "Pemasukan", "Pengeluaran", "Pindah dana", "Wallet", "Kategori", "Keterangan") +
                counted.map { it.name },
            YELLOW,
            leftAligned = setOf("Kategori", "Keterangan"),
        )

        // "Initial Value" spans the seven transaction columns, in green.
        val initial = Style(GREEN, format = NumberFormat.TEXT, align = Align.CENTER)
        rows += List(7) { i ->
            val borders = when (i) {
                0 -> Borders(left = Line.THIN, bottom = Line.THIN)
                in 1..3 -> Borders(bottom = Line.THIN)
                6 -> Borders(right = Line.THIN)
                else -> Borders.NONE
            }
            Cell("Initial Value".takeIf { i == 0 }, initial.copy(borders = borders))
        } + counted.map { Cell(balances[it.id], NUMBER.copy(borders = Borders(Line.THIN, Line.THIN, null, Line.THIN))) }

        for (tx in exported) {
            val from = walletNames[tx.walletId] ?: "?"
            val wallet = if (tx.type == TxType.TRANSFER) "$from -> ${walletNames[tx.toWalletId] ?: "?"}" else from
            val category = tx.categoryId?.let { categoryNames[it] }
            val row = ArrayList<Cell?>()
            row += text(formatDate(LocalDate.ofEpochDay(tx.date)))
            row += number(tx.amount.takeIf { tx.type == TxType.INCOME })
            row += number(tx.amount.takeIf { tx.type == TxType.EXPENSE })
            row += number(tx.amount.takeIf { tx.type == TxType.TRANSFER })
            row += text(wallet)
            row += Cell(category, TEXT_LEFT)
            row += Cell(tx.description.ifEmpty { null }, TEXT_LEFT)
            // Like the original file, a balance is only shown on the rows that touch that wallet.
            for (w in counted) {
                val involved = tx.walletId == w.id || tx.toWalletId == w.id
                if (involved) balances[w.id] = balances.getValue(w.id) + tx.effectOn(w.id)
                row += number(balances[w.id].takeIf { involved })
            }
            rows += row
        }
        // The original keeps a striped, bordered table down to row 500, so empty rows are styled too.
        val lastRow = maxOf(TABLE_LAST_ROW, rows.size)
        val blank = listOf(TEXT, NUMBER, NUMBER, NUMBER, TEXT, TEXT_LEFT, TEXT_LEFT).map { Cell(null, it) } +
            counted.map { Cell(null, NUMBER) }
        while (rows.size < lastRow) rows += blank

        val columns = 7 + counted.size
        val categoryRange = "F3:F$lastRow"
        return Sheet(
            name = "Data",
            rows = rows,
            columnWidths = listOf(12.109375, 13.33203125, 13.33203125, 13.33203125, 17.77734375, 14.109375, 24.0) +
                counted.map { 15.109375 },
            merges = listOf("A2:G2"),
            freezeHeader = true,
            zoom = 80,
            conditionalFills = data.categories.map { c ->
                val color = CATEGORY_FILLS[c.name.lowercase()] ?: "FF%06X".format(c.color and 0xFFFFFF)
                ConditionalFill(categoryRange, c.name, color)
            },
            table = Table("A3:${XlsxWriter.columnName(columns - 1)}$lastRow", columns, "TableStyleLight15"),
        )
    }

    private fun summarySheet(data: ExportData, exported: List<Tx>, period: Period): Sheet {
        val known = data.categories.map { it.id }.toSet()
        val hasUncategorized = exported.any { it.type == TxType.EXPENSE && it.categoryId !in known }
        val labels = listOf("Bulan/Tahun", "Total Pemasukan", "Total Pengeluaran") + data.categories.map { it.name } +
            (if (hasUncategorized) listOf("(No category)") else emptyList())
        val rows = ArrayList<List<Cell?>>()
        rows += header(labels, BLUE)

        val first = period.start?.let { YearMonth.from(it) }
            ?: exported.firstOrNull()?.let { YearMonth.from(LocalDate.ofEpochDay(it.date)) }
        val last = period.end?.let { YearMonth.from(it) }
            ?: exported.lastOrNull()?.let { YearMonth.from(LocalDate.ofEpochDay(it.date)) }
        if (first != null && last != null) {
            val byMonth = exported.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.date)) }
            var month: YearMonth = first
            while (!month.isAfter(last)) {
                val txs = byMonth[month].orEmpty()
                val expenses = txs.filter { it.type == TxType.EXPENSE }
                val amounts = ArrayList<Long>()
                amounts += txs.filter { it.type == TxType.INCOME }.sumOf { it.amount }
                amounts += expenses.sumOf { it.amount }
                for (c in data.categories) amounts += expenses.filter { it.categoryId == c.id }.sumOf { it.amount }
                if (hasUncategorized) amounts += expenses.filter { it.categoryId !in known }.sumOf { it.amount }
                rows += listOf(text("${month.monthValue}/${month.year}")) + amounts.map { Cell(it, ACCOUNTING) }
                month = month.plusMonths(1)
            }
        }
        return Sheet("Summary", rows, listOf(13.44140625) + List(labels.size - 1) { 15.77734375 })
    }

    /** One table per deposito item, side by side with an empty column between them. */
    private fun depositSheet(data: ExportData, start: Long, end: Long): Sheet {
        val tables = data.depositoItems.map { item ->
            item to data.depositoEntries
                .filter { it.itemId == item.id && it.date in start..end }
                .sortedWith(compareBy({ it.date }, { it.id }))
        }
        val height = 1 + (tables.maxOfOrNull { it.second.size } ?: 0)
        val rows = List(if (tables.isEmpty()) 0 else height) { r ->
            tables.flatMapIndexed { i, (item, entries) ->
                val pair: List<Cell?> = when {
                    r == 0 -> header(listOf("Bulan/Tahun", "Saldo ${item.name}"), GREEN)
                    r <= entries.size -> {
                        val e = entries[r - 1]
                        val d = LocalDate.ofEpochDay(e.date)
                        listOf(text("${d.monthValue}/${d.year}"), number(e.amount))
                    }
                    else -> listOf(null, null)
                }
                if (i == tables.lastIndex) pair else pair + listOf(null)
            }
        }
        val widths = tables.flatMapIndexed { i, _ ->
            if (i == tables.lastIndex) listOf(11.33203125, 25.44140625) else listOf(11.33203125, 25.44140625, null)
        }
        return Sheet("Deposit", rows, widths)
    }

    private fun finalValueSheet(
        data: ExportData,
        counted: List<Wallet>,
        balances: Map<Long, Long>,
        asOfEpochDay: Long,
    ): Sheet {
        val immediate = counted.sumOf { balances.getValue(it.id) }
        val deposito = data.depositoItems.sumOf { latestEntry(data.depositoEntries, it.id, asOfEpochDay)?.amount ?: 0 }
        val label = Style(borders = Borders.THIN, align = Align.CENTER)
        val total = NUMBER.copy(align = Align.CENTER)
        val rows = ArrayList<List<Cell?>>()
        rows += header(counted.map { it.name }, YELLOW)
        rows += counted.map { number(balances[it.id]) }
        repeat(5) { rows += emptyList<Cell?>() }
        // Each total takes two merged columns, as in the original file.
        rows += listOf(Cell("Total immediate available", label), Cell(null, label), Cell("Total fund (no asset)", label), Cell(null, label))
        rows += listOf(Cell(immediate, total), Cell(null, total), Cell(immediate + deposito, total), Cell(null, total))
        return Sheet(
            name = "FinalValue",
            rows = rows,
            columnWidths = List(maxOf(counted.size, 4)) { 15.77734375 },
            merges = listOf("A8:B8", "C8:D8", "A9:B9", "C9:D9"),
        )
    }

    /** Day/month/year as text, the way dates are typed in the original file. */
    private fun formatDate(d: LocalDate) = "${d.dayOfMonth}/${d.monthValue}/${d.year}"
}
