package com.tracking.cashally.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Wallets
    @Query("SELECT * FROM wallets ORDER BY sortIndex, id")
    fun wallets(): Flow<List<Wallet>>

    @Query("SELECT * FROM wallets ORDER BY sortIndex, id")
    suspend fun walletList(): List<Wallet>

    @Insert suspend fun insert(wallet: Wallet): Long
    @Update suspend fun update(wallet: Wallet)
    @Update suspend fun updateWallets(wallets: List<Wallet>)
    @Delete suspend fun delete(wallet: Wallet)

    // Categories
    @Query("SELECT * FROM categories ORDER BY sortIndex, id")
    fun categories(): Flow<List<Category>>

    @Query("SELECT * FROM categories ORDER BY sortIndex, id")
    suspend fun categoryList(): List<Category>

    @Insert suspend fun insert(category: Category): Long
    @Update suspend fun update(category: Category)
    @Delete suspend fun delete(category: Category)

    // Transactions
    @Query("SELECT * FROM transactions ORDER BY date DESC, sortIndex DESC, id DESC")
    fun transactions(): Flow<List<Tx>>

    @Query("SELECT * FROM transactions")
    suspend fun transactionList(): List<Tx>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun transaction(id: Long): Tx?

    @Query("SELECT MAX(sortIndex) FROM transactions WHERE date = :date")
    suspend fun maxSortIndex(date: Long): Long?

    @Query("SELECT COUNT(*) FROM transactions WHERE walletId = :walletId OR toWalletId = :walletId")
    suspend fun countTransactionsUsingWallet(walletId: Long): Int

    @Insert suspend fun insert(tx: Tx): Long
    @Update suspend fun update(tx: Tx)
    @Delete suspend fun delete(tx: Tx)

    @Query("UPDATE transactions SET date = :date, sortIndex = :sortIndex WHERE id = :id")
    suspend fun moveTransaction(id: Long, date: Long, sortIndex: Long)

    @Query("DELETE FROM transactions WHERE id IN (:ids)")
    suspend fun deleteTransactions(ids: List<Long>)

    @Query("UPDATE transactions SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategoryFromTransactions(categoryId: Long)

    // Deposito
    @Query("SELECT * FROM deposito_items ORDER BY id")
    fun depositoItems(): Flow<List<DepositoItem>>

    @Query("SELECT * FROM deposito_items ORDER BY id")
    suspend fun depositoItemList(): List<DepositoItem>

    @Query("SELECT * FROM deposito_entries ORDER BY date DESC, id DESC")
    fun depositoEntries(): Flow<List<DepositoEntry>>

    @Query("SELECT * FROM deposito_entries")
    suspend fun depositoEntryList(): List<DepositoEntry>

    @Insert suspend fun insert(item: DepositoItem): Long
    @Update suspend fun update(item: DepositoItem)
    @Delete suspend fun delete(item: DepositoItem)
    @Insert suspend fun insert(entry: DepositoEntry): Long
    @Delete suspend fun delete(entry: DepositoEntry)

    @Query("DELETE FROM deposito_entries WHERE itemId = :itemId")
    suspend fun deleteEntriesOf(itemId: Long)

    // Presets
    @Query("SELECT * FROM presets ORDER BY name COLLATE NOCASE")
    fun presets(): Flow<List<Preset>>

    @Insert suspend fun insert(preset: Preset): Long
    @Update suspend fun update(preset: Preset)
    @Delete suspend fun delete(preset: Preset)

    @Query("UPDATE presets SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategoryFromPresets(categoryId: Long)

    @Query("UPDATE presets SET walletId = NULL WHERE walletId = :walletId")
    suspend fun clearWalletFromPresets(walletId: Long)

    @Query("UPDATE presets SET toWalletId = NULL WHERE toWalletId = :walletId")
    suspend fun clearToWalletFromPresets(walletId: Long)

    @Query("SELECT * FROM presets")
    suspend fun presetList(): List<Preset>

    // Import: whole tables are replaced.
    @Insert suspend fun insertWallets(wallets: List<Wallet>)
    @Insert suspend fun insertCategories(categories: List<Category>)
    @Insert suspend fun insertTransactions(transactions: List<Tx>)
    @Insert suspend fun insertDepositoItems(items: List<DepositoItem>)
    @Insert suspend fun insertDepositoEntries(entries: List<DepositoEntry>)
    @Insert suspend fun insertPresets(presets: List<Preset>)

    @Query("DELETE FROM wallets") suspend fun deleteAllWallets()
    @Query("DELETE FROM categories") suspend fun deleteAllCategories()
    @Query("DELETE FROM transactions") suspend fun deleteAllTransactions()
    @Query("DELETE FROM deposito_items") suspend fun deleteAllDepositoItems()
    @Query("DELETE FROM deposito_entries") suspend fun deleteAllDepositoEntries()
    @Query("DELETE FROM presets") suspend fun deleteAllPresets()
}
