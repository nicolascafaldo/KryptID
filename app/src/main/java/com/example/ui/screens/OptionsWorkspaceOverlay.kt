package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.HudThemePreset
import com.example.data.model.PassCategory
import com.example.data.model.ShortcutTarget
import com.example.data.model.TapLogEntry
import com.example.data.model.WalletPass
import com.example.nfc.ScannedNfcResult
import com.example.nfc.SystemWalletStatus
import com.example.security.VaultMetadata
import com.example.ui.components.ChamferedHudPanel
import com.example.ui.components.CyberGridBackdrop
import com.example.ui.theme.LightInk
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonCyan
import com.example.ui.theme.MarathonVermilion
import com.example.ui.theme.MarathonVolt
import com.example.viewmodel.NfcLabUiState

enum class WorkspaceSection(
    val label: String,
    val icon: ImageVector,
    val tag: String
) {
    MENU("Menu", Icons.Filled.GridView, "workspace_menu"),
    NFC_LAB("NFC Lab", Icons.Filled.Nfc, "workspace_nfc_lab"),
    LEDGER("Ledger", Icons.Filled.History, "workspace_ledger"),
    SECURITY("Security", Icons.Filled.Security, "workspace_security")
}

@Composable
fun OptionsWorkspaceOverlay(
    selectedSection: WorkspaceSection,
    onSelectSection: (WorkspaceSection) -> Unit,
    activePass: WalletPass?,
    allPasses: List<WalletPass>,
    armedPass: WalletPass?,
    tapLogs: List<TapLogEntry>,
    metadata: VaultMetadata,
    biometricAvailable: Boolean,
    nfcLabState: NfcLabUiState,
    systemStatus: SystemWalletStatus,
    onClose: () -> Unit,
    onOpenPassDetail: (WalletPass) -> Unit,
    onOpenCardEditor: (WalletPass) -> Unit,
    onArmNfc: (WalletPass) -> Unit,
    onOpenAddHub: () -> Unit,
    onOpenKeyGen: () -> Unit,
    onLaunchSystemWallet: (ShortcutTarget, String) -> Unit,
    onRunLoopback: (WalletPass) -> Unit,
    onImportTag: (ScannedNfcResult) -> Unit,
    onOpenNfcSettings: () -> Unit,
    onClearLogs: () -> Unit,
    onSelectHudTheme: (HudThemePreset) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onSelectAutoLockSeconds: (Int) -> Unit,
    onChangePassphrase: (String, String, (Boolean, String) -> Unit) -> Unit,
    onExportBackup: (Uri, String) -> Unit,
    onImportBackup: (Uri, String) -> Unit,
    onLockNow: () -> Unit,
    onWipeVault: () -> Unit
) {
    BackHandler {
        if (selectedSection != WorkspaceSection.MENU) {
            onSelectSection(WorkspaceSection.MENU)
        } else {
            onClose()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CyberGridBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            // Overlay Top Workspace Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_options_workspace_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Card Deck",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "kryptID",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Surface(
                        color = MarathonVolt,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(1.8.dp, LightInk)
                    ) {
                        Text(
                            text = "${"%02d".format(allPasses.size)} CARDS",
                            style = MaterialTheme.typography.labelSmall,
                            color = LightInk,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onLockNow,
                    modifier = Modifier.testTag("workspace_lock_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Lock Vault Now",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // Marathon Pill Workspace Switcher (Menu · NFC Lab · Ledger · Security)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(WorkspaceSection.entries) { section ->
                    val isSelected = selectedSection == section
                    Surface(
                        onClick = { onSelectSection(section) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = 2.dp,
                            color = if (isSelected) LightInk else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(section.tag)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = section.icon,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = section.label.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Active Workspace Content
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (selectedSection) {
                    WorkspaceSection.MENU -> OptionsMenuHub(
                        activePass = activePass,
                        armedPass = armedPass,
                        systemStatus = systemStatus,
                        passCount = allPasses.size,
                        logCount = tapLogs.size,
                        onOpenPassDetail = { pass ->
                            onClose()
                            onOpenPassDetail(pass)
                        },
                        onOpenCardEditor = { pass ->
                            onClose()
                            onOpenCardEditor(pass)
                        },
                        onArmNfc = { pass ->
                            onClose()
                            onArmNfc(pass)
                        },
                        onOpenAddHub = {
                            onClose()
                            onOpenAddHub()
                        },
                        onOpenKeyGen = {
                            onClose()
                            onOpenKeyGen()
                        },
                        onLaunchSystemWallet = onLaunchSystemWallet,
                        onJumpToSection = onSelectSection,
                        onLockNow = onLockNow
                    )

                    WorkspaceSection.NFC_LAB -> NfcLabScreen(
                        labState = nfcLabState,
                        nfcPasses = allPasses.filter { it.isNfcEnabled },
                        systemStatus = systemStatus,
                        onRunLoopback = onRunLoopback,
                        onImportTag = onImportTag,
                        onOpenNfcSettings = onOpenNfcSettings
                    )

                    WorkspaceSection.LEDGER -> ActivityLedgerScreen(
                        logs = tapLogs,
                        onClearLogs = onClearLogs
                    )

                    WorkspaceSection.SECURITY -> VaultSettingsScreen(
                        metadata = metadata,
                        passCount = allPasses.size,
                        biometricAvailable = biometricAvailable,
                        onSelectHudTheme = onSelectHudTheme,
                        onToggleBiometric = onToggleBiometric,
                        onSelectAutoLockSeconds = onSelectAutoLockSeconds,
                        onChangePassphrase = onChangePassphrase,
                        onExportBackup = onExportBackup,
                        onImportBackup = onImportBackup,
                        onLockNow = onLockNow,
                        onWipeVault = onWipeVault
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionsMenuHub(
    activePass: WalletPass?,
    armedPass: WalletPass?,
    systemStatus: SystemWalletStatus,
    passCount: Int,
    logCount: Int,
    onOpenPassDetail: (WalletPass) -> Unit,
    onOpenCardEditor: (WalletPass) -> Unit,
    onArmNfc: (WalletPass) -> Unit,
    onOpenAddHub: () -> Unit,
    onOpenKeyGen: () -> Unit,
    onLaunchSystemWallet: (ShortcutTarget, String) -> Unit,
    onJumpToSection: (WorkspaceSection) -> Unit,
    onLockNow: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Active Card Quick Controls
        if (activePass != null) {
            item(key = "active_card_panel") {
                ChamferedHudPanel(
                    borderColor = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "SELECTED CHIP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = activePass.title.uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activePass.subtitle.ifBlank { activePass.category.displayName },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onOpenPassDetail(activePass) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(2.dp, LightInk),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MarathonVolt,
                                    contentColor = LightInk
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("menu_open_pass_detail")
                            ) {
                                Icon(Icons.Filled.CreditCard, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("INSPECT PASS", style = MaterialTheme.typography.labelLarge)
                            }

                            if (activePass.isNfcEnabled) {
                                val isArmed = armedPass?.id == activePass.id
                                Button(
                                    onClick = { onArmNfc(activePass) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(2.dp, LightInk),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MarathonCyan,
                                        contentColor = LightInk
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("menu_arm_nfc")
                                ) {
                                    Icon(Icons.Filled.Contactless, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isArmed) "ARMED" else "TAP NFC",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            } else if (activePass.category == PassCategory.WALLET_SHORTCUT) {
                                Button(
                                    onClick = {
                                        val target = if (activePass.shortcutTarget == ShortcutTarget.NONE) {
                                            ShortcutTarget.GOOGLE_WALLET
                                        } else activePass.shortcutTarget
                                        onLaunchSystemWallet(target, activePass.title)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(2.dp, LightInk),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MarathonCobalt,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("menu_launch_bridge")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("PAY BRIDGE", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onOpenCardEditor(activePass) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("menu_open_card_editor")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "CARD EDITOR ENGINE · STYLE / DRAW / SYMBOL",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        // 2. Primary Creation Engines & Wallet Bridge Actions
        item(key = "quick_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WorkspaceActionTile(
                        title = "ADD CARD",
                        subtitle = "100 Styles · 10 Shapes",
                        icon = Icons.Filled.Add,
                        accentBg = MarathonVolt,
                        accentInk = LightInk,
                        testTag = "add_pass_fab",
                        onClick = onOpenAddHub,
                        modifier = Modifier.weight(1f)
                    )
                    WorkspaceActionTile(
                        title = "KEY GEN",
                        subtitle = "Chip · Tag · Coin · 300 Styles",
                        icon = Icons.Filled.Key,
                        accentBg = MarathonVermilion,
                        accentInk = Color.White,
                        testTag = "menu_open_key_gen",
                        onClick = onOpenKeyGen,
                        modifier = Modifier.weight(1f)
                    )
                }
                WorkspaceActionTile(
                    title = "PAY BRIDGE",
                    subtitle = when {
                        systemStatus.hasGoogleWallet -> "Open Google Wallet"
                        systemStatus.hasSamsungWallet -> "Open Samsung Wallet"
                        else -> "System NFC Pay Bridge"
                    },
                    icon = Icons.Filled.Wallet,
                    accentBg = MarathonCobalt,
                    accentInk = Color.White,
                    testTag = "bridge_primary_wallet_button",
                    onClick = {
                        val target = when {
                            systemStatus.hasGoogleWallet -> ShortcutTarget.GOOGLE_WALLET
                            systemStatus.hasSamsungWallet -> ShortcutTarget.SAMSUNG_WALLET
                            else -> ShortcutTarget.GOOGLE_WALLET
                        }
                        onLaunchSystemWallet(target, "System Pay Bridge")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 3. Workspace Modules (moved from old Bottom Navigation Bar)
        item(key = "workspace_modules_header") {
            Text(
                text = "WORKSPACE MODULES",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item(key = "workspace_modules") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WorkspaceModuleRow(
                    title = "NFC LAB & READER",
                    subtitle = if (systemStatus.isNfcEnabled) "Hardware NFC Reader · APDU Loopback Tester" else "Local APDU Loopback & NFC Diagnostics",
                    icon = Icons.Filled.Nfc,
                    badgeColor = MarathonCyan,
                    badgeInk = LightInk,
                    testTag = "menu_open_nfc_lab",
                    onClick = { onJumpToSection(WorkspaceSection.NFC_LAB) }
                )
                WorkspaceModuleRow(
                    title = "ACTIVITY LEDGER",
                    subtitle = "$logCount encrypted tap, scan & handoff records",
                    icon = Icons.Filled.History,
                    badgeColor = MarathonVermilion,
                    badgeInk = Color.White,
                    testTag = "menu_open_ledger",
                    onClick = { onJumpToSection(WorkspaceSection.LEDGER) }
                )
                WorkspaceModuleRow(
                    title = "SECURITY & VAULT",
                    subtitle = "$passCount encrypted passes · Themes · Biometrics · Backup",
                    icon = Icons.Filled.Security,
                    badgeColor = MarathonVolt,
                    badgeInk = LightInk,
                    testTag = "menu_open_security",
                    onClick = { onJumpToSection(WorkspaceSection.SECURITY) }
                )
            }
        }

        // 4. Immediate Vault Lock Action
        item(key = "lock_action") {
            OutlinedButton(
                onClick = onLockNow,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("lock_vault_icon_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "LOCK ENCRYPTED VAULT",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Composable
private fun WorkspaceActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentBg: Color,
    accentInk: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = accentBg,
        border = BorderStroke(2.2.dp, LightInk),
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(accentInk.copy(alpha = 0.14f), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentInk,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = accentInk,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = accentInk.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkspaceModuleRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeColor: Color,
    badgeInk: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = badgeColor,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.8.dp, LightInk),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
