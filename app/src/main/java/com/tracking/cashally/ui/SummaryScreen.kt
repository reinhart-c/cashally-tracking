package com.tracking.cashally.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.paletteColor
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import com.tracking.cashally.domain.formatRp
import com.tracking.cashally.domain.summarize
import com.tracking.cashally.ui.theme.CardSurface
import com.tracking.cashally.ui.theme.ExpenseRed
import com.tracking.cashally.ui.theme.IncomeGreen
import java.time.LocalDate

@Composable
fun SummaryScreen(
    transactions: List<Tx>,
    categories: List<Category>,
    onSaveCategory: (Category) -> Unit,
    onDeleteCategory: (Category) -> Unit,
) {
    var period by remember { mutableStateOf(Period(PeriodType.MONTH, LocalDate.now())) }
    val summary = remember(transactions, categories, period) {
        summarize(transactions.filter { period.contains(it.date) }, categories)
    }
    // The category being added or edited, if any.
    var editing by remember { mutableStateOf<Category?>(null) }
    val card = CardDefaults.cardColors(containerColor = CardSurface)
    val shape = RoundedCornerShape(16.dp)

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Summary") {
            IconButton(onClick = { editing = Category(name = "", color = paletteColor(categories.size)) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add category")
            }
        }
        PeriodTypeChips(listOf(PeriodType.MONTH, PeriodType.QUARTER, PeriodType.ALL), period, { period = it })
        PeriodBar(period, { period = it }, allowAll = false)
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(colors = card, shape = shape, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Total Income")
                            Text(formatRp(summary.income), color = IncomeGreen, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Card(colors = card, shape = shape, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Total Expense")
                            Text(formatRp(summary.expense), color = ExpenseRed, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            item {
                Card(colors = card, shape = shape, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Net (income − expense)", modifier = Modifier.weight(1f))
                        Text(
                            formatRp(summary.net),
                            color = if (summary.net < 0) ExpenseRed else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            items(summary.byCategory, key = { it.category?.id ?: -1L }) { row ->
                // The "No category" row stands for deleted categories, so there is nothing to edit.
                Card(
                    onClick = { editing = row.category },
                    enabled = row.category != null,
                    colors = card.copy(disabledContainerColor = CardSurface),
                    shape = shape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            row.category?.name ?: "No category",
                            color = row.category?.let { Color(it.color) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 12.dp)) {
                            Text("Income", color = IncomeGreen, style = MaterialTheme.typography.labelSmall)
                            Text(formatRp(row.income), color = IncomeGreen)
                        }
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 16.dp)) {
                            Text("Expense", color = ExpenseRed, style = MaterialTheme.typography.labelSmall)
                            Text(formatRp(row.expense), color = ExpenseRed)
                        }
                    }
                }
            }
        }
    }

    editing?.let { category ->
        CategoryEditDialog(
            category = category,
            onSave = { onSaveCategory(it); editing = null },
            onDelete = { onDeleteCategory(category); editing = null },
            onDismiss = { editing = null },
        )
    }
}
