@file:OptIn(ExperimentalMaterial3Api::class)

package com.tracking.cashally.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import java.time.LocalDate

/** What the editor screen is editing. */
sealed interface EditorTarget {
    data object NewTransaction : EditorTarget
    data class EditTransaction(val tx: Tx) : EditorTarget
    data object NewPreset : EditorTarget
    data class EditPreset(val preset: Preset) : EditorTarget
}

fun TxType.label(): String = when (this) {
    TxType.INCOME -> "Income"
    TxType.EXPENSE -> "Expense"
    TxType.TRANSFER -> "Transfer"
}

fun Wallet.label(): String = if (isAsset) "$name (asset)" else name

/**
 * Full-screen form for a transaction or a preset. The two share every field,
 * except that a preset has a name and no date, and may leave fields empty.
 */
@Composable
fun TransactionEditor(
    target: EditorTarget,
    wallets: List<Wallet>,
    categories: List<Category>,
    presets: List<Preset>,
    onSaveTransaction: (Tx) -> Unit,
    onDeleteTransaction: (Tx) -> Unit,
    onSavePreset: (Preset) -> Unit,
    onDeletePreset: (Preset) -> Unit,
    onClose: () -> Unit,
) {
    val tx = (target as? EditorTarget.EditTransaction)?.tx
    val preset = (target as? EditorTarget.EditPreset)?.preset
    val isPreset = target is EditorTarget.NewPreset || target is EditorTarget.EditPreset

    var name by remember { mutableStateOf(preset?.name ?: "") }
    var type by remember { mutableStateOf(tx?.type ?: preset?.type ?: TxType.EXPENSE) }
    var amount by remember { mutableStateOf((tx?.amount ?: preset?.amount)?.toString() ?: "") }
    var date by remember { mutableStateOf(tx?.let { LocalDate.ofEpochDay(it.date) } ?: LocalDate.now()) }
    var walletId by remember { mutableStateOf(tx?.walletId ?: preset?.walletId) }
    var toWalletId by remember { mutableStateOf(tx?.toWalletId ?: preset?.toWalletId) }
    var categoryId by remember { mutableStateOf(tx?.categoryId ?: preset?.categoryId) }
    var description by remember { mutableStateOf(tx?.description ?: preset?.description ?: "") }
    var usedPreset by remember { mutableStateOf<Preset?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onClose)

    fun save() {
        val amountValue = amount.toLongOrNull()
        val wallet = wallets.firstOrNull { it.id == walletId }
        val toWallet = wallets.firstOrNull { it.id == toWalletId }.takeIf { type == TxType.TRANSFER }
        val category = categories.firstOrNull { it.id == categoryId }
        if (isPreset) {
            if (name.isBlank()) {
                error = "Give the preset a name"
                return
            }
            onSavePreset(
                Preset(
                    id = preset?.id ?: 0,
                    name = name.trim(),
                    type = type,
                    amount = amountValue?.takeIf { it > 0 },
                    walletId = wallet?.id,
                    toWalletId = toWallet?.id,
                    categoryId = category?.id,
                    description = description.trim(),
                ),
            )
        } else {
            val problem = when {
                amountValue == null || amountValue <= 0 -> "Enter an amount"
                wallet == null -> if (type == TxType.TRANSFER) "Choose the wallet to move from" else "Choose a wallet"
                type == TxType.TRANSFER && toWallet == null -> "Choose the wallet to move to"
                type == TxType.TRANSFER && toWallet?.id == wallet.id -> "Choose two different wallets"
                type != TxType.TRANSFER && category == null && categories.isNotEmpty() -> "Choose a category"
                else -> null
            }
            error = problem
            if (problem != null || amountValue == null || wallet == null) return
            onSaveTransaction(
                Tx(
                    id = tx?.id ?: 0,
                    date = date.toEpochDay(),
                    type = type,
                    amount = amountValue,
                    walletId = wallet.id,
                    toWalletId = toWallet?.id,
                    categoryId = category?.id,
                    description = description.trim(),
                    sortIndex = tx?.sortIndex ?: 0,
                ),
            )
        }
        onClose()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.systemBarsPadding().imePadding()) {
            val title = when (target) {
                EditorTarget.NewTransaction -> "New transaction"
                is EditorTarget.EditTransaction -> "Edit transaction"
                EditorTarget.NewPreset -> "New preset"
                is EditorTarget.EditPreset -> "Edit preset"
            }
            ScreenTitle(title, onBack = onClose) {
                if (tx != null || preset != null) {
                    IconButton(onClick = {
                        tx?.let(onDeleteTransaction)
                        preset?.let(onDeletePreset)
                        onClose()
                    }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete") }
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (target == EditorTarget.NewTransaction && presets.isNotEmpty()) {
                    DropdownField(
                        label = "Preset",
                        options = presets,
                        selected = usedPreset,
                        text = { it.name },
                        onSelect = { p ->
                            usedPreset = p
                            // Copies the preset into the form. Later edits never touch the preset.
                            if (p != null) {
                                type = p.type
                                amount = p.amount?.toString() ?: ""
                                walletId = p.walletId
                                toWalletId = p.toWalletId
                                categoryId = p.categoryId
                                description = p.description
                                error = null
                            }
                        },
                    )
                }
                if (isPreset) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Preset name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    TxType.entries.forEachIndexed { i, t ->
                        SegmentedButton(
                            selected = type == t,
                            onClick = { type = t },
                            shape = SegmentedButtonDefaults.itemShape(i, TxType.entries.size),
                            icon = {},
                        ) { Text(t.label()) }
                    }
                }
                AmountField(amount, { amount = it }, label = if (isPreset) "Amount (optional)" else "Amount")
                if (!isPreset) DateField(date, { date = it }, label = "Date")
                DropdownField(
                    label = if (type == TxType.TRANSFER) "From wallet" else "Wallet",
                    options = wallets,
                    selected = wallets.firstOrNull { it.id == walletId },
                    text = { it.label() },
                    onSelect = { walletId = it?.id },
                    noneLabel = if (isPreset) "None" else null,
                )
                if (type == TxType.TRANSFER) {
                    DropdownField(
                        label = "To wallet",
                        options = wallets,
                        selected = wallets.firstOrNull { it.id == toWalletId },
                        text = { it.label() },
                        onSelect = { toWalletId = it?.id },
                        noneLabel = if (isPreset) "None" else null,
                    )
                }
                DropdownField(
                    label = if (type == TxType.TRANSFER || isPreset) "Category (optional)" else "Category",
                    options = categories,
                    selected = categories.firstOrNull { it.id == categoryId },
                    text = { it.name },
                    onSelect = { categoryId = it?.id },
                    noneLabel = if (type == TxType.TRANSFER || isPreset) "None" else null,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
                }
                Button(onClick = ::save, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isPreset) "Save preset" else "Save")
                }
            }
        }
    }
}
