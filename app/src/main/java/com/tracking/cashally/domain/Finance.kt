package com.tracking.cashally.domain

import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** How much this transaction changes the balance of [walletId]. */
fun Tx.effectOn(walletId: Long): Long = when (type) {
    TxType.INCOME -> if (this.walletId == walletId) amount else 0
    TxType.EXPENSE -> if (this.walletId == walletId) -amount else 0
    TxType.TRANSFER ->
        (if (this.walletId == walletId) -amount else 0) + (if (toWalletId == walletId) amount else 0)
}

/** Oldest first, in the order the user arranged them. */
val CHRONOLOGICAL: Comparator<Tx> = compareBy({ it.date }, { it.sortIndex }, { it.id })

/** Current balance of every non-asset wallet, by wallet id. */
fun walletBalances(wallets: List<Wallet>, txs: List<Tx>): Map<Long, Long> {
    val balances = wallets.filter { !it.isAsset }.associateTo(LinkedHashMap()) { it.id to it.initialBalance }
    for (tx in txs) {
        balances.computeIfPresent(tx.walletId) { id, b -> b + tx.effectOn(id) }
        val to = tx.toWalletId
        if (to != null && to != tx.walletId) balances.computeIfPresent(to) { id, b -> b + tx.effectOn(id) }
    }
    return balances
}

data class CategoryTotal(val category: Category?, val income: Long, val expense: Long)

data class Summary(val income: Long, val expense: Long, val byCategory: List<CategoryTotal>) {
    val net: Long get() = income - expense
}

/** Income and expense totals. Transfers only move money, so they are not counted. */
fun summarize(txs: List<Tx>, categories: List<Category>): Summary {
    val income = HashMap<Long?, Long>()
    val expense = HashMap<Long?, Long>()
    val known = categories.map { it.id }.toSet()
    for (tx in txs) {
        val key = tx.categoryId?.takeIf { it in known }
        when (tx.type) {
            TxType.INCOME -> income.merge(key, tx.amount, Long::plus)
            TxType.EXPENSE -> expense.merge(key, tx.amount, Long::plus)
            TxType.TRANSFER -> {}
        }
    }
    val rows = categories.map { CategoryTotal(it, income[it.id] ?: 0, expense[it.id] ?: 0) }.toMutableList()
    if (income.containsKey(null) || expense.containsKey(null)) {
        rows += CategoryTotal(null, income[null] ?: 0, expense[null] ?: 0)
    }
    return Summary(income.values.sum(), expense.values.sum(), rows)
}

/** The most recent entry dated on or before [asOfEpochDay], or null if there is none. */
fun latestEntry(entries: List<DepositoEntry>, itemId: Long, asOfEpochDay: Long): DepositoEntry? =
    entries.asSequence()
        .filter { it.itemId == itemId && it.date <= asOfEpochDay }
        .maxWithOrNull(compareBy({ it.date }, { it.id }))

/** Sum of each deposito item's latest entry as of the given day. */
fun depositoTotal(items: List<DepositoItem>, entries: List<DepositoEntry>, asOfEpochDay: Long): Long =
    items.sumOf { latestEntry(entries, it.id, asOfEpochDay)?.amount ?: 0 }

private val RP_FORMAT = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.ROOT).apply { groupingSeparator = '.' })

/** 10000 -> "Rp 10.000" */
fun formatRp(amount: Long): String =
    if (amount < 0) "-Rp ${RP_FORMAT.format(-amount)}" else "Rp ${RP_FORMAT.format(amount)}"
