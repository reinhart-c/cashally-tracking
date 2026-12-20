package com.tracking.cashally.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxType { INCOME, EXPENSE, TRANSFER }

/**
 * A wallet. When [isAsset] is true it is only a label for the log:
 * it has no balance and is left out of every total.
 */
@Entity(tableName = "wallets")
data class Wallet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isAsset: Boolean = false,
    /** Balance before the first transaction still stored in the app. */
    val initialBalance: Long = 0,
    val sortIndex: Int = 0,
    /** ARGB, used wherever the wallet's name is shown. */
    val color: Int = PALETTE[0],
)

@Entity(tableName = "categories")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** ARGB. */
    val color: Int,
    val sortIndex: Int = 0,
)

/**
 * Amounts are whole currency units (rupiah). Dates are epoch days.
 * Display order is date, then [sortIndex], so the user can reorder freely.
 */
@Entity(tableName = "transactions", indices = [Index("date")])
data class Tx(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long,
    val type: TxType,
    val amount: Long,
    /** Source wallet for a transfer, otherwise the wallet used. */
    val walletId: Long,
    /** Destination wallet. Only set for a transfer. */
    val toWalletId: Long? = null,
    val categoryId: Long? = null,
    val description: String = "",
    val sortIndex: Long = 0,
)

@Entity(tableName = "deposito_items")
data class DepositoItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

/** One recorded balance of a deposito item on a date. */
@Entity(tableName = "deposito_entries", indices = [Index("itemId")])
data class DepositoEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val date: Long,
    val amount: Long,
)

/** A template for a recurring transaction. Empty fields are left for the user to fill. */
@Entity(tableName = "presets")
data class Preset(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TxType,
    val amount: Long? = null,
    val walletId: Long? = null,
    val toWalletId: Long? = null,
    val categoryId: Long? = null,
    val description: String = "",
)
