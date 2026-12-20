package com.tracking.cashally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import com.tracking.cashally.domain.formatRp
import com.tracking.cashally.domain.summarize
import com.tracking.cashally.ui.theme.CardSurface
import com.tracking.cashally.ui.theme.ExpenseRed
import com.tracking.cashally.ui.theme.IncomeGreen
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.LocalDate

/** A row of the list: a date heading or a transaction. */
internal sealed interface ListRow {
    val key: Any

    data class Header(val date: Long) : ListRow {
        override val key: Any get() = "date-$date"
    }

    data class Item(val tx: Tx) : ListRow {
        override val key: Any get() = tx.id
    }
}

/** [txs] must be newest first. */
internal fun buildRows(txs: List<Tx>): List<ListRow> {
    val rows = ArrayList<ListRow>()
    var date: Long? = null
    for (tx in txs) {
        if (tx.date != date) {
            date = tx.date
            rows += ListRow.Header(tx.date)
        }
        rows += ListRow.Item(tx)
    }
    return rows
}

/** The transactions under each date heading, top to bottom. */
internal fun groups(rows: List<ListRow>): Map<Long, List<Tx>> {
    val result = LinkedHashMap<Long, MutableList<Tx>>()
    var date = 0L
    for (row in rows) {
        when (row) {
            is ListRow.Header -> date = row.date
            is ListRow.Item -> result.getOrPut(date) { ArrayList() } += row.tx
        }
    }
    return result
}

/**
 * Works out what a drag changed. A transaction takes the date of the heading it now
 * sits under, and every date whose content or order changed is renumbered.
 */
internal fun movesAfterDrag(before: List<ListRow>, after: List<ListRow>): List<TxMove> {
    val old = groups(before)
    val moves = ArrayList<TxMove>()
    for ((date, txs) in groups(after)) {
        if (old[date]?.map { it.id } == txs.map { it.id }) continue
        txs.forEachIndexed { i, tx ->
            // The list is newest first, so the top row gets the highest index.
            val sortIndex = (txs.size - i).toLong()
            if (tx.date != date || tx.sortIndex != sortIndex) moves += TxMove(tx.id, date, sortIndex)
        }
    }
    return moves
}

@Composable
fun TransactionsScreen(
    transactions: List<Tx>,
    wallets: List<Wallet>,
    categories: List<Category>,
    onEdit: (Tx) -> Unit,
    onMove: (List<TxMove>) -> Unit,
    onExport: () -> Unit,
) {
    var period by remember { mutableStateOf(Period(PeriodType.MONTH, LocalDate.now())) }
    val thisMonth = remember(transactions, categories) {
        val now = Period(PeriodType.MONTH, LocalDate.now())
        summarize(transactions.filter { now.contains(it.date) }, categories)
    }
    val shown = remember(transactions, period) { transactions.filter { period.contains(it.date) } }
    val walletById = remember(wallets) { wallets.associateBy { it.id } }
    val categoryById = remember(categories) { categories.associateBy { it.id } }

    // A local copy of the list, so rows can move while a drag is in progress.
    var rows by remember(shown) { mutableStateOf(buildRows(shown)) }
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val list = rows.toMutableList()
        val fromIndex = list.indexOfFirst { it.key == from.key }
        val toIndex = list.indexOfFirst { it.key == to.key }
        // Index 0 is the first date heading, and a transaction can't sit above it.
        if (fromIndex > 0 && toIndex > 0) {
            list.add(toIndex, list.removeAt(fromIndex))
            rows = list
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Transactions") {
            IconButton(onClick = onExport) {
                Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = "Export to Excel")
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("This month", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    formatRp(thisMonth.net),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (thisMonth.net < 0) ExpenseRed else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Row {
                    Text("Income ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatRp(thisMonth.income), color = IncomeGreen)
                    Spacer(Modifier.width(16.dp))
                    Text("Expense ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatRp(thisMonth.expense), color = ExpenseRed)
                }
            }
        }
        PeriodBar(period, { period = it }, allowAll = true, modifier = Modifier.padding(top = 4.dp))

        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No transactions here yet. Tap + to add one.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(rows, key = { it.key }) { row ->
                    when (row) {
                        is ListRow.Header -> Row(
                            Modifier.animateItem().fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                LocalDate.ofEpochDay(row.date).format(Period.DAY_FORMAT),
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface)
                        }

                        is ListRow.Item -> ReorderableItem(reorderState, key = row.key) { dragging ->
                            TransactionCard(
                                tx = row.tx,
                                wallets = walletById,
                                category = categoryById[row.tx.categoryId],
                                elevated = dragging,
                                onClick = { onEdit(row.tx) },
                                modifier = Modifier.longPressDraggableHandle(
                                    onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragStopped = {
                                        val moves = movesAfterDrag(buildRows(shown), rows)
                                        if (moves.isNotEmpty()) onMove(moves)
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionCard(
    tx: Tx,
    wallets: Map<Long, Wallet>,
    category: Category?,
    elevated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val from = wallets[tx.walletId]?.name ?: "?"
    val walletLine = if (tx.type == TxType.TRANSFER) "$from → ${wallets[tx.toWalletId]?.name ?: "?"}" else from
    // The description is the headline. Without one, the kind of transaction stands in.
    val title = tx.description.ifBlank { tx.type.label() }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (elevated) 8.dp else 0.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (category != null) {
                    Text(category.name, color = Color(category.color), fontSize = 13.sp, lineHeight = 16.sp)
                }
                Text(
                    walletLine,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                formatRp(tx.amount),
                color = when (tx.type) {
                    TxType.INCOME -> IncomeGreen
                    TxType.EXPENSE -> ExpenseRed
                    TxType.TRANSFER -> MaterialTheme.colorScheme.onSurface
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
