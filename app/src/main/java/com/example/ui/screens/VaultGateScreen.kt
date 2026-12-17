package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.VaultCryptoEngine
import com.example.ui.components.ChamferedHudPanel

@Composable
fun VaultGateScreen(
    isSetupMode: Boolean,
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    onInitializeVault: (passphrase: String, enableBioAfter: Boolean, onError: (String) -> Unit) -> Unit,
    onUnlockPassphrase: (passphrase: String, onError: (String) -> Unit) -> Unit,
    onRequestBiometricUnlock: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var enrollBiometrics by remember { mutableStateOf(biometricAvailable) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val strength = remember(passphrase) { VaultCryptoEngine.evaluatePassphraseStrength(passphrase) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.size(68.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSetupMode) Icons.Filled.Shield else Icons.Filled.Lock,
                            contentDescription = "kryptID Vault Shield",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "kryptID",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isSetupMode) {
                        "LOCAL AES-256-GCM VAULT INITIALIZATION"
                    } else {
                        "ENCRYPTED VAULT LOCKED · AUTHENTICATE"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                ChamferedHudPanel(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = if (isSetupMode) {
                                "Create your master passphrase. All passes, HCE token keys, and tap logs stay 100% offline on this device."
                            } else {
                                "Enter your master passphrase or use hardware biometrics to unwrap the vault master key into RAM."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = passphrase,
                            onValueChange = {
                                passphrase = it
                                errorMessage = null
                            },
                            label = { Text("Master Passphrase") },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showPassword) "Hide passphrase" else "Show passphrase"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = if (isSetupMode) ImeAction.Next else ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!isSetupMode && !isWorking && passphrase.isNotBlank()) {
                                        isWorking = true
                                        onUnlockPassphrase(passphrase) { err ->
                                            isWorking = false
                                            errorMessage = err
                                        }
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_passphrase_input")
                        )

                        if (isSetupMode) {
                            // 4-segment tactical passphrase entropy meter
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    for (seg in 1..4) {
                                        val active = seg <= strength.score
                                        val segColor = when {
                                            !active -> MaterialTheme.colorScheme.outlineVariant
                                            strength.score <= 1 -> MaterialTheme.colorScheme.error
                                            strength.score == 2 -> MaterialTheme.colorScheme.tertiary
                                            strength.score == 3 -> MaterialTheme.colorScheme.secondary
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(5.dp)
                                                .background(segColor)
                                        )
                                    }
                                }
                                Text(
                                    text = "ENTROPY: ${strength.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = confirmPassphrase,
                                onValueChange = {
                                    confirmPassphrase = it
                                    errorMessage = null
                                },
                                label = { Text("Confirm Passphrase") },
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vault_confirm_passphrase_input")
                            )

                            if (biometricAvailable) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Enable Biometric Quick-Unlock",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "Wrap vault key in Android Keystore behind fingerprint/face",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = enrollBiometrics,
                                        onCheckedChange = { enrollBiometrics = it },
                                        modifier = Modifier.testTag("setup_biometric_switch")
                                    )
                                }
                            }
                        }

                        if (errorMessage != null) {
                            Text(
                                text = errorMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Button(
                            onClick = {
                                if (isSetupMode) {
                                    when {
                                        passphrase.length < 8 -> errorMessage = "Passphrase must be at least 8 characters."
                                        passphrase != confirmPassphrase -> errorMessage = "Passphrases do not match."
                                        else -> {
                                            isWorking = true
                                            onInitializeVault(
                                                passphrase,
                                                biometricAvailable && enrollBiometrics
                                            ) { err ->
                                                isWorking = false
                                                errorMessage = err
                                            }
                                        }
                                    }
                                } else {
                                    if (passphrase.isBlank()) {
                                        errorMessage = "Enter your master passphrase."
                                    } else {
                                        isWorking = true
                                        onUnlockPassphrase(passphrase) { err ->
                                            isWorking = false
                                            errorMessage = err
                                        }
                                    }
                                }
                            },
                            enabled = !isWorking,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag(if (isSetupMode) "initialize_vault_button" else "unlock_vault_button")
                        ) {
                            Text(
                                text = when {
                                    isWorking -> "DERIVING AES-256 KEY..."
                                    isSetupMode -> "INITIALIZE ENCRYPTED VAULT"
                                    else -> "UNLOCK VAULT"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        if (!isSetupMode && biometricAvailable && biometricEnabled) {
                            OutlinedButton(
                                onClick = onRequestBiometricUnlock,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("biometric_unlock_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fingerprint,
                                    contentDescription = "Biometric Unlock",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = "UNLOCK WITH BIOMETRICS",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "PBKDF2-HMAC-SHA256 · 120K ROUNDS · ZERO CLOUD",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}
