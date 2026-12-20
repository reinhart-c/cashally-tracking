package com.tracking.cashally.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tracking.cashally.backup.BackupCrypto
import com.tracking.cashally.ui.theme.CardSurface
import java.time.LocalDate

/** The encrypted backup page of Settings: the key, and saving or loading a backup file. */
@Composable
fun BackupPage(vm: MainViewModel, onBack: () -> Unit) {
    val key by vm.backupKey.collectAsState()
    var changingKey by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    // The system file picker decides where the backup goes, so it can be saved straight to Google Drive.
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Backup", onBack = onBack)
        Text(
            "A backup is one file holding everything in the app, encrypted with the key below. " +
                "Save it anywhere, such as Google Drive. Nobody can read it without the key.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 4.dp)) {
                Text("Backup key", color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(key, fontFamily = FontFamily.Monospace, fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Text(
                    "Write this key down somewhere safe. To open a backup on another phone, " +
                        "set that phone's key to this one. A backup can't be recovered without its key.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp, end = 8.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(key)) }) { Text("Copy") }
                    TextButton(onClick = { changingKey = true }) { Text("Change") }
                }
            }
        }
        SettingsRow("Export backup", "") { saveFile.launch("CashAlly_backup_${LocalDate.now()}.cashally") }
        SettingsRow("Import backup", "") { confirmImport = true }
    }

    if (changingKey) {
        ChangeKeyDialog(
            current = key,
            onSave = { vm.setBackupKey(it); changingKey = false },
            onDismiss = { changingKey = false },
        )
    }
    if (confirmImport) {
        ImportWarningDialog(
            title = "Import a backup?",
            text = "Importing overwrites everything in the app: wallets, categories, transactions, deposito and " +
                "presets are all replaced by what is in the backup. This can't be undone.\n\n" +
                "The backup must have been made with the key shown on this page.",
            onConfirm = {
                confirmImport = false
                // Drive and other providers report their own types for this file, so any type is offered.
                openFile.launch(arrayOf("*/*"))
            },
            onDismiss = { confirmImport = false },
        )
    }
}

/** The warning shown before any import: the user picks a file only after agreeing to lose the current data. */
@Composable
fun ImportWarningDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Overwrite and choose file", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChangeKeyDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf(current) }
    val valid = key.trim().length >= BackupCrypto.MIN_KEY_LENGTH
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change backup key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Key") },
                    singleLine = true,
                    isError = !valid,
                    supportingText = { Text("At least ${BackupCrypto.MIN_KEY_LENGTH} characters. Capital and small letters are different.") },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { key = BackupCrypto.newKey() }) { Text("Generate a new random key") }
                Text(
                    "Type the key from your other phone here to open its backups. " +
                        "Backups already made keep the key they were made with.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(key) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
