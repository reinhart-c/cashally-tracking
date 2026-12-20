package com.tracking.cashally.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tracking.cashally.data.Tx
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.PeriodType
import java.time.LocalDate

/**
 * Picks what to export. It opens on the current day / month / quarter / year,
 * and the arrows move to any other one.
 */
@Composable
fun ExportDialog(transactions: List<Tx>, onDismiss: () -> Unit, onExport: (ExportRequest) -> Unit) {
    var period by remember { mutableStateOf(Period(PeriodType.MONTH, LocalDate.now())) }
    var deleteAfter by remember { mutableStateOf(false) }
    val count = remember(period, transactions) { transactions.count { period.contains(it.date) } }
    val labels = listOf(
        PeriodType.DAY to "Day", PeriodType.MONTH to "Month", PeriodType.QUARTER to "Quarter",
        PeriodType.YEAR to "Year", PeriodType.ALL to "All",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export to Excel") },
        text = {
            Column {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    labels.forEach { (type, label) ->
                        FilterChip(
                            selected = period.type == type,
                            // Switching the kind of period goes back to the current one.
                            onClick = { period = Period(type, LocalDate.now()) },
                            label = { Text(label) },
                        )
                    }
                }
                PeriodBar(period, { period = it }, allowAll = false, modifier = Modifier.padding(top = 8.dp))
                Text(
                    if (count == 1) "1 transaction" else "$count transactions",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                )
                Row(
                    Modifier.fillMaxWidth().clickable { deleteAfter = !deleteAfter },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = deleteAfter, onCheckedChange = { deleteAfter = it })
                    Text("Delete these transactions from the app after exporting. Wallet balances stay the same.")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onExport(ExportRequest(period, deleteAfter)) }) { Text("Export") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
