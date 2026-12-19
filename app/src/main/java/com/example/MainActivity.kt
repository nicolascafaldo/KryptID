package com.example

import android.content.Context
import android.content.res.Configuration
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.model.WalletPass
import com.example.data.repository.VaultLockState
import com.example.nfc.WalletBridgeHelper
import com.example.ui.components.CyberGridBackdrop
import com.example.ui.screens.ActiveHceBroadcastOverlay
import com.example.ui.screens.AddPassAndScannerOverlay
import com.example.ui.screens.CardEditorEngineOverlay
import com.example.ui.screens.KeyGenEngineOverlay
import com.example.ui.screens.OptionsWorkspaceOverlay
import com.example.ui.screens.PassDetailOverlay
import com.example.ui.screens.VaultGateScreen
import com.example.ui.screens.WalletDeckScreen
import com.example.ui.screens.WorkspaceSection
import com.example.ui.theme.KryptIdTheme
import com.example.viewmodel.KryptViewModel
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val viewModel: KryptViewModel by viewModels()
    private var nfcAdapter: NfcAdapter? = null
    private var readerModeWanted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureFullScreenCutout()
        enterImmersiveFullScreen()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        setContent {
            val metadata by viewModel.metadata.collectAsStateWithLifecycle()
            val lockState by viewModel.lockState.collectAsStateWithLifecycle()
            val biometricAvailable = remember { isBiometricStrongAvailable() }

            KryptIdTheme(preset = metadata.hudThemePreset) {
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(Unit) {
                    viewModel.snackbarEvents.collect { msg ->
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.hapticPulseEvents.collect {
                        triggerHapticPulse()
                    }
                }

                when (lockState) {
                    VaultLockState.Loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CyberGridBackdrop()
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    VaultLockState.Uninitialized -> {
                        VaultGateScreen(
                            isSetupMode = true,
                            biometricAvailable = biometricAvailable,
                            biometricEnabled = false,
                            onInitializeVault = { pass, enableBio, onErr ->
                                viewModel.initializeVault(
                                    passphrase = pass,
                                    onSuccess = {
                                        if (enableBio && biometricAvailable) {
                                            launchBiometricEnrollment()
                                        }
                                    },
                                    onError = onErr
                                )
                            },
                            onUnlockPassphrase = { _, _ -> },
                            onRequestBiometricUnlock = {}
                        )
                    }

                    VaultLockState.Locked -> {
                        VaultGateScreen(
                            isSetupMode = false,
                            biometricAvailable = biometricAvailable,
                            biometricEnabled = metadata.biometricEnabled,
                            onInitializeVault = { _, _, _ -> },
                            onUnlockPassphrase = { pass, onErr ->
                                viewModel.unlockWithPassphrase(pass, onErr)
                            },
                            onRequestBiometricUnlock = {
                                launchBiometricUnlock { err ->
                                    lifecycleScope.launch { snackbarHostState.showSnackbar(err) }
                                }
                            }
                        )
                    }

                    VaultLockState.Unlocked -> {
                        UnlockedKryptApp(
                            viewModel = viewModel,
                            biometricAvailable = biometricAvailable,
                            snackbarHostState = snackbarHostState,
                            onReaderModeChanged = { active ->
                                readerModeWanted = active
                                syncNfcReaderMode()
                            },
                            onRequestBiometricToggle = { enable ->
                                if (enable) {
                                    launchBiometricEnrollment()
                                } else {
                                    viewModel.disableBiometric()
                                }
                            },
                            onLaunchSystemWallet = { target, title ->
                                viewModel.launchSystemWalletBridge(this@MainActivity, target, title)
                            },
                            onOpenNfcSettings = {
                                WalletBridgeHelper.openNfcSettings(this@MainActivity)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enterImmersiveFullScreen()
        viewModel.onAppResumed()
        syncNfcReaderMode()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersiveFullScreen()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enterImmersiveFullScreen()
    }

    private fun configureFullScreenCutout() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun enterImmersiveFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        window.decorView.post {
            val postController = WindowCompat.getInsetsController(window, window.decorView)
            postController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            postController.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onPause() {
        super.onPause()
        disableNfcReaderMode()
        viewModel.onAppBackgrounded()
    }

    private fun syncNfcReaderMode() {
        val adapter = nfcAdapter ?: return
        if (readerModeWanted && adapter.isEnabled && viewModel.lockState.value == VaultLockState.Unlocked) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V
            runCatching {
                adapter.enableReaderMode(
                    this,
                    { tag -> viewModel.onNfcTagDiscovered(tag) },
                    flags,
                    null
                )
                viewModel.setReaderModeActive(true)
            }
        } else {
            disableNfcReaderMode()
        }
    }

    private fun disableNfcReaderMode() {
        val adapter = nfcAdapter ?: return
        runCatching { adapter.disableReaderMode(this) }
        viewModel.setReaderModeActive(false)
    }

    private fun isBiometricStrongAvailable(): Boolean {
        val bm = BiometricManager.from(this)
        return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun launchBiometricEnrollment() {
        val cipherResult = viewModel.prepareBiometricEncryptCipher()
        val cipher = cipherResult.getOrNull() ?: return
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authedCipher = result.cryptoObject?.cipher ?: return
                    viewModel.enableBiometricWithCipher(authedCipher)
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Enroll kryptID Biometric Unlock")
            .setSubtitle("Bind AES-256 vault master key to Android Keystore")
            .setNegativeButtonText("Skip")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun launchBiometricUnlock(onError: (String) -> Unit) {
        lifecycleScope.launch {
            val cipherResult = viewModel.prepareBiometricDecryptCipher()
            val cipher = cipherResult.getOrElse {
                onError(it.message ?: "Biometric key unavailable. Use passphrase.")
                return@launch
            }
            val executor = ContextCompat.getMainExecutor(this@MainActivity)
            val prompt = BiometricPrompt(
                this@MainActivity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val authedCipher = result.cryptoObject?.cipher ?: return
                        viewModel.unlockWithBiometricCipher(authedCipher, onError)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        ) {
                            onError(errString.toString())
                        }
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock kryptID Vault")
                .setSubtitle("Authenticate to decrypt local credentials")
                .setNegativeButtonText("Use Passphrase")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        }
    }

    private fun triggerHapticPulse() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(45L)
                }
            }
        }
    }
}

@Composable
private fun UnlockedKryptApp(
    viewModel: KryptViewModel,
    biometricAvailable: Boolean,
    snackbarHostState: SnackbarHostState,
    onReaderModeChanged: (Boolean) -> Unit,
    onRequestBiometricToggle: (Boolean) -> Unit,
    onLaunchSystemWallet: (com.example.data.model.ShortcutTarget, String) -> Unit,
    onOpenNfcSettings: () -> Unit
) {
    val allPasses by viewModel.allPasses.collectAsStateWithLifecycle()
    val tapLogs by viewModel.tapLogs.collectAsStateWithLifecycle()
    val metadata by viewModel.metadata.collectAsStateWithLifecycle()
    val armedPass by viewModel.armedPass.collectAsStateWithLifecycle()
    val armedUntil by viewModel.armedUntilMillis.collectAsStateWithLifecycle()
    val lastLiveTap by viewModel.lastLiveTapEvent.collectAsStateWithLifecycle()
    val nfcLabState by viewModel.nfcLabState.collectAsStateWithLifecycle()
    val systemStatus by viewModel.systemWalletStatus.collectAsStateWithLifecycle()

    var focusedPass by remember { mutableStateOf<WalletPass?>(null) }
    var showOptionsWorkspace by rememberSaveable { mutableStateOf(false) }
    var workspaceSection by rememberSaveable { mutableStateOf(WorkspaceSection.MENU) }
    var activeDetailPassId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingPassId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAddHub by rememberSaveable { mutableStateOf(false) }
    var showKeyGenEngine by rememberSaveable { mutableStateOf(false) }

    val detailPass: WalletPass? = allPasses.firstOrNull { it.id == activeDetailPassId }
    val editingPass: WalletPass? = allPasses.firstOrNull { it.id == editingPassId }

    // Activate hardware NFC Reader Mode strictly while on NFC Lab inside Options Workspace (and not arming HCE)
    DisposableEffect(showOptionsWorkspace, workspaceSection, armedPass) {
        val shouldRead = showOptionsWorkspace && workspaceSection == WorkspaceSection.NFC_LAB && armedPass == null
        onReaderModeChanged(shouldRead)
        onDispose {
            onReaderModeChanged(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CyberGridBackdrop()

        // Pure Chrome-Free Wallet Deck (No Top Bar, No Bottom Bar)
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0f),
            contentWindowInsets = WindowInsets.displayCutout,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            WalletDeckScreen(
                allPasses = allPasses,
                armedPass = armedPass,
                onActivePassChanged = { pass -> focusedPass = pass },
                onPassClick = { pass -> activeDetailPassId = pass.id },
                onArmNfc = viewModel::armNfcPass,
                onLaunchSystemWallet = onLaunchSystemWallet,
                onOpenOptions = {
                    workspaceSection = WorkspaceSection.MENU
                    showOptionsWorkspace = true
                },
                onOpenAddHub = { showAddHub = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        }

        // Unified Options & Workspace Overlay (Menu · NFC Lab · Ledger · Security)
        if (showOptionsWorkspace) {
            OptionsWorkspaceOverlay(
                selectedSection = workspaceSection,
                onSelectSection = { workspaceSection = it },
                activePass = focusedPass ?: allPasses.firstOrNull(),
                allPasses = allPasses,
                armedPass = armedPass,
                tapLogs = tapLogs,
                metadata = metadata,
                biometricAvailable = biometricAvailable,
                nfcLabState = nfcLabState,
                systemStatus = systemStatus,
                onClose = { showOptionsWorkspace = false },
                onOpenPassDetail = { pass -> activeDetailPassId = pass.id },
                onOpenCardEditor = { pass -> editingPassId = pass.id },
                onArmNfc = viewModel::armNfcPass,
                onOpenAddHub = { showAddHub = true },
                onOpenKeyGen = { showKeyGenEngine = true },
                onLaunchSystemWallet = onLaunchSystemWallet,
                onRunLoopback = viewModel::runLocalLoopbackTest,
                onImportTag = viewModel::importScannedTagToVault,
                onOpenNfcSettings = onOpenNfcSettings,
                onClearLogs = viewModel::clearLogs,
                onSelectHudTheme = viewModel::setHudTheme,
                onToggleBiometric = onRequestBiometricToggle,
                onSelectAutoLockSeconds = viewModel::setAutoLockSeconds,
                onChangePassphrase = viewModel::changePassphrase,
                onExportBackup = viewModel::exportVaultBackupToUri,
                onImportBackup = viewModel::importVaultBackupFromUri,
                onLockNow = {
                    showOptionsWorkspace = false
                    viewModel.lockVault()
                },
                onWipeVault = {
                    showOptionsWorkspace = false
                    viewModel.wipeVault()
                }
            )
        }

        // Full-Screen Pass Detail & Optical Scan Boost Overlay
        if (detailPass != null) {
            PassDetailOverlay(
                pass = detailPass,
                isArmed = armedPass?.id == detailPass.id,
                onClose = { activeDetailPassId = null },
                onOpenCardEditor = { editingPassId = detailPass.id },
                onArmNfc = { viewModel.armNfcPass(detailPass) },
                onTogglePin = { viewModel.togglePin(detailPass) },
                onLaunchSystemWallet = { target -> onLaunchSystemWallet(target, detailPass.title) },
                onExportJson = { cb -> viewModel.exportPassJson(detailPass, cb) },
                onDelete = {
                    viewModel.deletePass(detailPass)
                    activeDetailPassId = null
                }
            )
        }

        // Card Editor Engine Overlay (100 Styles, 10 Form Factors, Language, Symbols, Text & Freehand Drawing; Base Info Locked)
        if (editingPass != null) {
            CardEditorEngineOverlay(
                pass = editingPass,
                onDismiss = { editingPassId = null },
                onSaveCustomized = { updated ->
                    viewModel.savePass(updated)
                    editingPassId = null
                }
            )
        }

        // Key Gen Engine Overlay (Custom Keys & Hashes -> 3D Chips, Tags & Coins, 100 Styles + 10 Form Factors per Type)
        if (showKeyGenEngine) {
            KeyGenEngineOverlay(
                onDismiss = { showKeyGenEngine = false },
                onSaveKeyAsset = { keyPass ->
                    viewModel.savePass(keyPass)
                    showKeyGenEngine = false
                }
            )
        }

        // Guided Add Card Flow: Auto-Camera (Front + Back) -> 3D Preview -> Review & Edit -> Save/Cancel
        if (showAddHub) {
            AddPassAndScannerOverlay(
                onClose = { showAddHub = false },
                onSavePass = viewModel::savePass,
                onCloneCardFromFrontAndBack = viewModel::cloneCardFromFrontAndBack,
                onCloneCardFromFrontAndBackFrames = viewModel::cloneCardFromFrontAndBackFrames,
                onCloneCardFromFrontAndBackUris = viewModel::cloneCardFromFrontAndBackUris,
                onImportPassFile = viewModel::importPassFile
            )
        }

        // Active Real Android HCE Broadcast Overlay
        val liveArmed = armedPass
        if (liveArmed != null) {
            ActiveHceBroadcastOverlay(
                pass = liveArmed,
                armedUntilMillis = armedUntil,
                lastTapEvent = lastLiveTap,
                onDisarm = viewModel::disarmNfc,
                onRunLoopbackTest = {
                    viewModel.runLocalLoopbackTest(liveArmed)
                    viewModel.disarmNfc()
                    activeDetailPassId = null
                    workspaceSection = WorkspaceSection.NFC_LAB
                    showOptionsWorkspace = true
                }
            )
        }
    }
}
