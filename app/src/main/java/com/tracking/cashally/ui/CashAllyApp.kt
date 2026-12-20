package com.tracking.cashally.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tracking.cashally.ui.theme.Accent
import com.tracking.cashally.ui.theme.CardSurface
import com.tracking.cashally.ui.theme.Primary

private enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    TRANSACTIONS("Transactions", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
    SUMMARY("Summary", Icons.Outlined.BarChart, Icons.Filled.BarChart),
    WALLETS("Wallets", Icons.Outlined.AccountBalanceWallet, Icons.Filled.AccountBalanceWallet),
    SETTINGS("Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
}

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** The whole app: four tabs, the add button, and the editor and export flows on top. */
@Composable
fun CashAllyApp(vm: MainViewModel = viewModel()) {
    val wallets by vm.wallets.collectAsState()
    val categories by vm.categories.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val presets by vm.presets.collectAsState()

    var tab by rememberSaveable { mutableStateOf(Tab.TRANSACTIONS) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var exportOpen by remember { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // The system file picker asks where to save. The export itself runs once a file is chosen.
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        val request = vm.pendingExport
        vm.pendingExport = null
        if (uri != null && request != null) vm.export(uri, request)
    }

    val target = editor
    if (target != null) {
        TransactionEditor(
            target = target,
            wallets = wallets,
            categories = categories,
            presets = presets,
            onSaveTransaction = vm::saveTransaction,
            onDeleteTransaction = vm::deleteTransaction,
            onSavePreset = vm::savePreset,
            onDeletePreset = vm::deletePreset,
            onClose = { editor = null },
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            BottomBar(selected = tab, onSelect = { tab = it }, onAdd = { editor = EditorTarget.NewTransaction })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.TRANSACTIONS -> TransactionsScreen(
                    transactions = transactions,
                    wallets = wallets,
                    categories = categories,
                    onEdit = { editor = EditorTarget.EditTransaction(it) },
                    onMove = vm::moveTransactions,
                    onExport = { exportOpen = true },
                )

                Tab.SUMMARY -> SummaryScreen(
                    transactions = transactions,
                    categories = categories,
                    onSaveCategory = vm::saveCategory,
                    onDeleteCategory = vm::deleteCategory,
                )
                Tab.WALLETS -> WalletsScreen(vm)
                Tab.SETTINGS -> SettingsScreen(
                    vm = vm,
                    onExport = { exportOpen = true },
                    onEditPreset = { editor = if (it == null) EditorTarget.NewPreset else EditorTarget.EditPreset(it) },
                )
            }
        }
    }

    if (exportOpen) {
        ExportDialog(
            transactions = transactions,
            onDismiss = { exportOpen = false },
            onExport = { request ->
                exportOpen = false
                vm.pendingExport = request
                saveFile.launch("CashAlly_${request.period.fileLabel}.xlsx")
            },
        )
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, onAdd: () -> Unit) {
    Surface(color = CardSurface, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabButton(Tab.TRANSACTIONS, selected, onSelect)
            TabButton(Tab.SUMMARY, selected, onSelect)
            FilledIconButton(
                onClick = onAdd,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Primary, contentColor = Color.White),
                modifier = Modifier.size(56.dp),
            ) { Icon(Icons.Filled.Add, contentDescription = "Add transaction", modifier = Modifier.size(32.dp)) }
            TabButton(Tab.WALLETS, selected, onSelect)
            TabButton(Tab.SETTINGS, selected, onSelect)
        }
    }
}

@Composable
private fun TabButton(tab: Tab, selected: Tab, onSelect: (Tab) -> Unit) {
    val active = tab == selected
    IconButton(onClick = { onSelect(tab) }, modifier = Modifier.size(52.dp)) {
        Icon(
            if (active) tab.selectedIcon else tab.icon,
            contentDescription = tab.label,
            tint = if (active) Accent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(32.dp),
        )
    }
}
