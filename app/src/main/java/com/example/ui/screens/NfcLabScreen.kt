package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.WalletPass
import com.example.nfc.ScannedNfcResult
import com.example.nfc.SystemWalletStatus
import com.example.ui.components.ChamferedHudPanel
import com.example.ui.components.NfcPulseField
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.NfcLabUiState

@Composable
fun NfcLabScreen(
    labState: NfcLabUiState,
    nfcPasses: List<WalletPass>,
    systemStatus: SystemWalletStatus,
    onRunLoopback: (WalletPass) -> Unit,
    onImportTag: (ScannedNfcResult) -> Unit,
    onOpenNfcSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedPassId by remember(nfcPasses) {
        mutableStateOf(labState.selectedLoopbackPassId ?: nfcPasses.firstOrNull()?.id)
    }
    val selectedPass = nfcPasses.firstOrNull { it.id == selectedPassId } ?: nfcPasses.firstOrNull()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "lab_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "NFC TERMINAL & TAG LAB",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Real Android NfcAdapter Reader Mode · ISO 7816-4 APDU Verifier & Physical Tag Inspector",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 1. Live Hardware Reader Terminal Panel
        item(key = "reader_terminal") {
            ChamferedHudPanel(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (labState.isReaderActive && systemStatus.isNfcEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outline
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Nfc,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "HARDWARE NFC READER",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (systemStatus.isNfcEnabled && labState.isReaderActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = when {
                                    !systemStatus.hasNfcHardware -> "NO NFC CHIP"
                                    !systemStatus.isNfcEnabled -> "NFC DISABLED"
                                    labState.isReaderActive -> "LISTENING"
                                    else -> "STANDBY"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (systemStatus.isNfcEnabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    NfcPulseField(
                        accentColor = MaterialTheme.colorScheme.secondary,
                        isLive = systemStatus.isNfcEnabled && labState.isReaderActive
                    )

                    Text(
                        text = when {
                            !systemStatus.hasNfcHardware ->
                                "This device/emulator does not expose physical NFC hardware. Use Local Loopback Mode below to run and inspect the live ISO-DEP APDU cryptographic handshake."
                            !systemStatus.isNfcEnabled ->
                                "Enable NFC in Android Settings to tap another kryptID phone or scan physical NFC tags and transit keycards."
                            else ->
                                "Hold another Android phone running kryptID (with NFC Armed) or any physical NFC tag/card against the back of this device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (systemStatus.hasNfcHardware && !systemStatus.isNfcEnabled) {
                        OutlinedButton(
                            onClick = onOpenNfcSettings,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_nfc_settings_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("OPEN ANDROID NFC SETTINGS", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // 2. Last Real Hardware Scan Result
        val scan = labState.lastScanResult
        if (scan != null) {
            item(key = "live_scan_result") {
                ChamferedHudPanel(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (scan.isKryptIdToken && scan.signatureVerified) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (scan.isKryptIdToken) Icons.Filled.VerifiedUser else Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (scan.isKryptIdToken) "TOKEN VERIFIED · SW ${scan.statusWord}" else "PHYSICAL NFC TAG READ",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(text = scan.summary, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "UID: ${scan.uidHex}  ·  TECH: ${scan.technologies.joinToString(", ")}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        if (scan.isKryptIdToken) {
                            Text(
                                text = "TOKEN: ${scan.tokenId}  ·  ATC #${scan.atc}\nCRYPTOGRAM: ${scan.cryptogramHex}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (scan.ndefText.isNotBlank()) {
                            Text(
                                text = "NDEF PAYLOAD: ${scan.ndefText}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (scan.apduTrace.isNotEmpty()) {
                            ApduTraceBox(trace = scan.apduTrace)
                        }

                        Button(
                            onClick = { onImportTag(scan) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("import_scanned_tag_button")
                        ) {
                            Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("IMPORT TAG / TOKEN INTO VAULT", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // 3. Explicit Local Loopback Protocol Verifier
        item(key = "local_loopback_section") {
            ChamferedHudPanel(
                modifier = Modifier.fillMaxWidth(),
                borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Science,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = "ISO-DEP APDU VERIFIER",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "LOCAL LOOPBACK MODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = "Runs a live in-process ISO 7816-4 SELECT AID + GET CRYPTOGRAM handshake directly against KryptHceProtocol without needing a second NFC phone nearby.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (nfcPasses.isEmpty()) {
                        Text(
                            text = "Create an NFC-enabled pass in your Vault to run APDU verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(nfcPasses) { pass ->
                                FilterChip(
                                    selected = selectedPass?.id == pass.id,
                                    onClick = { selectedPassId = pass.id },
                                    label = { Text(pass.title) }
                                )
                            }
                        }

                        Button(
                            onClick = { selectedPass?.let(onRunLoopback) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("run_loopback_apdu_button")
                        ) {
                            Text("EXECUTE APDU HANDSHAKE TEST", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    val loopback = labState.lastLoopbackResult
                    if (loopback != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (loopback.success && loopback.verifiedSignature) {
                                        "ACCESS GRANTED · HMAC-SHA256 VERIFIED (${loopback.statusWord})"
                                    } else {
                                        "HANDSHAKE FAILED · SW ${loopback.statusWord}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "CARD: ${loopback.passTitle} · TOKEN: ${loopback.tokenId} · ATC #${loopback.atc}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = "CRYPTOGRAM: ${loopback.cryptogramHex}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        ApduTraceBox(trace = loopback.apduTrace)
                    }
                }
            }
        }
    }
}

@Composable
fun ApduTraceBox(trace: List<String>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "RAW ISO 7816-4 APDU TRANSCRIPT",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            trace.forEach { line ->
                Text(
                    text = line,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (line.trimStart().startsWith("<<") || line.startsWith("CARD")) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }
        }
    }
}
