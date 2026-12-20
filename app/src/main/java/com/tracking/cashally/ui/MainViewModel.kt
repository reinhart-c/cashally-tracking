package com.tracking.cashally.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.tracking.cashally.data.AppDatabase
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.effectOn
import com.tracking.cashally.export.ExportBuilder
import com.tracking.cashally.export.ExportData
import com.tracking.cashally.export.XlsxWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A transaction's new place after a drag. */
data class TxMove(val id: Long, val date: Long, val sortIndex: Long)

class ExportRequest(val period: Period, val deleteAfter: Boolean)

/**
 * The single view model. The app keeps every table in memory as a StateFlow
 * and derives balances and summaries from them in the UI (see domain/Finance.kt).
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val dao = db.dao()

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
                val out = getApplication<Application>().contentResolver.openOutputStream(uri)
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
