package com.example.data.repository

import android.util.Base64
import com.example.data.local.EncryptedPassEntity
import com.example.data.local.EncryptedTapLogEntity
import com.example.data.local.VaultDao
import com.example.data.model.BarcodeType
import com.example.data.model.EncryptedBackupEnvelope
import com.example.data.model.HoloSkinStyle
import com.example.data.model.HudThemePreset
import com.example.data.model.PassCategory
import com.example.data.model.ShortcutTarget
import com.example.data.model.TapLogDirection
import com.example.data.model.TapLogEntry
import com.example.data.model.VaultBackupPayload
import com.example.data.model.WalletPass
import com.example.nfc.ActiveHceSession
import com.example.nfc.KryptHceProtocol
import com.example.security.VaultCryptoEngine
import com.example.security.VaultMetadata
import com.example.security.VaultPreferences
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.crypto.Cipher
import javax.crypto.SecretKey

sealed interface VaultLockState {
    data object Loading : VaultLockState
    data object Uninitialized : VaultLockState
    data object Locked : VaultLockState
    data object Unlocked : VaultLockState
}

class VaultRepository(
    private val dao: VaultDao,
    private val preferences: VaultPreferences
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val passAdapter = moshi.adapter(WalletPass::class.java)
    private val logAdapter = moshi.adapter(TapLogEntry::class.java)
    private val backupPayloadAdapter = moshi.adapter(VaultBackupPayload::class.java)
    private val backupEnvelopeAdapter = moshi.adapter(EncryptedBackupEnvelope::class.java)

    private val masterKeyFlow = MutableStateFlow<SecretKey?>(null)
    private val _lockState = MutableStateFlow<VaultLockState>(VaultLockState.Loading)
    val lockState: StateFlow<VaultLockState> = _lockState.asStateFlow()

    val metadataFlow: Flow<VaultMetadata> = preferences.metadataFlow

    @OptIn(ExperimentalCoroutinesApi::class)
    val passesFlow: Flow<List<WalletPass>> = masterKeyFlow.flatMapLatest { key ->
        if (key == null) {
            flowOf(emptyList())
        } else {
            dao.observeAllPasses().map { entities ->
                entities.mapNotNull { entity ->
                    runCatching {
                        val json = VaultCryptoEngine.decryptString(entity.encryptedPayload, key)
                        passAdapter.fromJson(json)
                    }.getOrNull()
                }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val logsFlow: Flow<List<TapLogEntry>> = masterKeyFlow.flatMapLatest { key ->
        if (key == null) {
            flowOf(emptyList())
        } else {
            dao.observeAllLogs().map { entities ->
                entities.mapNotNull { entity ->
                    runCatching {
                        val json = VaultCryptoEngine.decryptString(entity.encryptedPayload, key)
                        logAdapter.fromJson(json)
                    }.getOrNull()
                }
            }
        }
    }

    suspend fun refreshInitialState() {
        val meta = preferences.getMetadata()
        _lockState.value = when {
            !meta.isInitialized -> VaultLockState.Uninitialized
            masterKeyFlow.value != null -> VaultLockState.Unlocked
            else -> VaultLockState.Locked
        }
    }

    suspend fun initializeVault(
        passphrase: String
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            require(passphrase.length >= 8) { "Passphrase must be at least 8 characters." }
            val salt = VaultCryptoEngine.generateSalt()
            val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            val derivedKey = VaultCryptoEngine.deriveKeyFromPassphrase(passphrase.toCharArray(), salt)
            val masterKey = VaultCryptoEngine.generateRandomSecretKey()
            val wrapped = VaultCryptoEngine.wrapKeyWithPassphraseKey(masterKey, derivedKey)
            preferences.saveVaultInitialization(saltB64, wrapped)
            masterKeyFlow.value = masterKey
            _lockState.value = VaultLockState.Unlocked
            logVaultInitializedInternal(masterKey)
        }
    }

    suspend fun unlockWithPassphrase(passphrase: String): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val meta = preferences.getMetadata()
            require(meta.isInitialized) { "Vault is not initialized." }
            val salt = Base64.decode(meta.kdfSaltBase64, Base64.NO_WRAP)
            val derivedKey = VaultCryptoEngine.deriveKeyFromPassphrase(passphrase.toCharArray(), salt)
            val masterKey = VaultCryptoEngine.unwrapKeyWithPassphraseKey(
                meta.wrappedMasterKeyByPassphrase,
                derivedKey
            )
            purgeLegacyDemoPassesInternal(masterKey)
            masterKeyFlow.value = masterKey
            _lockState.value = VaultLockState.Unlocked
        }
    }

    fun prepareBiometricEncryptCipher(): Result<Cipher> = runCatching {
        VaultCryptoEngine.createBiometricEncryptCipher()
    }

    suspend fun enableBiometricWithCipher(cipher: Cipher): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val masterKey = masterKeyFlow.value ?: error("Vault must be unlocked first.")
            val (wrapped, iv) = VaultCryptoEngine.wrapMasterKeyWithBiometricCipher(masterKey, cipher)
            preferences.saveBiometricWrap(wrapped, iv)
        }
    }

    suspend fun disableBiometric() {
        preferences.clearBiometricWrap()
        VaultCryptoEngine.deleteBiometricKey()
    }

    suspend fun prepareBiometricDecryptCipher(): Result<Cipher> = withContext(Dispatchers.Default) {
        runCatching {
            val meta = preferences.getMetadata()
            require(meta.biometricEnabled && meta.biometricIvBase64.isNotBlank()) {
                "Biometric unlock is not configured."
            }
            VaultCryptoEngine.createBiometricDecryptCipher(meta.biometricIvBase64)
        }
    }

    suspend fun unlockWithBiometricCipher(cipher: Cipher): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val meta = preferences.getMetadata()
            require(meta.biometricEnabled && meta.wrappedMasterKeyByBiometric.isNotBlank()) {
                "Biometric key unavailable."
            }
            val masterKey = VaultCryptoEngine.unwrapMasterKeyWithBiometricCipher(
                meta.wrappedMasterKeyByBiometric,
                cipher
            )
            purgeLegacyDemoPassesInternal(masterKey)
            masterKeyFlow.value = masterKey
            _lockState.value = VaultLockState.Unlocked
        }
    }

    suspend fun changePassphrase(currentPassphrase: String, newPassphrase: String): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                require(newPassphrase.length >= 8) { "New passphrase must be at least 8 characters." }
                val meta = preferences.getMetadata()
                val oldSalt = Base64.decode(meta.kdfSaltBase64, Base64.NO_WRAP)
                val oldDerived = VaultCryptoEngine.deriveKeyFromPassphrase(currentPassphrase.toCharArray(), oldSalt)
                val masterKey = VaultCryptoEngine.unwrapKeyWithPassphraseKey(
                    meta.wrappedMasterKeyByPassphrase,
                    oldDerived
                )
                val newSalt = VaultCryptoEngine.generateSalt()
                val newSaltB64 = Base64.encodeToString(newSalt, Base64.NO_WRAP)
                val newDerived = VaultCryptoEngine.deriveKeyFromPassphrase(newPassphrase.toCharArray(), newSalt)
                val rewrapped = VaultCryptoEngine.wrapKeyWithPassphraseKey(masterKey, newDerived)
                preferences.saveVaultInitialization(newSaltB64, rewrapped)
            }
        }

    fun lockVault() {
        masterKeyFlow.value = null
        ActiveHceSession.disarm()
        _lockState.value = VaultLockState.Locked
    }

    suspend fun upsertPass(pass: WalletPass): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val key = masterKeyFlow.value ?: error("Vault is locked.")
            val normalized = pass.copy(updatedAt = System.currentTimeMillis())
            val json = passAdapter.toJson(normalized)
            val encrypted = VaultCryptoEngine.encryptString(json, key)
            dao.upsertPass(
                EncryptedPassEntity(
                    id = normalized.id,
                    category = normalized.category.name,
                    isPinned = normalized.isPinned,
                    isNfcEnabled = normalized.isNfcEnabled,
                    updatedAt = normalized.updatedAt,
                    encryptedPayload = encrypted
                )
            )
        }
    }

    suspend fun deletePass(passId: String) = withContext(Dispatchers.Default) {
        dao.deletePassById(passId)
        if (ActiveHceSession.armedPass.value?.id == passId) {
            ActiveHceSession.disarm()
        }
    }

    suspend fun incrementPassAtc(passId: String, newAtc: Int) = withContext(Dispatchers.Default) {
        val key = masterKeyFlow.value ?: return@withContext
        val entity = dao.getPassById(passId) ?: return@withContext
        val existing = runCatching {
            passAdapter.fromJson(VaultCryptoEngine.decryptString(entity.encryptedPayload, key))
        }.getOrNull() ?: return@withContext
        if (newAtc > existing.atc) {
            upsertPass(existing.copy(atc = newAtc))
        }
    }

    suspend fun logActivity(entry: TapLogEntry) = withContext(Dispatchers.Default) {
        val key = masterKeyFlow.value ?: return@withContext
        runCatching {
            val json = logAdapter.toJson(entry)
            val encrypted = VaultCryptoEngine.encryptString(json, key)
            dao.insertLog(
                EncryptedTapLogEntity(
                    id = entry.id,
                    timestamp = entry.timestamp,
                    direction = entry.direction.name,
                    encryptedPayload = encrypted
                )
            )
        }
    }

    suspend fun clearLogs() = withContext(Dispatchers.Default) {
        dao.deleteAllLogs()
    }

    suspend fun setHudTheme(preset: HudThemePreset) = preferences.setHudThemePreset(preset)
    suspend fun setAutoLockSeconds(seconds: Int) = preferences.setAutoLockSeconds(seconds)
    suspend fun setDefaultHcePassId(passId: String) = preferences.setDefaultHcePassId(passId)

    suspend fun exportPassJson(pass: WalletPass): String = withContext(Dispatchers.Default) {
        passAdapter.toJson(pass.copy(hceSecretHex = "")) // Strip private HCE key on plain pass export
    }

    suspend fun exportEncryptedVaultBackup(
        backupPassphrase: String,
        passes: List<WalletPass>,
        logs: List<TapLogEntry>
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            require(backupPassphrase.length >= 6) { "Backup passphrase must be at least 6 characters." }
            val salt = VaultCryptoEngine.generateSalt()
            val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            val key = VaultCryptoEngine.deriveKeyFromPassphrase(backupPassphrase.toCharArray(), salt)
            val payloadJson = backupPayloadAdapter.toJson(
                VaultBackupPayload(passes = passes, logs = logs)
            )
            val ciphertext = VaultCryptoEngine.encryptString(payloadJson, key)
            backupEnvelopeAdapter.toJson(
                EncryptedBackupEnvelope(saltBase64 = saltB64, ciphertext = ciphertext)
            )
        }
    }

    suspend fun importEncryptedVaultBackup(
        envelopeJson: String,
        backupPassphrase: String
    ): Result<Int> = withContext(Dispatchers.Default) {
        runCatching {
            val envelope = backupEnvelopeAdapter.fromJson(envelopeJson)
                ?: error("Invalid .kryptvault backup file.")
            val salt = Base64.decode(envelope.saltBase64, Base64.NO_WRAP)
            val key = VaultCryptoEngine.deriveKeyFromPassphrase(backupPassphrase.toCharArray(), salt)
            val decrypted = VaultCryptoEngine.decryptString(envelope.ciphertext, key)
            val payload = backupPayloadAdapter.fromJson(decrypted)
                ?: error("Corrupted backup contents.")
            payload.passes.forEach { pass -> upsertPass(pass).getOrThrow() }
            payload.logs.forEach { log -> logActivity(log) }
            payload.passes.size
        }
    }

    suspend fun wipeVault() = withContext(Dispatchers.Default) {
        ActiveHceSession.disarm()
        masterKeyFlow.value = null
        dao.deleteAllPasses()
        dao.deleteAllLogs()
        preferences.clearAll()
        VaultCryptoEngine.deleteBiometricKey()
        _lockState.value = VaultLockState.Uninitialized
    }

    private suspend fun purgeLegacyDemoPassesInternal(key: SecretKey) {
        val legacyDemoSignatures = setOf(
            "Primary Tap Bridge" to "SYSTEM TAP-TO-PAY",
            "kryptID Token Zero" to "OPEN HCE PROTOCOL",
            "Neo-Metro Grid Pass" to "SECTOR 7 TRANSIT",
            "SFO → NRT · Flight KR-2077" to "ORBITAL AIRWAYS",
            "Synthwave Summit VIP" to "GRID ARENA"
        )
        dao.getAllPassesOnce().forEach { entity ->
            val pass = runCatching {
                passAdapter.fromJson(VaultCryptoEngine.decryptString(entity.encryptedPayload, key))
            }.getOrNull() ?: return@forEach
            if ((pass.title to pass.issuer) in legacyDemoSignatures) {
                dao.deletePassById(entity.id)
            }
        }
    }

    private suspend fun logVaultInitializedInternal(key: SecretKey) {
        val firstLog = TapLogEntry(
            direction = TapLogDirection.HCE_EMULATED,
            passTitle = "Vault Initialized",
            summary = "AES-256-GCM local vault created with PBKDF2-HMAC-SHA256 master key.",
            statusWord = "90 00"
        )
        dao.insertLog(
            EncryptedTapLogEntity(
                id = firstLog.id,
                timestamp = firstLog.timestamp,
                direction = firstLog.direction.name,
                encryptedPayload = VaultCryptoEngine.encryptString(logAdapter.toJson(firstLog), key)
            )
        )
    }
}
