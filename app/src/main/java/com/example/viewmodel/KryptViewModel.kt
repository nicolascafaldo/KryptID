package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.nfc.Tag
import android.os.Build
import android.provider.MediaStore
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.VaultDatabase
import com.example.data.model.BarcodeType
import com.example.data.model.HoloSkinStyle
import com.example.data.model.HudThemePreset
import com.example.data.model.PassCategory
import com.example.data.model.ShortcutTarget
import com.example.data.model.TapLogDirection
import com.example.data.model.TapLogEntry
import com.example.data.model.WalletPass
import com.example.data.repository.VaultLockState
import com.example.data.repository.VaultRepository
import com.example.nfc.ActiveHceSession
import com.example.nfc.KryptHceProtocol
import com.example.nfc.LiveHceTapEvent
import com.example.nfc.LoopbackResult
import com.example.nfc.NfcReaderEngine
import com.example.nfc.ScannedNfcResult
import com.example.nfc.SystemWalletStatus
import com.example.nfc.WalletBridgeHelper
import com.example.security.VaultCryptoEngine
import com.example.security.VaultMetadata
import com.example.security.VaultPreferences
import com.example.util.BarcodeEngine
import com.example.util.CardCloneAnalyzer
import com.example.util.ClonedCardData
import com.example.util.DecodedBarcode
import com.example.util.ExtractedHoloSkin
import com.example.util.HoloSkinExtractor
import com.example.util.PassImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

data class NfcLabUiState(
    val isReaderActive: Boolean = false,
    val lastScanResult: ScannedNfcResult? = null,
    val lastLoopbackResult: LoopbackResult? = null,
    val selectedLoopbackPassId: String? = null
)

class KryptViewModel(application: Application) : AndroidViewModel(application) {

    private val database = VaultDatabase.getInstance(application)
    private val preferences = VaultPreferences(application)
    private val repository = VaultRepository(database.vaultDao(), preferences)

    val lockState: StateFlow<VaultLockState> = repository.lockState

    val metadata: StateFlow<VaultMetadata> = repository.metadataFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = VaultMetadata()
    )

    val allPasses: StateFlow<List<WalletPass>> = repository.passesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val tapLogs: StateFlow<List<TapLogEntry>> = repository.logsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _selectedCategory = MutableStateFlow<PassCategory?>(null)
    val selectedCategory: StateFlow<PassCategory?> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredPasses: StateFlow<List<WalletPass>> = combine(
        allPasses,
        _selectedCategory,
        _searchQuery
    ) { passes, category, query ->
        val q = query.trim()
        passes.filter { pass ->
            val catMatch = category == null || pass.category == category
            val queryMatch = q.isEmpty() ||
                pass.title.contains(q, ignoreCase = true) ||
                pass.issuer.contains(q, ignoreCase = true) ||
                pass.subtitle.contains(q, ignoreCase = true) ||
                pass.fields.values.any { it.contains(q, ignoreCase = true) }
            catMatch && queryMatch
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val armedPass: StateFlow<WalletPass?> = ActiveHceSession.armedPass
    val armedUntilMillis: StateFlow<Long> = ActiveHceSession.armedUntilMillis

    private val _lastLiveTapEvent = MutableStateFlow<LiveHceTapEvent?>(null)
    val lastLiveTapEvent: StateFlow<LiveHceTapEvent?> = _lastLiveTapEvent.asStateFlow()

    private val _nfcLabState = MutableStateFlow(NfcLabUiState())
    val nfcLabState: StateFlow<NfcLabUiState> = _nfcLabState.asStateFlow()

    private val _systemWalletStatus = MutableStateFlow(WalletBridgeHelper.inspectStatus(application))
    val systemWalletStatus: StateFlow<SystemWalletStatus> = _systemWalletStatus.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _hapticPulseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val hapticPulseEvents: SharedFlow<Unit> = _hapticPulseEvents.asSharedFlow()

    private var backgroundedAtMillis: Long = 0L

    init {
        viewModelScope.launch {
            repository.refreshInitialState()
        }
        // Listen to live hardware HostApduService taps and persist ATC + encrypted tap logs
        viewModelScope.launch {
            ActiveHceSession.tapEvents.collect { event ->
                _lastLiveTapEvent.value = event
                _hapticPulseEvents.tryEmit(Unit)
                repository.incrementPassAtc(event.passId, event.atc)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.HCE_EMULATED,
                        passTitle = event.passTitle,
                        summary = "Contactless HCE tap completed · AID ${event.aidHex}",
                        cryptogramPreview = event.cryptogramHex,
                        atc = event.atc,
                        statusWord = event.statusWord,
                        apduTrace = event.apduTrace
                    )
                )
            }
        }
        // Auto-disarm timer watchdog
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                val expiry = ActiveHceSession.armedUntilMillis.value
                if (expiry > 0L && System.currentTimeMillis() >= expiry) {
                    ActiveHceSession.disarm()
                }
            }
        }
    }

    fun refreshSystemWalletStatus() {
        _systemWalletStatus.value = WalletBridgeHelper.inspectStatus(getApplication())
    }

    fun onAppBackgrounded() {
        if (lockState.value == VaultLockState.Unlocked) {
            backgroundedAtMillis = System.currentTimeMillis()
        }
    }

    fun onAppResumed() {
        refreshSystemWalletStatus()
        if (lockState.value == VaultLockState.Unlocked && backgroundedAtMillis > 0L) {
            val timeoutMs = metadata.value.autoLockSeconds * 1000L
            val elapsed = System.currentTimeMillis() - backgroundedAtMillis
            if (timeoutMs == 0L || elapsed >= timeoutMs) {
                lockVault()
            }
            backgroundedAtMillis = 0L
        }
    }

    // --- Vault Security ---

    fun initializeVault(
        passphrase: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            repository.initializeVault(passphrase)
                .onSuccess {
                    _snackbarEvents.tryEmit("AES-256-GCM local vault initialized")
                    onSuccess()
                }
                .onFailure { onError(it.message ?: "Failed to initialize vault") }
        }
    }

    fun unlockWithPassphrase(passphrase: String, onError: (String) -> Unit) {
        viewModelScope.launch {
            repository.unlockWithPassphrase(passphrase)
                .onSuccess { _hapticPulseEvents.tryEmit(Unit) }
                .onFailure { onError("Invalid passphrase. Decryption tag rejected.") }
        }
    }

    fun prepareBiometricEncryptCipher(): Result<Cipher> = repository.prepareBiometricEncryptCipher()

    fun enableBiometricWithCipher(cipher: Cipher) {
        viewModelScope.launch {
            repository.enableBiometricWithCipher(cipher)
                .onSuccess { _snackbarEvents.tryEmit("Biometric Keystore unlock armed") }
                .onFailure { _snackbarEvents.tryEmit(it.message ?: "Biometric enrollment failed") }
        }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            repository.disableBiometric()
            _snackbarEvents.tryEmit("Biometric unlock disabled")
        }
    }

    suspend fun prepareBiometricDecryptCipher(): Result<Cipher> =
        repository.prepareBiometricDecryptCipher()

    fun unlockWithBiometricCipher(cipher: Cipher, onError: (String) -> Unit) {
        viewModelScope.launch {
            repository.unlockWithBiometricCipher(cipher)
                .onSuccess { _hapticPulseEvents.tryEmit(Unit) }
                .onFailure { onError("Biometric unlock failed. Use passphrase.") }
        }
    }

    fun changePassphrase(
        currentPass: String,
        newPass: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            repository.changePassphrase(currentPass, newPass)
                .onSuccess { onResult(true, "Master key re-wrapped with new passphrase") }
                .onFailure { onResult(false, it.message ?: "Current passphrase did not match") }
        }
    }

    fun lockVault() {
        repository.lockVault()
    }

    fun wipeVault() {
        viewModelScope.launch {
            repository.wipeVault()
            _snackbarEvents.tryEmit("Vault wiped securely")
        }
    }

    fun setHudTheme(preset: HudThemePreset) {
        viewModelScope.launch { repository.setHudTheme(preset) }
    }

    fun setAutoLockSeconds(seconds: Int) {
        viewModelScope.launch { repository.setAutoLockSeconds(seconds) }
    }

    // --- Wallet Passes & HCE ---

    fun selectCategory(category: PassCategory?) {
        _selectedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun savePass(pass: WalletPass) {
        viewModelScope.launch {
            val prepared = if (pass.isNfcEnabled && pass.hceSecretHex.isBlank()) {
                pass.copy(
                    virtualTokenId = pass.virtualTokenId.ifBlank { VaultCryptoEngine.generateVirtualTokenId() },
                    hceSecretHex = VaultCryptoEngine.generateRandomHex(32),
                    hceAid = pass.hceAid.ifBlank {
                        if (pass.category == PassCategory.TRANSIT_ACCESS) {
                            KryptHceProtocol.AID_TRANSIT_ACCESS
                        } else {
                            KryptHceProtocol.AID_CONTACTLESS_TOKEN
                        }
                    }
                )
            } else pass

            repository.upsertPass(prepared)
                .onSuccess { _snackbarEvents.tryEmit("Saved \"${prepared.title}\"") }
                .onFailure { _snackbarEvents.tryEmit(it.message ?: "Failed to save pass") }
        }
    }

    fun togglePin(pass: WalletPass) {
        savePass(pass.copy(isPinned = !pass.isPinned))
    }

    fun deletePass(pass: WalletPass) {
        viewModelScope.launch {
            repository.deletePass(pass.id)
            _snackbarEvents.tryEmit("Removed \"${pass.title}\"")
        }
    }

    fun armNfcPass(pass: WalletPass) {
        val readyPass = if (pass.hceSecretHex.isBlank()) {
            pass.copy(
                isNfcEnabled = true,
                virtualTokenId = pass.virtualTokenId.ifBlank { VaultCryptoEngine.generateVirtualTokenId() },
                hceSecretHex = VaultCryptoEngine.generateRandomHex(32)
            ).also { savePass(it) }
        } else pass

        ActiveHceSession.armPass(readyPass, durationMillis = 60_000L)
        _lastLiveTapEvent.value = null
        _hapticPulseEvents.tryEmit(Unit)
    }

    fun disarmNfc() {
        ActiveHceSession.disarm()
    }

    fun launchSystemWalletBridge(context: Context, target: ShortcutTarget, passTitle: String = "System Pay Bridge") {
        val msg = WalletBridgeHelper.launchSystemWallet(context, target)
        _snackbarEvents.tryEmit(msg)
        viewModelScope.launch {
            repository.logActivity(
                TapLogEntry(
                    direction = TapLogDirection.WALLET_HANDOFF,
                    passTitle = passTitle,
                    summary = msg,
                    statusWord = "BRIDGE"
                )
            )
        }
    }

    // --- Barcode, Holo-Skin, .pkpass & Encrypted Backup ---

    fun decodeBarcodeFromPhotoUri(uri: Uri, onResult: (DecodedBarcode?) -> Unit) {
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                loadBitmapFromUri(uri)?.let { bmp ->
                    val res = BarcodeEngine.decodeBarcodeFromBitmap(bmp)
                    bmp.recycle()
                    res
                }
            }
            if (decoded != null) {
                _hapticPulseEvents.tryEmit(Unit)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.BARCODE_SCANNED,
                        passTitle = "Photo Barcode Scan",
                        summary = "${decoded.type.displayName} decoded from image",
                        statusWord = "OK"
                    )
                )
            }
            onResult(decoded)
        }
    }

    fun cloneCardFromPhotoUri(uri: Uri, onResult: (ClonedCardData?) -> Unit) {
        viewModelScope.launch {
            val cloned = withContext(Dispatchers.IO) {
                loadBitmapFromUri(uri)?.let { bmp ->
                    try {
                        CardCloneAnalyzer.analyzeCardBitmap(bmp, getApplication())
                    } finally {
                        runCatching { bmp.recycle() }
                    }
                }
            }
            if (cloned != null) {
                _hapticPulseEvents.tryEmit(Unit)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.BARCODE_SCANNED,
                        passTitle = cloned.title.ifBlank { "Photo Card Clone" },
                        summary = cloned.summaryMessage,
                        statusWord = "OK"
                    )
                )
            }
            onResult(cloned)
        }
    }

    fun cloneCardFromBitmap(bitmap: Bitmap, onResult: (ClonedCardData?) -> Unit) {
        cloneCardFromFrontAndBack(frontBitmap = bitmap, backBitmap = null, onResult = onResult)
    }

    fun cloneCardFromFrontAndBack(
        frontBitmap: Bitmap,
        backBitmap: Bitmap?,
        onResult: (ClonedCardData?) -> Unit
    ) {
        cloneCardFromFrontAndBackFrames(
            frontFrames = listOf(frontBitmap),
            backFrames = if (backBitmap != null) listOf(backBitmap) else emptyList(),
            onResult = onResult
        )
    }

    fun cloneCardFromFrontAndBackFrames(
        frontFrames: List<Bitmap>,
        backFrames: List<Bitmap>,
        onResult: (ClonedCardData?) -> Unit
    ) {
        viewModelScope.launch {
            val cloned = runCatching {
                CardCloneAnalyzer.analyzeFrontAndBackFrames(frontFrames, backFrames, getApplication())
            }.getOrNull()
            if (cloned != null) {
                _hapticPulseEvents.tryEmit(Unit)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.BARCODE_SCANNED,
                        passTitle = cloned.title.ifBlank { "Card Clone" },
                        summary = cloned.summaryMessage,
                        statusWord = "OK"
                    )
                )
            }
            onResult(cloned)
        }
    }

    fun cloneCardFromFrontAndBackUris(
        frontUri: Uri,
        backUri: Uri?,
        onResult: (ClonedCardData?) -> Unit
    ) {
        viewModelScope.launch {
            val cloned = withContext(Dispatchers.IO) {
                val frontBmp = loadBitmapFromUri(frontUri) ?: return@withContext null
                val backBmp = backUri?.let { loadBitmapFromUri(it) }
                try {
                    CardCloneAnalyzer.analyzeFrontAndBack(frontBmp, backBmp, getApplication())
                } finally {
                    runCatching { frontBmp.recycle() }
                    if (backBmp != null) runCatching { backBmp.recycle() }
                }
            }
            if (cloned != null) {
                _hapticPulseEvents.tryEmit(Unit)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.BARCODE_SCANNED,
                        passTitle = cloned.title.ifBlank { "Photo Card Clone" },
                        summary = cloned.summaryMessage,
                        statusWord = "OK"
                    )
                )
            }
            onResult(cloned)
        }
    }

    fun extractHoloSkinFromPhotoUri(uri: Uri, onResult: (ExtractedHoloSkin?) -> Unit) {
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) {
                loadBitmapFromUri(uri)?.let { bmp ->
                    val skin = HoloSkinExtractor.extractSkinFromBitmap(bmp)
                    bmp.recycle()
                    skin
                }
            }
            onResult(extracted)
        }
    }

    fun extractHoloSkinFromBitmap(bitmap: Bitmap, onResult: (ExtractedHoloSkin) -> Unit) {
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.Default) {
                HoloSkinExtractor.extractSkinFromBitmap(bitmap)
            }
            onResult(extracted)
        }
    }

    fun importPassFile(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                PassImporter.importFromUri(getApplication(), uri)
            }
            result.onSuccess { imported ->
                repository.upsertPass(imported)
                _hapticPulseEvents.tryEmit(Unit)
                _snackbarEvents.tryEmit("Imported \"${imported.title}\" into vault")
            }.onFailure {
                _snackbarEvents.tryEmit(it.message ?: "Could not parse pass file")
            }
        }
    }

    fun exportPassJson(pass: WalletPass, onJsonReady: (String) -> Unit) {
        viewModelScope.launch {
            val json = repository.exportPassJson(pass)
            onJsonReady(json)
        }
    }

    fun exportVaultBackupToUri(uri: Uri, backupPassphrase: String) {
        viewModelScope.launch {
            val res = repository.exportEncryptedVaultBackup(
                backupPassphrase = backupPassphrase,
                passes = allPasses.value,
                logs = tapLogs.value
            )
            res.onSuccess { envelopeJson ->
                val writeRes = withContext(Dispatchers.IO) {
                    runCatching {
                        getApplication<Application>().contentResolver
                            .openOutputStream(uri)?.use { out ->
                                out.write(envelopeJson.toByteArray(Charsets.UTF_8))
                            } ?: error("Cannot open destination file.")
                    }
                }
                writeRes.onSuccess {
                    _snackbarEvents.tryEmit("Encrypted .kryptvault backup exported")
                }.onFailure {
                    _snackbarEvents.tryEmit(it.message ?: "Export write failed")
                }
            }.onFailure {
                _snackbarEvents.tryEmit(it.message ?: "Encryption failed")
            }
        }
    }

    fun importVaultBackupFromUri(uri: Uri, backupPassphrase: String) {
        viewModelScope.launch {
            val textRes = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver
                        .openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error("Cannot read backup file.")
                }
            }
            textRes.onSuccess { json ->
                repository.importEncryptedVaultBackup(json, backupPassphrase)
                    .onSuccess { count ->
                        _snackbarEvents.tryEmit("Restored $count encrypted passes from backup")
                    }
                    .onFailure {
                        _snackbarEvents.tryEmit(it.message ?: "Wrong backup passphrase or invalid file")
                    }
            }.onFailure {
                _snackbarEvents.tryEmit(it.message ?: "Unable to open backup file")
            }
        }
    }

    // --- NFC Terminal & Tag Lab ---

    fun setReaderModeActive(active: Boolean) {
        _nfcLabState.value = _nfcLabState.value.copy(isReaderActive = active)
    }

    fun onNfcTagDiscovered(tag: Tag) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                NfcReaderEngine.inspectTag(tag, allPasses.value)
            }
            _nfcLabState.value = _nfcLabState.value.copy(lastScanResult = result)
            _hapticPulseEvents.tryEmit(Unit)

            repository.logActivity(
                TapLogEntry(
                    direction = if (result.isKryptIdToken) {
                        TapLogDirection.TERMINAL_VERIFIED
                    } else {
                        TapLogDirection.TAG_SCANNED
                    },
                    passTitle = if (result.isKryptIdToken) result.tokenId else "NFC Tag ${result.uidHex}",
                    summary = result.summary,
                    cryptogramPreview = result.cryptogramHex,
                    atc = result.atc,
                    statusWord = result.statusWord,
                    apduTrace = result.apduTrace
                )
            )
        }
    }

    fun importScannedTagToVault(scan: ScannedNfcResult) {
        val newPass = WalletPass(
            title = if (scan.isKryptIdToken) "Verified ${scan.tokenId}" else "NFC Badge ${scan.uidHex.takeLast(5)}",
            issuer = if (scan.isKryptIdToken) "KRYPTID TERMINAL" else "PHYSICAL NFC TAG",
            subtitle = scan.ndefText.ifBlank { scan.technologies.joinToString(" · ") },
            category = PassCategory.TRANSIT_ACCESS,
            isNfcEnabled = true,
            virtualTokenId = scan.tokenId.ifBlank { VaultCryptoEngine.generateVirtualTokenId() },
            hceAid = KryptHceProtocol.AID_TRANSIT_ACCESS,
            hceSecretHex = VaultCryptoEngine.generateRandomHex(32),
            ndefPayload = scan.ndefText.ifBlank { "uid://${scan.uidHex}" },
            barcodeType = BarcodeType.QR_CODE,
            barcodeValue = scan.ndefText.ifBlank { scan.uidHex },
            fields = mapOf(
                "UID" to scan.uidHex,
                "TECH" to scan.technologies.joinToString(", "),
                "NDEF" to scan.ndefText.ifBlank { "NONE" }
            ),
            primaryHex = 0xFF0A1B2A,
            secondaryHex = 0xFF103247,
            accentHex = 0xFF00F0FF,
            skinStyle = HoloSkinStyle.TRON_LASER
        )
        savePass(newPass)
    }

    fun runLocalLoopbackTest(pass: WalletPass) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                KryptHceProtocol.runLocalLoopbackHandshake(pass)
            }
            _nfcLabState.value = _nfcLabState.value.copy(
                lastLoopbackResult = result,
                selectedLoopbackPassId = pass.id
            )
            _hapticPulseEvents.tryEmit(Unit)
            if (result.success) {
                repository.incrementPassAtc(pass.id, result.atc)
                repository.logActivity(
                    TapLogEntry(
                        direction = TapLogDirection.LOOPBACK_TEST,
                        passTitle = pass.title,
                        summary = "Local APDU loopback verified (${if (result.verifiedSignature) "HMAC VALID" else "INVALID"})",
                        cryptogramPreview = result.cryptogramHex,
                        atc = result.atc,
                        statusWord = result.statusWord,
                        apduTrace = result.apduTrace
                    )
                )
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _snackbarEvents.tryEmit("Activity ledger cleared")
        }
    }

    private fun loadBitmapFromUri(uri: Uri): Bitmap? {
        return runCatching {
            val resolver = getApplication<Application>().contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val maxDim = maxOf(info.size.width, info.size.height)
                    if (maxDim > 1800) {
                        val scale = 1800f / maxDim
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val raw = MediaStore.Images.Media.getBitmap(resolver, uri)
                val maxDim = maxOf(raw.width, raw.height)
                if (maxDim > 1800) {
                    val scale = 1800f / maxDim
                    val scaled = raw.scale(
                        (raw.width * scale).toInt().coerceAtLeast(1),
                        (raw.height * scale).toInt().coerceAtLeast(1)
                    )
                    if (scaled !== raw) raw.recycle()
                    scaled
                } else raw
            }
        }.getOrNull()
    }
}
