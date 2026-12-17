package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.HudThemePreset
import com.example.data.model.TapLogEntry
import com.example.security.VaultMetadata
import com.example.ui.components.ChamferedHudPanel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.colorSchemeForPreset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityLedgerScreen(
    logs: List<TapLogEntry>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val dateFormat = remember { SimpleDateFormat("MMM dd · HH:mm:ss", Locale.US) }
    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    var showClearDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "ledger_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ACTIVITY LEDGER",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "AES-256 encrypted tap, scan & APDU history",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (logs.isNotEmpty()) {
                    TextButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.testTag("clear_ledger_button")
                    ) {
                        Text("CLEAR", color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }

        if (logs.isEmpty()) {
            item(key = "empty_logs") {
                ChamferedHudPanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text("NO LOGGED EVENTS YET", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "NFC HCE taps, terminal verifications, barcode scans, and wallet handoffs are logged locally here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(logs, key = { it.id }) { entry ->
                val isExpanded = entry.id in expandedIds
                ChamferedHudPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            expandedIds = if (isExpanded) expandedIds - entry.id else expandedIds + entry.id
                        },
                    borderColor = MaterialTheme.colorScheme.outline
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "${entry.direction.displayName.uppercase()} · ${entry.statusWord}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = dateFormat.format(Date(entry.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.passTitle,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (entry.apduTrace.isNotEmpty()) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = if (isExpanded) "Collapse trace" else "Expand trace",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        if (entry.cryptogramPreview.isNotBlank()) {
                            Text(
                                text = "ATC #${entry.atc} · ${entry.cryptogramPreview}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (isExpanded && entry.apduTrace.isNotEmpty()) {
                            ApduTraceBox(trace = entry.apduTrace)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(entry.apduTrace.joinToString("\n")))
                                    }
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("COPY APDU TRACE")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Activity Ledger?") },
            text = { Text("All locally logged tap and APDU records will be deleted. Your passes remain untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearLogs()
                    }
                ) {
                    Text("CLEAR", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("CANCEL") }
            }
        )
    }
}

@Composable
fun VaultSettingsScreen(
    metadata: VaultMetadata,
    passCount: Int,
    biometricAvailable: Boolean,
    onSelectHudTheme: (HudThemePreset) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onSelectAutoLockSeconds: (Int) -> Unit,
    onChangePassphrase: (current: String, next: String, onResult: (Boolean, String) -> Unit) -> Unit,
    onExportBackup: (Uri, String) -> Unit,
    onImportBackup: (Uri, String) -> Unit,
    onLockNow: () -> Unit,
    onWipeVault: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showChangePassDialog by remember { mutableStateOf(false) }
    var showWipeDialog by remember { mutableStateOf(false) }
    var pendingBackupMode by remember { mutableStateOf<String?>(null) } // "EXPORT" or "IMPORT"
    var pendingBackupUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            pendingBackupUri = uri
            pendingBackupMode = "EXPORT"
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingBackupUri = uri
            pendingBackupMode = "IMPORT"
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "VAULT SECURITY & HUD",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "$passCount encrypted credentials · AES-256-GCM · 100% offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // 1. Live HUD Palette Switcher
        item(key = "hud_theme_switcher") {
            ChamferedHudPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "LIVE CYBERPUNK HUD PALETTE",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HudThemePreset.entries.forEach { preset ->
                            val previewScheme = colorSchemeForPreset(preset, darkTheme = isDark)
                            val isSelected = metadata.hudThemePreset == preset
                            Surface(
                                onClick = { onSelectHudTheme(preset) },
                                shape = RoundedCornerShape(10.dp),
                                color = previewScheme.surface,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) previewScheme.primary else previewScheme.outline
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("theme_preset_${preset.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.displayName.uppercase(),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = previewScheme.onSurface
                                        )
                                        Text(
                                            text = preset.tagline,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = previewScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Box(modifier = Modifier.size(16.dp).background(previewScheme.primary))
                                        Box(modifier = Modifier.size(16.dp).background(previewScheme.secondary))
                                        Box(modifier = Modifier.size(16.dp).background(previewScheme.tertiary))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Vault Authentication & Auto-Lock
        item(key = "vault_auth") {
            ChamferedHudPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "AUTHENTICATION & AUTO-LOCK",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Column {
                                Text("Biometric Keystore Unlock", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (biometricAvailable) {
                                        "Unlock vault with fingerprint or face"
                                    } else {
                                        "No biometric hardware enrolled on this device"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = metadata.biometricEnabled,
                            enabled = biometricAvailable,
                            onCheckedChange = onToggleBiometric,
                            modifier = Modifier.testTag("settings_biometric_switch")
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "AUTO-LOCK AFTER BACKGROUNDING",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val options = listOf(0 to "Immediate", 30 to "30s", 120 to "2 min", 300 to "5 min")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(options) { (sec, label) ->
                                FilterChip(
                                    selected = metadata.autoLockSeconds == sec,
                                    onClick = { onSelectAutoLockSeconds(sec) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showChangePassDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("change_passphrase_button")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CHANGE MASTER PASSPHRASE", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 3. Offline Encrypted Backup Export / Restore
        item(key = "vault_backup") {
            ChamferedHudPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "PORTABLE .KRYPTVAULT BACKUPS",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Export or restore your entire wallet as a standalone AES-256-GCM passphrase-encrypted file using Android Storage Access Framework.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { exportLauncher.launch("kryptid-backup.kryptvault") },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_backup_button")
                        ) {
                            Icon(Icons.Filled.Upload, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("EXPORT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("restore_backup_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("RESTORE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }

        // 4. Lock & Danger Zone
        item(key = "vault_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onLockNow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("settings_lock_now_button")
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("LOCK VAULT & ZERO RAM KEY", style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = { showWipeDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_wipe_vault_button")
                ) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("SECURE WIPE VAULT", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (showChangePassDialog) {
        ChangePassphraseDialog(
            onDismiss = { showChangePassDialog = false },
            onSubmit = { curr, next, onErr ->
                onChangePassphrase(curr, next) { ok, msg ->
                    if (ok) showChangePassDialog = false else onErr(msg)
                }
            }
        )
    }

    if (pendingBackupMode != null && pendingBackupUri != null) {
        BackupPassphraseDialog(
            isExport = pendingBackupMode == "EXPORT",
            onDismiss = {
                pendingBackupMode = null
                pendingBackupUri = null
            },
            onConfirm = { pass ->
                val uri = pendingBackupUri!!
                if (pendingBackupMode == "EXPORT") {
                    onExportBackup(uri, pass)
                } else {
                    onImportBackup(uri, pass)
                }
                pendingBackupMode = null
                pendingBackupUri = null
            }
        )
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            title = { Text("Securely Wipe kryptID Vault?") },
            text = { Text("This permanently destroys your master key, all encrypted passes, HCE token seeds, and tap logs on this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWipeDialog = false
                        onWipeVault()
                    }
                ) {
                    Text("WIPE EVERYTHING", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) { Text("CANCEL") }
            }
        )
    }
}

@Composable
private fun ChangePassphraseDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String, (String) -> Unit) -> Unit
) {
    var currentPass by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Master Passphrase") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPass,
                    onValueChange = { currentPass = it; error = null },
                    label = { Text("Current Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = newPass,
                    onValueChange = { newPass = it; error = null },
                    label = { Text("New Passphrase (8+ chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = confirmPass,
                    onValueChange = { confirmPass = it; error = null },
                    label = { Text("Confirm New Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when {
                        newPass.length < 8 -> error = "Minimum 8 characters."
                        newPass != confirmPass -> error = "New passphrases do not match."
                        else -> onSubmit(currentPass, newPass) { err -> error = err }
                    }
                }
            ) { Text("UPDATE KEY") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL") }
        }
    )
}

@Composable
private fun BackupPassphraseDialog(
    isExport: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExport) "Encrypt Backup File" else "Decrypt Backup File") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isExport) {
                        "Choose a passphrase to encrypt this .kryptvault backup with AES-256-GCM."
                    } else {
                        "Enter the passphrase used when this .kryptvault backup was exported."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it; error = null },
                    label = { Text("Backup Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (passphrase.length < 6) {
                        error = "Enter at least 6 characters."
                    } else {
                        onConfirm(passphrase)
                    }
                }
            ) { Text(if (isExport) "ENCRYPT & EXPORT" else "DECRYPT & RESTORE") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL") }
        }
    )
}
