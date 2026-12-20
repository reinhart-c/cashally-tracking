package com.tracking.cashally.export

import com.tracking.cashally.data.TxType
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth

/** A transaction row of the Data sheet. Wallets and the category are still names, not ids. */
data class ImportedTx(
    val date: Long,
    val type: TxType,
    val amount: Long,
    val wallet: String,
    val toWallet: String?,
    val category: String?,
    val description: String,
)

/** One table of the Deposit sheet. [entries] are (epoch day, amount). */
data class ImportedDeposito(val name: String, val entries: List<Pair<Long, Long>>)

/**
 * What an Excel file in the template's layout holds.
 * [wallets] are the balance columns of the Data sheet with their "Initial Value", in column order.
 * A wallet named on a transaction but without a column is an asset.
 */
class ExcelData(
    val wallets: List<Pair<String, Long>>,
    val transactions: List<ImportedTx>,
    val depositos: List<ImportedDeposito>,
)

/**
 * Reads a workbook laid out like the app's export (and the Excel file the app replaces).
 * Only the Data and Deposit sheets are used: Summary and FinalValue are derived from them.
 * Any row that can't be understood stops the import, so nothing is imported half-way.
 */
object ExcelImport {
    private const val FIRST_WALLET_COLUMN = 7

    fun parse(sheets: List<SheetCells>): ExcelData {
        val data = sheets.firstOrNull { it.name.equals("Data", ignoreCase = true) } ?: sheets.firstOrNull()
        if (data == null || !data.text(0, 0).equals("Tanggal", ignoreCase = true)) {
            throw ExcelImportException(
                "This Excel file doesn't have the expected layout. It needs a \"Data\" sheet whose first column is \"Tanggal\".",
            )
        }
        val walletColumns = generateSequence(FIRST_WALLET_COLUMN) { it + 1 }
            .takeWhile { data.text(0, it) != null }
            .toList()
        val hasInitial = data.text(1, 0).equals("Initial Value", ignoreCase = true)
        val wallets = walletColumns.map { c ->
            data.text(0, c)!! to (if (hasInitial) amount(data, 1, c, "starting balance") ?: 0 else 0)
        }

        val transactions = ArrayList<ImportedTx>()
        for (r in (if (hasInitial) 2 else 1)..data.lastRow) {
            // The template keeps empty, bordered rows down to row 500.
            if ((0..6).all { data[r, it] == null }) continue
            transactions += transaction(data, r)
        }

        val deposit = sheets.firstOrNull { it.name.equals("Deposit", ignoreCase = true) }
        return ExcelData(wallets, transactions, deposit?.let(::depositos) ?: emptyList())
    }

    private fun transaction(data: SheetCells, r: Int): ImportedTx {
        val row = r + 1
        val date = date(data[r, 0]) ?: fail(row, "the date \"${data.text(r, 0) ?: ""}\" is not a date like 31/12/2026")
        val amounts = listOf(TxType.INCOME, TxType.EXPENSE, TxType.TRANSFER)
            .mapIndexedNotNull { i, type -> amount(data, r, i + 1, "amount")?.takeIf { it != 0L }?.let { type to it } }
        if (amounts.size != 1) fail(row, "it needs exactly one of Pemasukan, Pengeluaran and Pindah dana")
        val (type, value) = amounts.single()
        if (value < 0) fail(row, "the amount is negative")
        val wallet = data.text(r, 4) ?: fail(row, "the wallet is empty")
        val (from, to) = if (type == TxType.TRANSFER) {
            val names = wallet.split("->").map { it.trim() }
            if (names.size != 2 || names.any { it.isEmpty() }) fail(row, "a transfer's wallet must look like \"From -> To\"")
            names[0] to names[1]
        } else {
            wallet to null
        }
        return ImportedTx(date, type, value, from, to, data.text(r, 5), data.text(r, 6) ?: "")
    }

    /**
     * Deposit tables can sit anywhere on the sheet: the original stacks them in pairs and the app
     * puts them side by side. Each is a "Bulan/Tahun" header with "Saldo <name>" to its right.
     */
    private fun depositos(sheet: SheetCells): List<ImportedDeposito> {
        val headers = sheet.cells()
            .filter { (r, c, v) ->
                v is String && v.trim().startsWith("Saldo ", ignoreCase = true) &&
                    c > 0 && sheet.text(r, c - 1).equals("Bulan/Tahun", ignoreCase = true)
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .toList()
        return headers.map { (headerRow, column, title) ->
            val name = (title as String).trim().substring("Saldo ".length).trim()
            // The sheet only keeps month and year. The day is taken from a number in the name
            // ("tanggal 8", "8th"), because that is how the original names its deposito.
            val day = Regex("\\d{1,2}").findAll(name).lastOrNull()?.value?.toInt()?.takeIf { it in 1..31 } ?: 1
            val entries = ArrayList<Pair<Long, Long>>()
            var r = headerRow + 1
            while (r <= sheet.lastRow) {
                val month = sheet[r, column - 1] ?: break
                if (month is String && month.trim().equals("Bulan/Tahun", ignoreCase = true)) break
                val yearMonth = month(month)
                    ?: fail(r + 1, "\"${sheet.text(r, column - 1)}\" on the Deposit sheet is not a month like 12/2026")
                amount(sheet, r, column, "deposit balance")?.let {
                    entries += yearMonth.atDay(minOf(day, yearMonth.lengthOfMonth())).toEpochDay() to it
                }
                r++
            }
            ImportedDeposito(name, entries)
        }
    }

    private fun fail(row: Int, problem: String): Nothing = throw ExcelImportException("Row $row can't be imported: $problem.")

    /** Excel counts days from 30 December 1899. */
    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

    /** A date typed as day/month/year, as year-month-day, or stored by Excel as a real date. */
    private fun date(value: Any?): Long? = try {
        when (value) {
            is Double -> EXCEL_EPOCH.plusDays(value.toLong()).takeIf { it.year in 1990..2200 }?.toEpochDay()
            is String -> {
                val parts = value.trim().split('/', '-', '.').map { it.trim().toInt() }
                when {
                    parts.size != 3 -> null
                    parts[0] > 31 -> LocalDate.of(parts[0], parts[1], parts[2]).toEpochDay()
                    else -> LocalDate.of(parts[2], parts[1], parts[0]).toEpochDay()
                }
            }
            else -> null
        }
    } catch (e: NumberFormatException) {
        null
    } catch (e: DateTimeException) {
        null
    }

    private fun month(value: Any): YearMonth? = try {
        when (value) {
            is Double -> EXCEL_EPOCH.plusDays(value.toLong()).takeIf { it.year in 1990..2200 }?.let { YearMonth.from(it) }
            is String -> value.trim().split('/', '-').map { it.trim().toInt() }
                .takeIf { it.size == 2 }?.let { YearMonth.of(it[1], it[0]) }
            else -> null
        }
    } catch (e: NumberFormatException) {
        null
    } catch (e: DateTimeException) {
        null
    }

    /** A whole amount. Text such as "10.000" or "Rp 10,000" is read by its digits. */
    private fun amount(sheet: SheetCells, r: Int, c: Int, what: String): Long? = when (val v = sheet[r, c]) {
        null -> null
        is Double -> Math.round(v)
        else -> {
            val s = v.toString().trim()
            val digits = s.filter { it.isDigit() }
            when {
                s.isEmpty() || s == "-" -> null
                digits.isEmpty() || digits.length > 15 || s.any { it.isLetter() && it !in "Rp" } ->
                    fail(r + 1, "the $what \"$s\" is not a number")
                else -> digits.toLong() * (if (s.startsWith("-") || s.startsWith("(")) -1 else 1)
            }
        }
    }
}
