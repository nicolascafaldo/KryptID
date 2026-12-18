package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PassCategory
import com.example.data.model.ShortcutTarget
import com.example.data.model.WalletPass
import com.example.ui.components.VerticalCardLoop
import com.example.ui.theme.LightInk

@Composable
fun WalletDeckScreen(
    allPasses: List<WalletPass>,
    armedPass: WalletPass?,
    onActivePassChanged: (WalletPass?) -> Unit,
    onPassClick: (WalletPass) -> Unit,
    onArmNfc: (WalletPass) -> Unit,
    onLaunchSystemWallet: (ShortcutTarget, String) -> Unit,
    onOpenOptions: () -> Unit,
    onOpenAddHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activePass by remember(allPasses) { mutableStateOf(allPasses.firstOrNull()) }
    val currentFront = allPasses.firstOrNull { it.id == activePass?.id } ?: allPasses.firstOrNull()
    val currentIdx = if (currentFront != null) {
        allPasses.indexOfFirst { it.id == currentFront.id }.coerceAtLeast(0)
    } else 0

    LaunchedEffect(currentFront) {
        onActivePassChanged(currentFront)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Pure Chrome-Free Center Stage: Vertical Infinite 3D Loop
        if (allPasses.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "VAULT EMPTY",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenAddHub,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, LightInk),
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("empty_add_first_card")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ADD CARD", style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = onOpenOptions,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("open_options_button")
                        ) {
                            Icon(
                                Icons.Filled.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "OPTIONS",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                VerticalCardLoop(
                    passes = allPasses,
                    armedPassId = armedPass?.id,
                    onActivePassChanged = { pass -> activePass = pass },
                    onFrontPassClick = onPassClick
                )

                // Clean Marathon vertical progress tick rail on far right edge
                if (allPasses.size > 1) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        repeat(allPasses.size) { i ->
                            val isSelected = i == currentIdx
                            Box(
                                modifier = Modifier
                                    .width(if (isSelected) 5.dp else 3.dp)
                                    .height(if (isSelected) 22.dp else 7.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                            )
                        }
                    }
                }
            }

            // Minimal Bottom Action Control: INSPECT + OPTIONS (plus 1-tap NFC/Wallet action when applicable)
            if (currentFront != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isBridge = currentFront.category == PassCategory.WALLET_SHORTCUT
                    val isNfc = currentFront.isNfcEnabled
                    val isFrontArmed = armedPass?.id == currentFront.id

                    if (isBridge || isNfc) {
                        Button(
                            onClick = {
                                if (isBridge) {
                                    val target = if (currentFront.shortcutTarget == ShortcutTarget.NONE) {
                                        ShortcutTarget.GOOGLE_WALLET
                                    } else currentFront.shortcutTarget
                                    onLaunchSystemWallet(target, currentFront.title)
                                } else {
                                    onArmNfc(currentFront)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, Color(0xFF0B0D12)),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1.1f)
                                .height(52.dp)
                                .testTag("active_card_primary_action")
                        ) {
                            Icon(
                                imageVector = if (isBridge) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.Contactless,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isBridge) "WALLET" else if (isFrontArmed) "ARMED" else "NFC",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = { onPassClick(currentFront) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(0.95f)
                                .height(52.dp)
                                .testTag("inspect_active_card_button")
                        ) {
                            Text(
                                text = "DETAILS",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenOptions,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("open_options_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Options",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onPassClick(currentFront) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("inspect_active_card_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCode2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "DETAILS",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Button(
                            onClick = onOpenOptions,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, Color(0xFF0B0D12)),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("open_options_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "OPTIONS",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
