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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.data.paletteColor
import com.tracking.cashally.domain.Period
import com.tracking.cashally.domain.depositoTotal
import com.tracking.cashally.domain.formatRp
import com.tracking.cashally.domain.latestEntry
import com.tracking.cashally.domain.walletBalances
import com.tracking.cashally.ui.theme.CardSurface
import java.time.LocalDate

/** Which dialog the Wallets screen is showing. */
private sealed interface WalletDialog {
    data class EditWallet(val wallet: Wallet) : WalletDialog
    data object NewDeposito : WalletDialog
    data class Deposito(val itemId: Long) : WalletDialog
}

@Composable
fun WalletsScreen(vm: MainViewModel) {
    val wallets by vm.wallets.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val depositoItems by vm.depositoItems.collectAsState()
    val depositoEntries by vm.depositoEntries.collectAsState()

    val today = LocalDate.now().toEpochDay()
    val balances = remember(wallets, transactions) { walletBalances(wallets, transactions) }
    val immediate = balances.values.sum()
    val deposito = remember(depositoItems, depositoEntries, today) { depositoTotal(depositoItems, depositoEntries, today) }
    val counted = wallets.filter { !it.isAsset }
    val assets = wallets.filter { it.isAsset }

    var dialog by remember { mutableStateOf<WalletDialog?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val card = CardDefaults.cardColors(containerColor = CardSurface)
    val shape = RoundedCornerShape(16.dp)

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Wallets") {
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.Add, contentDescription = "Add") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Wallet") }, onClick = {
                        menuOpen = false
                        dialog = WalletDialog.EditWallet(Wallet(name = "", color = paletteColor(wallets.size)))
                    })
                    DropdownMenuItem(text = { Text("Asset") }, onClick = {
                        menuOpen = false
                        dialog = WalletDialog.EditWallet(Wallet(name = "", isAsset = true, color = paletteColor(wallets.size)))
                    })
                    DropdownMenuItem(text = { Text("Deposito") }, onClick = {
                        menuOpen = false
                        dialog = WalletDialog.NewDeposito
                    })
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = card, shape = shape, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Total immediate available", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatRp(immediate), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Text("Total fund (no asset)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatRp(immediate + deposito), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Total fund is all wallets plus the latest entry of each deposito. Assets are not included in either total.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            items(counted.chunked(2), key = { "w-${it.first().id}" }) { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { wallet ->
                        Card(
                            onClick = { dialog = WalletDialog.EditWallet(wallet) },
                            colors = card,
                            shape = shape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(wallet.name, color = Color(wallet.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(16.dp))
                                Text(formatRp(balances[wallet.id] ?: 0), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            item { SectionHeading("Deposito") }
            if (depositoItems.isEmpty()) {
                item { Hint("No deposito yet. Add one with +.") }
            }
            items(depositoItems, key = { "d-${it.id}" }) { item ->
                val latest = latestEntry(depositoEntries, item.id, today)
                Card(
                    onClick = { dialog = WalletDialog.Deposito(item.id) },
                    colors = card,
                    shape = shape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                latest?.let { "Latest entry: " + LocalDate.ofEpochDay(it.date).format(Period.DAY_FORMAT) }
                                    ?: "No entries yet",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(formatRp(latest?.amount ?: 0), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            item { SectionHeading("Assets") }
            item {
                Hint(
                    if (assets.isEmpty()) "No assets yet. An asset is a name you can log transactions against. It has no balance and is not counted in any total."
                    else "Assets have no balance and are not counted in any total.",
                )
            }
            items(assets, key = { "a-${it.id}" }) { asset ->
                Card(
                    onClick = { dialog = WalletDialog.EditWallet(asset) },
                    colors = card,
                    shape = shape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        asset.name,
                        color = Color(asset.color),
                        modifier = Modifier.padding(16.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    when (val d = dialog) {
        is WalletDialog.EditWallet -> WalletEditDialog(
            wallet = d.wallet,
            onSave = { vm.saveWallet(it); dialog = null },
            onDelete = { vm.deleteWallet(d.wallet); dialog = null },
            onDismiss = { dialog = null },
        )

        WalletDialog.NewDeposito -> NameDialog(
            title = "New deposito",
            initial = "",
            onSave = { vm.saveDepositoItem(DepositoItem(name = it)); dialog = null },
            onDismiss = { dialog = null },
        )

        is WalletDialog.Deposito -> {
            val item = depositoItems.firstOrNull { it.id == d.itemId }
            if (item == null) {
                dialog = null
            } else {
                DepositoDialog(
                    item = item,
                    entries = depositoEntries.filter { it.itemId == item.id },
                    onRename = { vm.saveDepositoItem(item.copy(name = it)) },
                    onAddEntry = { date, amount ->
                        vm.addDepositoEntry(DepositoEntry(itemId = item.id, date = date.toEpochDay(), amount = amount))
                    },
                    onDeleteEntry = vm::deleteDepositoEntry,
                    onDelete = { vm.deleteDepositoItem(item); dialog = null },
                    onDismiss = { dialog = null },
                )
            }
        }

        null -> {}
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** Adds or edits a wallet or asset (id 0 means new). Also used from Settings. */
@Composable
fun WalletEditDialog(wallet: Wallet, onSave: (Wallet) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(wallet.name) }
    var balance by remember { mutableStateOf(if (wallet.id == 0L) "" else wallet.initialBalance.toString()) }
    var color by remember { mutableStateOf(wallet.color) }
    val isNew = wallet.id == 0L
    val kind = if (wallet.isAsset) "asset" else "wallet"
    // A negative starting balance can come from deleting exported transactions, so keep the sign.
    val negative = wallet.initialBalance < 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New $kind" else "Edit $kind") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorPicker(color, { color = it })
                if (wallet.isAsset) {
                    Text(
                        "An asset has no balance and is not counted in any total.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (negative) {
                    Text(
                        "Starting balance: ${formatRp(wallet.initialBalance)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    AmountField(balance, { balance = it }, label = "Starting balance")
                    Text(
                        "The balance before the transactions stored in the app.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val initial = if (wallet.isAsset || negative) wallet.initialBalance else balance.toLongOrNull() ?: 0
                    onSave(wallet.copy(name = name.trim(), initialBalance = initial, color = color))
                },
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun NameDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows one deposito item: its dated balance entries, and a form to add another. */
@Composable
private fun DepositoDialog(
    item: DepositoItem,
    entries: List<DepositoEntry>,
    onRename: (String) -> Unit,
    onAddEntry: (LocalDate, Long) -> Unit,
    onDeleteEntry: (DepositoEntry) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(item.name) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var amount by remember { mutableStateOf("") }

    fun close() {
        if (name.isNotBlank() && name.trim() != item.name) onRename(name.trim())
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("Deposito") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (entries.isEmpty()) {
                    Text("No entries yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    // Newest first. The top entry dated today or earlier is the one counted.
                    LazyColumn(Modifier.heightIn(max = 180.dp)) {
                        items(entries, key = { it.id }) { entry ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    LocalDate.ofEpochDay(entry.date).format(Period.DAY_FORMAT),
                                    modifier = Modifier.weight(1f),
                                )
                                Text(formatRp(entry.amount))
                                IconButton(onClick = { onDeleteEntry(entry) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete entry")
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text("Add an entry", style = MaterialTheme.typography.titleSmall)
                DateField(date, { date = it }, label = "Date")
                AmountField(amount, { amount = it }, label = "Balance")
                OutlinedButton(
                    enabled = (amount.toLongOrNull() ?: 0) > 0,
                    onClick = {
                        amount.toLongOrNull()?.let { onAddEntry(date, it) }
                        amount = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Add entry") }
            }
        },
        confirmButton = { TextButton(onClick = ::close) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = onDelete) { Text("Delete deposito", color = MaterialTheme.colorScheme.error) }
        },
    )
}
