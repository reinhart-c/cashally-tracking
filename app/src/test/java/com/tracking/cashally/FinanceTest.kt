package com.tracking.cashally

import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import com.tracking.cashally.domain.depositoTotal
import com.tracking.cashally.domain.formatRp
import com.tracking.cashally.domain.summarize
import com.tracking.cashally.domain.walletBalances
import com.tracking.cashally.ui.ListRow
import com.tracking.cashally.ui.TxMove
import com.tracking.cashally.ui.buildRows
import com.tracking.cashally.ui.movesAfterDrag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinanceTest {
    private val cash = Wallet(id = 1, name = "Cash", initialBalance = 1000)
    private val bank = Wallet(id = 2, name = "Bank")
    private val gold = Wallet(id = 3, name = "Gold", isAsset = true)
    private val food = Category(id = 1, name = "Food", color = 0)

    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).toEpochDay()

    @Test
    fun balancesFollowIncomeExpenseAndTransfers() {
        val txs = listOf(
            Tx(id = 1, date = 1, type = TxType.INCOME, amount = 500, walletId = 2),
            Tx(id = 2, date = 2, type = TxType.EXPENSE, amount = 200, walletId = 1, categoryId = 1),
            Tx(id = 3, date = 3, type = TxType.TRANSFER, amount = 300, walletId = 2, toWalletId = 1),
        )
        assertEquals(mapOf(1L to 1100L, 2L to 200L), walletBalances(listOf(cash, bank), txs))
    }

    @Test
    fun assetsHaveNoBalanceButATransferToOneStillLeavesTheWallet() {
        val txs = listOf(
            Tx(id = 1, date = 1, type = TxType.TRANSFER, amount = 400, walletId = 1, toWalletId = 3),
            Tx(id = 2, date = 1, type = TxType.INCOME, amount = 999, walletId = 3),
        )
        assertEquals(mapOf(1L to 600L, 2L to 0L), walletBalances(listOf(cash, bank, gold), txs))
    }

    @Test
    fun summaryIgnoresTransfers() {
        val txs = listOf(
            Tx(id = 1, date = 1, type = TxType.INCOME, amount = 500, walletId = 2, categoryId = 1),
            Tx(id = 2, date = 2, type = TxType.EXPENSE, amount = 200, walletId = 1, categoryId = 1),
            Tx(id = 3, date = 3, type = TxType.TRANSFER, amount = 300, walletId = 2, toWalletId = 1, categoryId = 1),
            Tx(id = 4, date = 3, type = TxType.EXPENSE, amount = 50, walletId = 1, categoryId = 99),
        )
        val s = summarize(txs, listOf(food))
        assertEquals(500, s.income)
        assertEquals(250, s.expense)
        assertEquals(250, s.net)
        assertEquals(200, s.byCategory.single { it.category == food }.expense)
        // A category that no longer exists is reported as "no category".
        assertEquals(50, s.byCategory.single { it.category == null }.expense)
    }

    /** The owner's example: four items, today is the 10th of month 2. */
    @Test
    fun depositoUsesEachItemsLatestEntryUpToToday() {
        val items = (1L..4L).map { DepositoItem(id = it, name = "D$it") }
        val days = listOf(1, 8, 16, 24)
        val entries = items.flatMapIndexed { i, item ->
            listOf(
                DepositoEntry(id = i * 2L + 1, itemId = item.id, date = day(1, days[i]), amount = 10_000),
                DepositoEntry(id = i * 2L + 2, itemId = item.id, date = day(2, days[i]), amount = 10_075),
            )
        }
        // Items on the 1st and 8th already have a month-2 entry, the other two don't yet.
        assertEquals(10_075L * 2 + 10_000L * 2, depositoTotal(items, entries, day(2, 10)))
        assertEquals(0, depositoTotal(items, entries, day(1, 1) - 1))
    }

    @Test
    fun periodBounds() {
        val q = Period(PeriodType.QUARTER, LocalDate.of(2026, 12, 11))
        assertEquals(LocalDate.of(2026, 10, 1), q.start)
        assertEquals(LocalDate.of(2026, 12, 31), q.end)
        assertEquals("Q4 2026", q.label)
        assertEquals("Q1 2027", q.shift(1).label)
        assertTrue(q.contains(day(11, 5)))
        assertFalse(q.contains(day(9, 30)))
        assertTrue(Period(PeriodType.ALL, LocalDate.now()).contains(0))
        assertEquals(LocalDate.of(2028, 2, 29), Period(PeriodType.MONTH, LocalDate.of(2028, 2, 10)).end)
    }

    @Test
    fun rupiahFormat() {
        assertEquals("Rp 10.000", formatRp(10_000))
        assertEquals("-Rp 1.250.000", formatRp(-1_250_000))
        assertEquals("Rp 0", formatRp(0))
    }

    @Test
    fun draggingToAnotherDateChangesTheDateAndRenumbersBothDays() {
        fun tx(id: Long, date: Long, sort: Long) =
            Tx(id = id, date = date, type = TxType.EXPENSE, amount = 1, walletId = 1, sortIndex = sort)
        // Newest first: day 20 holds a (top) and b, day 19 holds c.
        val a = tx(1, 20, 2)
        val b = tx(2, 20, 1)
        val c = tx(3, 19, 1)
        val before = buildRows(listOf(a, b, c))
        assertEquals(listOf(ListRow.Header(20), ListRow.Item(a), ListRow.Item(b), ListRow.Header(19), ListRow.Item(c)), before)

        // Drag a to the bottom, below c.
        val after = listOf(ListRow.Header(20), ListRow.Item(b), ListRow.Header(19), ListRow.Item(c), ListRow.Item(a))
        val moves = movesAfterDrag(before, after).toSet()
        assertEquals(setOf(TxMove(3, 19, 2), TxMove(1, 19, 1)), moves)

        assertTrue(movesAfterDrag(before, before).isEmpty())
    }
}
