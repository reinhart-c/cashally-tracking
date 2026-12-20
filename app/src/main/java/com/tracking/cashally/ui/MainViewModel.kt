package com.tracking.cashally.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.tracking.cashally.backup.BackupCodec
import com.tracking.cashally.backup.BackupCrypto
import com.tracking.cashally.backup.BackupData
import com.tracking.cashally.backup.BackupException
import com.tracking.cashally.data.AppDatabase
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.data.paletteColor
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.effectOn
import com.tracking.cashally.export.ExportBuilder
import com.tracking.cashally.export.ExcelImport
import com.tracking.cashally.export.ExcelImportException
import com.tracking.cashally.export.ExportData
import com.tracking.cashally.export.XlsxReader
import com.tracking.cashally.export.XlsxWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A transaction's new place after a drag. */
data class TxMove(val id: Long, val date: Long, val sortIndex: Long)

class ExportRequest(val period: Period, val deleteAfter: Boolean)

private const val PREF_KEY = "key"

/**
 * The single view model. The app keeps every table in memory as a StateFlow
 * and derives balances and summaries from them in the UI (see domain/Finance.kt).
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val dao = db.dao()
    private val resolver get() = getApplication<Application>().contentResolver

    val wallets = dao.wallets().state()
    val categories = dao.categories().state()
    /** Newest first. */
    val transactions = dao.transactions().state()
    val depositoItems = dao.depositoItems().state()
    val depositoEntries = dao.depositoEntries().state()
    val presets = dao.presets().state()

    /** Short notices for the snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** The export waiting for the user to pick a file. Kept here so it survives rotation. */
    var pendingExport: ExportRequest? = null

    private fun <T> Flow<List<T>>.state(): StateFlow<List<T>> =
        stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: Exception) {
            messages.emit("Something went wrong: ${e.message}")
        }
    }

    // Transactions

    fun saveTransaction(tx: Tx) = launch {
        db.withTransaction {
            val old = if (tx.id == 0L) null else dao.transaction(tx.id)
            // A new transaction, or one moved to another date, goes on top of its date.
            val sortIndex =
                if (old != null && old.date == tx.date) old.sortIndex else (dao.maxSortIndex(tx.date) ?: 0) + 1
            val saved = tx.copy(sortIndex = sortIndex)
            if (old == null) dao.insert(saved.copy(id = 0)) else dao.update(saved)
        }
    }

    fun deleteTransaction(tx: Tx) = launch { dao.delete(tx) }

    fun moveTransactions(moves: List<TxMove>) = launch {
        db.withTransaction { moves.forEach { dao.moveTransaction(it.id, it.date, it.sortIndex) } }
    }

    /**
     * Deletes transactions but keeps wallet balances as they are, by folding the
     * deleted transactions into each wallet's starting balance.
     */
    private suspend fun removeKeepingBalances(txs: List<Tx>) = db.withTransaction {
        val updated = dao.walletList().filter { !it.isAsset }.map { w ->
            w.copy(initialBalance = w.initialBalance + txs.sumOf { it.effectOn(w.id) })
        }
        dao.updateWallets(updated)
        txs.map { it.id }.chunked(500).forEach { dao.deleteTransactions(it) }
    }

    fun resetHistory(keepBalances: Boolean) = launch {
        val txs = dao.transactionList()
        if (keepBalances) {
            removeKeepingBalances(txs)
        } else {
            db.withTransaction {
                dao.updateWallets(dao.walletList().map { it.copy(initialBalance = 0) })
                txs.map { it.id }.chunked(500).forEach { dao.deleteTransactions(it) }
            }
        }
        messages.emit("Deleted ${txs.size} transactions")
    }

    // Export

    fun export(uri: Uri, request: ExportRequest) = viewModelScope.launch {
        val export = try {
            withContext(Dispatchers.IO) {
                val data = ExportData(
                    wallets = dao.walletList(),
                    categories = dao.categoryList(),
                    transactions = dao.transactionList(),
                    depositoItems = dao.depositoItemList(),
                    depositoEntries = dao.depositoEntryList(),
                )
                val export = ExportBuilder.build(data, request.period, LocalDate.now())
                val out = resolver.openOutputStream(uri)
                    ?: error("the file could not be opened")
                out.use { XlsxWriter.write(export.sheets, it) }
                export
            }
        } catch (e: Exception) {
            messages.emit("Export failed: ${e.message}")
            return@launch
        }
        // Only delete once the file is safely written.
        val count = export.exportedTransactions.size
        if (request.deleteAfter && count > 0) {
            try {
                removeKeepingBalances(export.exportedTransactions)
                messages.emit("Exported $count transactions and removed them from the app")
            } catch (e: Exception) {
                messages.emit("Exported $count transactions, but removing them failed: ${e.message}")
            }
        } else {
            messages.emit("Exported $count transactions")
        }
    }

    // Encrypted backup

    private val prefs = app.getSharedPreferences("backup", Context.MODE_PRIVATE)

    /** The key backups are encrypted with. Made on first run, and the user can replace it. */
    val backupKey = MutableStateFlow(
        prefs.getString(PREF_KEY, null) ?: BackupCrypto.newKey().also { prefs.edit().putString(PREF_KEY, it).apply() },
    )

    fun setBackupKey(key: String) {
        val trimmed = key.trim()
        prefs.edit().putString(PREF_KEY, trimmed).apply()
        backupKey.value = trimmed
    }

    fun exportBackup(uri: Uri) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                val data = db.withTransaction {
                    BackupData(
                        dao.walletList(), dao.categoryList(), dao.transactionList(),
                        dao.depositoItemList(), dao.depositoEntryList(), dao.presetList(),
                    )
                }
                val file = BackupCrypto.encrypt(BackupCodec.encode(data), backupKey.value)
                val out = resolver.openOutputStream(uri) ?: error("the file could not be opened")
                out.use { it.write(file) }
            }
            messages.emit("Backup saved. Keep the backup key: the file can't be opened without it")
        } catch (e: Exception) {
            messages.emit("Backup failed: ${e.message}")
        }
    }

    /** Replaces everything in the app with the backup's contents. */
    fun importBackup(uri: Uri) = viewModelScope.launch {
        try {
            val data = withContext(Dispatchers.IO) {
                val file = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("the file could not be opened")
                BackupCodec.decode(BackupCrypto.decrypt(file, backupKey.value))
            }
            db.withTransaction {
                dao.deleteAllTransactions()
                dao.deleteAllPresets()
                dao.deleteAllDepositoEntries()
                dao.deleteAllDepositoItems()
                dao.deleteAllCategories()
                dao.deleteAllWallets()
                dao.insertWallets(data.wallets)
                dao.insertCategories(data.categories)
                dao.insertTransactions(data.transactions)
                dao.insertDepositoItems(data.depositoItems)
                dao.insertDepositoEntries(data.depositoEntries)
                dao.insertPresets(data.presets)
            }
            messages.emit("Backup imported: ${data.transactions.size} transactions, ${data.wallets.size} wallets")
        } catch (e: BackupException) {
            messages.emit(e.message ?: "Import failed")
        } catch (e: Exception) {
            messages.emit("Import failed: ${e.message}")
        }
    }

    // Excel import

    /**
     * Replaces the transactions and deposito with the ones in an Excel file laid out like the export.
     * The file has no colours, presets or ids, so wallets and categories are matched by name:
     * existing ones are kept (a wallet with a balance column takes its starting balance from the file)
     * and missing ones are added. A wallet without a balance column is added as an asset.
     */
    fun importExcel(uri: Uri) = viewModelScope.launch {
        try {
            val data = withContext(Dispatchers.IO) {
                val input = resolver.openInputStream(uri) ?: error("the file could not be opened")
                input.use { ExcelImport.parse(XlsxReader.read(it)) }
            }
            db.withTransaction {
                val wallets = dao.walletList().associateByTo(LinkedHashMap()) { it.name.trim().lowercase() }
                var nextSort = (wallets.values.maxOfOrNull { it.sortIndex } ?: -1) + 1
                suspend fun addWallet(name: String, isAsset: Boolean, initial: Long): Wallet {
                    val wallet = Wallet(
                        name = name, isAsset = isAsset, initialBalance = initial,
                        sortIndex = nextSort++, color = paletteColor(wallets.size),
                    )
                    return wallet.copy(id = dao.insert(wallet)).also { wallets[name.lowercase()] = it }
                }
                for ((name, initial) in data.wallets) {
                    val existing = wallets[name.lowercase()]
                    if (existing == null) {
                        addWallet(name, isAsset = false, initial = initial)
                    } else {
                        val updated = existing.copy(isAsset = false, initialBalance = initial)
                        dao.update(updated)
                        wallets[name.lowercase()] = updated
                    }
                }
                suspend fun walletId(name: String) =
                    (wallets[name.lowercase()] ?: addWallet(name, isAsset = true, initial = 0)).id

                val categories = dao.categoryList().associateByTo(LinkedHashMap()) { it.name.trim().lowercase() }
                suspend fun categoryId(name: String): Long = categories.getOrPut(name.lowercase()) {
                    val category = Category(
                        name = name, color = paletteColor(categories.size),
                        sortIndex = (categories.values.maxOfOrNull { it.sortIndex } ?: -1) + 1,
                    )
                    category.copy(id = dao.insert(category))
                }.id

                // Rows are oldest first, and the row order within a day becomes the order in the app.
                val sortIndexes = HashMap<Long, Long>()
                val transactions = data.transactions.map { tx ->
                    val sortIndex = (sortIndexes[tx.date] ?: 0) + 1
                    sortIndexes[tx.date] = sortIndex
                    Tx(
                        date = tx.date, type = tx.type, amount = tx.amount,
                        walletId = walletId(tx.wallet), toWalletId = tx.toWallet?.let { walletId(it) },
                        categoryId = tx.category?.let { categoryId(it) },
                        description = tx.description, sortIndex = sortIndex,
                    )
                }
                dao.deleteAllTransactions()
                transactions.chunked(500).forEach { dao.insertTransactions(it) }

                dao.deleteAllDepositoEntries()
                dao.deleteAllDepositoItems()
                for (deposito in data.depositos) {
                    val itemId = dao.insert(DepositoItem(name = deposito.name))
                    dao.insertDepositoEntries(deposito.entries.map { (date, amount) -> DepositoEntry(itemId = itemId, date = date, amount = amount) })
                }
            }
            messages.emit("Imported ${data.transactions.size} transactions and ${data.depositos.size} deposito from Excel")
        } catch (e: ExcelImportException) {
            messages.emit(e.message ?: "Import failed")
        } catch (e: Exception) {
            messages.emit("Import failed: ${e.message}")
        }
    }

    // Wallets

    fun saveWallet(wallet: Wallet) = launch {
        if (wallet.id == 0L) dao.insert(wallet.copy(sortIndex = (wallets.value.maxOfOrNull { it.sortIndex } ?: -1) + 1))
        else dao.update(wallet)
    }

    fun deleteWallet(wallet: Wallet) = launch {
        val used = dao.countTransactionsUsingWallet(wallet.id)
        if (used > 0) {
            messages.emit("\"${wallet.name}\" is used by $used transactions, so it can't be deleted")
            return@launch
        }
        db.withTransaction {
            dao.clearWalletFromPresets(wallet.id)
            dao.clearToWalletFromPresets(wallet.id)
            dao.delete(wallet)
        }
    }

    // Categories

    fun saveCategory(category: Category) = launch {
        if (category.id == 0L) {
            dao.insert(category.copy(sortIndex = (categories.value.maxOfOrNull { it.sortIndex } ?: -1) + 1))
        } else {
            dao.update(category)
        }
    }

    /** Transactions of a deleted category stay, shown without a category. */
    fun deleteCategory(category: Category) = launch {
        db.withTransaction {
            dao.clearCategoryFromTransactions(category.id)
            dao.clearCategoryFromPresets(category.id)
            dao.delete(category)
        }
    }

    // Deposito

    fun saveDepositoItem(item: DepositoItem) = launch { if (item.id == 0L) dao.insert(item) else dao.update(item) }

    fun deleteDepositoItem(item: DepositoItem) = launch {
        db.withTransaction {
            dao.deleteEntriesOf(item.id)
            dao.delete(item)
        }
    }

    fun addDepositoEntry(entry: DepositoEntry) = launch { dao.insert(entry) }
    fun deleteDepositoEntry(entry: DepositoEntry) = launch { dao.delete(entry) }

    // Presets

    fun savePreset(preset: Preset) = launch { if (preset.id == 0L) dao.insert(preset) else dao.update(preset) }
    fun deletePreset(preset: Preset) = launch { dao.delete(preset) }
}
