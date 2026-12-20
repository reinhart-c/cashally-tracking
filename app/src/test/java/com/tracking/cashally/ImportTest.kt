package com.tracking.cashally

import com.tracking.cashally.backup.BackupCodec
import com.tracking.cashally.backup.BackupCrypto
import com.tracking.cashally.backup.BackupData
import com.tracking.cashally.backup.BackupException
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import com.tracking.cashally.export.Cell
import com.tracking.cashally.export.ExcelImport
import com.tracking.cashally.export.ExcelImportException
import com.tracking.cashally.export.ExportBuilder
import com.tracking.cashally.export.ExportData
import com.tracking.cashally.export.ImportedTx
import com.tracking.cashally.export.Sheet
import com.tracking.cashally.export.XlsxReader
import com.tracking.cashally.export.XlsxWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

class ImportTest {
    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).toEpochDay()

    private val wallets = listOf(
        Wallet(id = 1, name = "Cash", initialBalance = 1000, color = 0xFF112233.toInt()),
        Wallet(id = 2, name = "Bank", sortIndex = 1),
        Wallet(id = 3, name = "Gold", isAsset = true, sortIndex = 2),
    )
    private val categories = listOf(Category(id = 1, name = "Food", color = 5), Category(id = 2, name = "Hobby", color = 6, sortIndex = 1))
    private val transactions = listOf(
        Tx(id = 1, date = day(9, 30), type = TxType.INCOME, amount = 5000, walletId = 2, categoryId = 2),
        Tx(id = 3, date = day(10, 5), type = TxType.TRANSFER, amount = 700, walletId = 2, toWalletId = 1, sortIndex = 2),
        Tx(id = 2, date = day(10, 5), type = TxType.EXPENSE, amount = 300, walletId = 1, categoryId = 1, description = "Lunch & <tea>", sortIndex = 1),
        Tx(id = 4, date = day(12, 1), type = TxType.EXPENSE, amount = 100, walletId = 3, categoryId = 2),
    )
    private val depositoItems = listOf(
        DepositoItem(id = 1, name = "Deposit Blu (tanggal 1)"),
        DepositoItem(id = 2, name = "Deposit Blu (tanggal 8)"),
        DepositoItem(id = 3, name = "Empty one"),
    )
    private val depositoEntries = listOf(
        DepositoEntry(id = 1, itemId = 1, date = day(9, 1), amount = 9_000),
        DepositoEntry(id = 2, itemId = 1, date = day(11, 1), amount = 10_000),
        DepositoEntry(id = 3, itemId = 2, date = day(10, 8), amount = 2_000),
    )
    private val presets = listOf(
        Preset(id = 1, name = "Rent", type = TxType.EXPENSE, amount = 900, walletId = 2, categoryId = 1, description = "Monthly"),
        Preset(id = 2, name = "Top up", type = TxType.TRANSFER, walletId = 2, toWalletId = 1),
    )

    private fun xlsx(sheets: List<Sheet>) = ByteArrayOutputStream().also { XlsxWriter.write(sheets, it) }.toByteArray()

    private fun exported(): ByteArray {
        val data = ExportData(wallets, categories, transactions, depositoItems, depositoEntries)
        return xlsx(ExportBuilder.build(data, Period(PeriodType.ALL, LocalDate.of(2026, 12, 20)), LocalDate.of(2026, 12, 20)).sheets)
    }

    // Excel

    @Test
    fun anExportedFileImportsBackToTheSameData() {
        val data = ExcelImport.parse(XlsxReader.read(ByteArrayInputStream(exported())))

        // Only counted wallets have a column. The asset comes back through its transaction.
        assertEquals(listOf("Cash" to 1000L, "Bank" to 0L), data.wallets)
        assertEquals(
            listOf(
                ImportedTx(day(9, 30), TxType.INCOME, 5000, "Bank", null, "Hobby", ""),
                ImportedTx(day(10, 5), TxType.EXPENSE, 300, "Cash", null, "Food", "Lunch & <tea>"),
                ImportedTx(day(10, 5), TxType.TRANSFER, 700, "Bank", "Cash", null, ""),
                ImportedTx(day(12, 1), TxType.EXPENSE, 100, "Gold", null, "Hobby", ""),
            ),
            data.transactions,
        )
        assertEquals(listOf("Deposit Blu (tanggal 1)", "Deposit Blu (tanggal 8)", "Empty one"), data.depositos.map { it.name })
        // The sheet keeps month and year only, so the day comes from the number in the name.
        assertEquals(listOf(day(9, 1) to 9_000L, day(11, 1) to 10_000L), data.depositos[0].entries)
        assertEquals(listOf(day(10, 8) to 2_000L), data.depositos[1].entries)
        assertTrue(data.depositos[2].entries.isEmpty())
    }

    @Test
    fun theOriginalExcelFileImports() {
        val file = File("../.claude/references/CurrentSystem.xlsx")
        assumeTrue(file.exists())
        val data = file.inputStream().use { ExcelImport.parse(XlsxReader.read(it)) }

        assertEquals(10, data.wallets.size)
        assertEquals("Blu (Tabungan)" to 0L, data.wallets.first())
        assertEquals("ShopeePay", data.wallets.last().first)
        assertTrue(data.transactions.isEmpty())
        // Its deposit tables are stacked in pairs, and have months but no balances yet.
        assertEquals(
            listOf("Deposit Blu (tanggal 1)", "Deposit Blu (tanggal 8)", "Deposit Blu (tanggal 16)", "Deposit Blu (tanggal 24)"),
            data.depositos.map { it.name },
        )
        assertTrue(data.depositos.all { it.entries.isEmpty() })
    }

    @Test
    fun datesStoredByExcelAsNumbersAreRead() {
        val header = listOf("Tanggal", "Pemasukan", "Pengeluaran", "Pindah dana", "Wallet", "Kategori", "Keterangan", "Cash").map { Cell(it) }
        // 46376 is 20 December 2026 in Excel's day count.
        val row = listOf(Cell(46376), Cell(null), Cell("12.500"), Cell(null), Cell("Cash"))
        val data = ExcelImport.parse(XlsxReader.read(ByteArrayInputStream(xlsx(listOf(Sheet("Data", listOf(header, row)))))))

        assertEquals(listOf(ImportedTx(day(12, 20), TxType.EXPENSE, 12_500, "Cash", null, null, "")), data.transactions)
    }

    @Test
    fun aRowThatCantBeUnderstoodStopsTheImportAndNamesTheRow() {
        val header = listOf("Tanggal", "Pemasukan", "Pengeluaran", "Pindah dana", "Wallet").map { Cell(it) }
        fun messageFor(vararg row: Any?): String = try {
            ExcelImport.parse(XlsxReader.read(ByteArrayInputStream(xlsx(listOf(Sheet("Data", listOf(header, row.map { Cell(it) })))))))
            fail("expected the import to be refused")
            ""
        } catch (e: ExcelImportException) {
            e.message!!
        }

        assertTrue(messageFor("soon", 100, null, null, "Cash").startsWith("Row 2 can't be imported: the date"))
        assertTrue(messageFor("1/2/2026", 100, 50, null, "Cash").contains("exactly one"))
        assertTrue(messageFor("1/2/2026", null, null, null, "Cash").contains("exactly one"))
        assertTrue(messageFor("1/2/2026", 100, null, null, null).contains("wallet is empty"))
        assertTrue(messageFor("1/2/2026", null, null, 100, "Cash").contains("From -> To"))
    }

    @Test
    fun aFileThatIsNotTheTemplateIsRefused() {
        fun refused(bytes: ByteArray) = try {
            ExcelImport.parse(XlsxReader.read(ByteArrayInputStream(bytes)))
            false
        } catch (e: ExcelImportException) {
            true
        }
        assertTrue(refused("not a zip at all".toByteArray()))
        assertTrue(refused(xlsx(listOf(Sheet("Budget", listOf(listOf(Cell("Month"), Cell("Total"))))))))
    }

    // Backup

    private val backup = BackupData(wallets, categories, transactions, depositoItems, depositoEntries, presets)

    @Test
    fun aBackupRestoresEveryRowExactly() {
        val file = BackupCrypto.encrypt(BackupCodec.encode(backup), "K7QMD-2XHRP-9FWTB-ALC4E")
        val restored = BackupCodec.decode(BackupCrypto.decrypt(file, "K7QMD-2XHRP-9FWTB-ALC4E"))

        assertEquals(wallets, restored.wallets)
        assertEquals(categories, restored.categories)
        assertEquals(transactions, restored.transactions)
        assertEquals(depositoItems, restored.depositoItems)
        assertEquals(depositoEntries, restored.depositoEntries)
        assertEquals(presets, restored.presets)
    }

    @Test
    fun theBackupFileDoesNotShowItsContents() {
        val file = BackupCrypto.encrypt(BackupCodec.encode(backup), "some key 123")
        val asText = String(file, Charsets.ISO_8859_1)

        assertTrue(asText.startsWith("CASHALLY"))
        assertFalse(asText.contains("Lunch"))
        assertFalse(asText.contains("wallets"))
        // A fresh salt and nonce each time, so two backups of the same data differ.
        assertFalse(file.contentEquals(BackupCrypto.encrypt(BackupCodec.encode(backup), "some key 123")))
    }

    @Test
    fun aBackupOnlyOpensWithItsOwnKeyAndUnchanged() {
        val file = BackupCrypto.encrypt(BackupCodec.encode(backup), "the right key")
        fun refused(bytes: ByteArray, key: String) = try {
            BackupCrypto.decrypt(bytes, key)
            null
        } catch (e: BackupException) {
            e.message
        }

        assertTrue(refused(file, "the wrong key")!!.contains("key doesn't match"))
        assertTrue(refused(file, "The right key")!!.contains("key doesn't match"))
        val changed = file.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertTrue(refused(changed, "the right key")!!.contains("key doesn't match"))
        val changedSalt = file.clone().also { it[12] = (it[12] + 1).toByte() }
        assertTrue(refused(changedSalt, "the right key") != null)
        assertEquals("This file is not a CashAlly backup.", refused(exported(), "the right key"))
        assertArrayEquals(BackupCodec.encode(backup), BackupCrypto.decrypt(file, "the right key"))
    }

    @Test
    fun generatedKeysAreRandomAndEasyToCopy() {
        val keys = List(50) { BackupCrypto.newKey() }
        assertEquals(50, keys.toSet().size)
        assertTrue(keys.all { Regex("([A-HJ-NP-Z2-9]{5}-){3}[A-HJ-NP-Z2-9]{5}").matches(it) })
    }
}
