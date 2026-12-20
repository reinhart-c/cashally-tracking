package com.tracking.cashally.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracking.cashally.data.Category
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Wallet
import com.tracking.cashally.data.paletteColor
import com.tracking.cashally.domain.formatRp

private enum class SettingsPage { MAIN, WALLETS, CATEGORIES, PRESETS, BACKUP }

private val EXCEL_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    // Some file providers don't know the Excel type and report a generic one.
    "application/octet-stream",
    "application/zip",
)

@Composable
fun SettingsScreen(vm: MainViewModel, onExport: () -> Unit, onEditPreset: (Preset?) -> Unit) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }

    when (page) {
        SettingsPage.MAIN -> MainPage(vm, onExport, onOpen = { page = it })
        SettingsPage.WALLETS -> WalletsPage(vm, onBack = { page = SettingsPage.MAIN })
        SettingsPage.CATEGORIES -> CategoriesPage(vm, onBack = { page = SettingsPage.MAIN })
        SettingsPage.PRESETS -> PresetsPage(vm, onEditPreset, onBack = { page = SettingsPage.MAIN })
        SettingsPage.BACKUP -> BackupPage(vm, onBack = { page = SettingsPage.MAIN })
    }
}

@Composable
private fun MainPage(vm: MainViewModel, onExport: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    val wallets by vm.wallets.collectAsState()
    val categories by vm.categories.collectAsState()
    val presets by vm.presets.collectAsState()
    val transactions by vm.transactions.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }
    val openExcel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importExcel(uri)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Settings")
        SettingsRow("Wallets", wallets.size.toString()) { onOpen(SettingsPage.WALLETS) }
        SettingsRow("Categories", categories.size.toString()) { onOpen(SettingsPage.CATEGORIES) }
        SettingsRow("Presets", presets.size.toString()) { onOpen(SettingsPage.PRESETS) }
        SettingsRow("Export to Excel", "", onClick = onExport)
        SettingsRow("Import from Excel", "") { confirmImport = true }
        SettingsRow("Encrypted backup", "") { onOpen(SettingsPage.BACKUP) }
        SettingsRow("Reset transactions history", "${transactions.size}") { confirmReset = true }
    }

    if (confirmImport) {
        ImportWarningDialog(
            title = "Import from Excel?",
            text = "Importing overwrites the data in the app: all ${transactions.size} transactions and every " +
                "deposito are replaced by the ones in the file, and wallet starting balances are set from it. " +
                "This can't be undone, so export a backup first if you might want the current data back.\n\n" +
                "The file must have the same layout as the app's Excel export.",
            onConfirm = {
                confirmImport = false
                openExcel.launch(EXCEL_TYPES)
            },
            onDismiss = { confirmImport = false },
        )
    }

    if (confirmReset) {
        var keepBalances by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset transactions history?") },
            text = {
                Column {
                    Text(
                        "This deletes all ${transactions.size} transactions from the app. It can't be undone, " +
                            "so export first if you want a copy. Wallets, categories, presets and deposito stay.",
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clickable { keepBalances = !keepBalances },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = keepBalances, onCheckedChange = { keepBalances = it })
                        Text("Keep current wallet balances. If unchecked, every wallet goes back to Rp 0.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetHistory(keepBalances)
                    confirmReset = false
                }) { Text("Delete all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SettingsRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun CategoriesPage(vm: MainViewModel, onBack: () -> Unit) {
    val categories by vm.categories.collectAsState()
    var editing by remember { mutableStateOf<Category?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Categories", onBack = onBack) {
            IconButton(onClick = {
                editing = Category(name = "", color = paletteColor(categories.size))
            }) { Icon(Icons.Filled.Add, contentDescription = "Add category") }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(categories, key = { it.id }) { category ->
                Row(
                    Modifier.fillMaxWidth().clickable { editing = category }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(16.dp).background(Color(category.color), CircleShape))
                    Spacer(Modifier.width(16.dp))
                    Text(category.name, style = MaterialTheme.typography.titleMedium, color = Color(category.color))
                }
            }
        }
    }

    editing?.let { category ->
        CategoryEditDialog(
            category = category,
            onSave = { vm.saveCategory(it); editing = null },
            onDelete = { vm.deleteCategory(category); editing = null },
            onDismiss = { editing = null },
        )
    }
}

/** Every wallet and asset, to add, edit or delete without going to the Wallets tab. */
@Composable
private fun WalletsPage(vm: MainViewModel, onBack: () -> Unit) {
    val wallets by vm.wallets.collectAsState()
    var editing by remember { mutableStateOf<Wallet?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Wallets", onBack = onBack) {
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.Add, contentDescription = "Add") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Wallet") }, onClick = {
                        menuOpen = false
                        editing = Wallet(name = "", color = paletteColor(wallets.size))
                    })
                    DropdownMenuItem(text = { Text("Asset") }, onClick = {
                        menuOpen = false
                        editing = Wallet(name = "", isAsset = true, color = paletteColor(wallets.size))
                    })
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(wallets, key = { it.id }) { wallet ->
                Row(
                    Modifier.fillMaxWidth().clickable { editing = wallet }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(16.dp).background(Color(wallet.color), CircleShape))
                    Spacer(Modifier.width(16.dp))
                    Text(
                        wallet.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(wallet.color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (wallet.isAsset) Text("Asset", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    editing?.let { wallet ->
        WalletEditDialog(
            wallet = wallet,
            onSave = { vm.saveWallet(it); editing = null },
            onDelete = { vm.deleteWallet(wallet); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun PresetsPage(vm: MainViewModel, onEditPreset: (Preset?) -> Unit, onBack: () -> Unit) {
    val presets by vm.presets.collectAsState()

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Presets", onBack = onBack) {
            IconButton(onClick = { onEditPreset(null) }) { Icon(Icons.Filled.Add, contentDescription = "Add preset") }
        }
        if (presets.isEmpty()) {
            Text(
                "A preset fills in a new transaction for you, for things you log often. Add one with +.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(presets, key = { it.id }) { preset ->
                Row(
                    Modifier.fillMaxWidth().clickable { onEditPreset(preset) }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            preset.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            preset.type.label(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    preset.amount?.let { Text(formatRp(it)) }
                }
            }
        }
    }
}
