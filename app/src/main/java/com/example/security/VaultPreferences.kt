package com.example.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.HudThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "kryptid_vault_meta")

data class VaultMetadata(
    val isInitialized: Boolean = false,
    val kdfSaltBase64: String = "",
    val wrappedMasterKeyByPassphrase: String = "",
    val biometricEnabled: Boolean = false,
    val wrappedMasterKeyByBiometric: String = "",
    val biometricIvBase64: String = "",
    val autoLockSeconds: Int = 120,
    val hudThemePreset: HudThemePreset = HudThemePreset.MARATHON_TACTICAL,
    val defaultHcePassId: String = ""
)

class VaultPreferences(private val context: Context) {

    private object Keys {
        val IS_INITIALIZED = booleanPreferencesKey("is_initialized")
        val KDF_SALT = stringPreferencesKey("kdf_salt_b64")
        val WRAPPED_KEY_PASS = stringPreferencesKey("wrapped_master_key_pass")
        val BIO_ENABLED = booleanPreferencesKey("biometric_enabled")
        val WRAPPED_KEY_BIO = stringPreferencesKey("wrapped_master_key_bio")
        val BIO_IV = stringPreferencesKey("biometric_iv_b64")
        val AUTO_LOCK_SEC = intPreferencesKey("auto_lock_seconds")
        val HUD_THEME = stringPreferencesKey("hud_theme_preset")
        val DEFAULT_HCE_ID = stringPreferencesKey("default_hce_pass_id")
    }

    val metadataFlow: Flow<VaultMetadata> = context.vaultDataStore.data.map { prefs ->
        val presetName = prefs[Keys.HUD_THEME] ?: HudThemePreset.MARATHON_TACTICAL.name
        val preset = runCatching { HudThemePreset.valueOf(presetName) }
            .getOrDefault(HudThemePreset.MARATHON_TACTICAL)
        VaultMetadata(
            isInitialized = prefs[Keys.IS_INITIALIZED] ?: false,
            kdfSaltBase64 = prefs[Keys.KDF_SALT] ?: "",
            wrappedMasterKeyByPassphrase = prefs[Keys.WRAPPED_KEY_PASS] ?: "",
            biometricEnabled = prefs[Keys.BIO_ENABLED] ?: false,
            wrappedMasterKeyByBiometric = prefs[Keys.WRAPPED_KEY_BIO] ?: "",
            biometricIvBase64 = prefs[Keys.BIO_IV] ?: "",
            autoLockSeconds = prefs[Keys.AUTO_LOCK_SEC] ?: 120,
            hudThemePreset = preset,
            defaultHcePassId = prefs[Keys.DEFAULT_HCE_ID] ?: ""
        )
    }

    suspend fun getMetadata(): VaultMetadata = metadataFlow.first()

    suspend fun saveVaultInitialization(saltBase64: String, wrappedMasterKey: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.IS_INITIALIZED] = true
            prefs[Keys.KDF_SALT] = saltBase64
            prefs[Keys.WRAPPED_KEY_PASS] = wrappedMasterKey
        }
    }

    suspend fun saveBiometricWrap(wrappedBase64: String, ivBase64: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.BIO_ENABLED] = true
            prefs[Keys.WRAPPED_KEY_BIO] = wrappedBase64
            prefs[Keys.BIO_IV] = ivBase64
        }
    }

    suspend fun clearBiometricWrap() {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.BIO_ENABLED] = false
            prefs.remove(Keys.WRAPPED_KEY_BIO)
            prefs.remove(Keys.BIO_IV)
        }
    }

    suspend fun setHudThemePreset(preset: HudThemePreset) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.HUD_THEME] = preset.name
        }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_SEC] = seconds
        }
    }

    suspend fun setDefaultHcePassId(passId: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_HCE_ID] = passId
        }
    }

    suspend fun clearAll() {
        context.vaultDataStore.edit { it.clear() }
    }
}
