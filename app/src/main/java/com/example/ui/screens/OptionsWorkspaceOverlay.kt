package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    MENU("Options", Icons.Filled.GridView, "workspace_menu"),
    NFC_LAB("NFC Lab", Icons.Filled.Nfc, "workspace_nfc_lab"),
    LEDGER("Activity Ledger", Icons.Filled.History, "workspace_ledger"),
    SECURITY("Security & Vault", Icons.Filled.Security, "workspace_security")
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
                .navigationBarsPadding()
        ) {
            // Clean, focused Top Header — swaps seamlessly between Hub and Sub-Screen (no redundant tab bar)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = {
                            if (selectedSection != WorkspaceSection.MENU) {
                                onSelectSection(WorkspaceSection.MENU)
                            } else {
                                onClose()
                            }
                        },
                        modifier = Modifier.testTag("close_options_workspace_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (selectedSection != WorkspaceSection.MENU) "Back to Options" else "Back to Wallet",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Text(
                        text = selectedSection.label.uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (selectedSection == WorkspaceSection.MENU) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = "${allPasses.size} SAVED",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Compact Lock Pill in top-right (eliminates redundant bottom lock button)
                Surface(
                    onClick = onLockNow,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("workspace_lock_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Lock Vault",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "LOCK",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Smooth transitions between the calm Hub and dedicated tool sub-screens
            AnimatedContent(
                targetState = selectedSection,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "options_section_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { section ->
                when (section) {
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
                        onJumpToSection = onSelectSection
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
    onJumpToSection: (WorkspaceSection) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // 1. Current Asset Focus Card (clean, uncluttered, contextual)
        if (activePass != null) {
            item(key = "active_item") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionCaption("CURRENT ITEM")
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Subtle asset color indicator
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(activePass.primaryHex))
                                        .border(2.dp, Color(activePass.accentHex), CircleShape)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = activePass.title.ifBlank { activePass.issuer }.uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = activePass.subtitle.ifBlank { activePass.issuer.ifBlank { activePass.category.displayName } },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = activePass.assetType.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("menu_open_pass_detail")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CreditCard,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(7.dp))
                                    Text("INSPECT", style = MaterialTheme.typography.labelMedium)
                                }

                                OutlinedButton(
                                    onClick = { onOpenCardEditor(activePass) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("menu_open_card_editor")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(7.dp))
                                    Text("CUSTOMIZE", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            if (activePass.isNfcEnabled) {
                                val isArmed = armedPass?.id == activePass.id
                                OutlinedButton(
                                    onClick = { onArmNfc(activePass) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.2.dp, MarathonCyan),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("menu_arm_nfc")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Contactless,
                                        contentDescription = null,
                                        tint = MarathonCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isArmed) "NFC ARMED" else "TAP NFC",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MarathonCyan
                                    )
                                }
                            } else if (activePass.category == PassCategory.WALLET_SHORTCUT) {
                                OutlinedButton(
                                    onClick = {
                                        val target = if (activePass.shortcutTarget == ShortcutTarget.NONE) {
                                            ShortcutTarget.GOOGLE_WALLET
                                        } else activePass.shortcutTarget
                                        onLaunchSystemWallet(target, activePass.title)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.2.dp, MarathonCobalt),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("menu_launch_bridge")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("OPEN PAY BRIDGE", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Create New Assets (2 balanced, sleek action cards)
        item(key = "create_new") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCaption("CREATE")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CreateOptionCard(
                        title = "ADD CARD",
                        subtitle = "Scan or build",
                        icon = Icons.Filled.Add,
                        containerColor = MarathonVolt,
                        contentColor = LightInk,
                        borderColor = LightInk,
                        iconBg = LightInk.copy(alpha = 0.14f),
                        testTag = "add_pass_fab",
                        onClick = onOpenAddHub,
                        modifier = Modifier.weight(1f)
                    )
                    CreateOptionCard(
                        title = "KEY & TOKEN",
                        subtitle = "QR, PIN, phrase, key",
                        icon = Icons.Filled.Key,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        iconBg = MarathonCyan.copy(alpha = 0.16f),
                        iconTint = MarathonCyan,
                        testTag = "menu_open_key_gen",
                        onClick = onOpenKeyGen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. Tools & Vault — One Clean Unified Grouped Surface (no scattered neon boxes)
        item(key = "vault_tools") {
            val walletSubtitle = when {
                systemStatus.hasGoogleWallet -> "Open Google Wallet"
                systemStatus.hasSamsungWallet -> "Open Samsung Wallet"
                else -> "System NFC Pay Bridge"
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCaption("VAULT & TOOLS")
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        GroupedMenuRow(
                            title = "Pay Bridge",
                            subtitle = walletSubtitle,
                            icon = Icons.Filled.Wallet,
                            iconAccent = MarathonCobalt,
                            testTag = "bridge_primary_wallet_button",
                            onClick = {
                                val target = when {
                                    systemStatus.hasGoogleWallet -> ShortcutTarget.GOOGLE_WALLET
                                    systemStatus.hasSamsungWallet -> ShortcutTarget.SAMSUNG_WALLET
                                    else -> ShortcutTarget.GOOGLE_WALLET
                                }
                                onLaunchSystemWallet(target, "System Pay Bridge")
                            }
                        )
                        MenuHairlineDivider()
                        GroupedMenuRow(
                            title = "NFC Lab",
                            subtitle = if (systemStatus.isNfcEnabled) "Hardware reader & loopback" else "Local APDU diagnostics",
                            icon = Icons.Filled.Nfc,
                            iconAccent = MarathonCyan,
                            testTag = "menu_open_nfc_lab",
                            onClick = { onJumpToSection(WorkspaceSection.NFC_LAB) }
                        )
                        MenuHairlineDivider()
                        GroupedMenuRow(
                            title = "Activity Ledger",
                            subtitle = "$logCount saved event${if (logCount == 1) "" else "s"}",
                            icon = Icons.Filled.History,
                            iconAccent = MarathonVermilion,
                            testTag = "menu_open_ledger",
                            onClick = { onJumpToSection(WorkspaceSection.LEDGER) }
                        )
                        MenuHairlineDivider()
                        GroupedMenuRow(
                            title = "Security & Vault",
                            subtitle = "$passCount items · Theme, biometrics & backup",
                            icon = Icons.Filled.Security,
                            iconAccent = MarathonVolt,
                            testTag = "menu_open_security",
                            onClick = { onJumpToSection(WorkspaceSection.SECURITY) }
                        )
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun MenuHairlineDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
        thickness = 0.8.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
}

@Composable
private fun CreateOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    iconBg: Color,
    iconTint: Color = contentColor,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.2.dp, borderColor),
        tonalElevation = 2.dp,
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(iconBg, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GroupedMenuRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconAccent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconAccent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconAccent,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
