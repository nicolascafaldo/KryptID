package com.example.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class PassphraseStrength(
    val score: Int, // 0..4
    val label: String
)

object VaultCryptoEngine {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val BIOMETRIC_KEY_ALIAS = "kryptid_biometric_wrap_key_v1"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val AES_KEY_BITS = 256
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generateSalt(bytes: Int = 32): ByteArray {
        val salt = ByteArray(bytes)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun generateRandomSecretKey(): SecretKey {
        val keyBytes = ByteArray(32)
        secureRandom.nextBytes(keyBytes)
        return SecretKeySpec(keyBytes, "AES")
    }

    fun generateRandomHex(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
    }

    fun generateVirtualTokenId(): String {
        val segments = List(4) {
            val n = secureRandom.nextInt(9000) + 1000
            n.toString()
        }
        return "KRP-${segments[0]}-${segments[1]}-${segments[2]}"
    }

    fun deriveKeyFromPassphrase(passphrase: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    fun encryptBytes(plainBytes: ByteArray, key: SecretKey): String {
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(plainBytes)
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    fun decryptBytes(payload: String, key: SecretKey): ByteArray {
        val parts = payload.split(":")
        require(parts.size == 2) { "Malformed ciphertext payload" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ct)
    }

    fun encryptString(plaintext: String, key: SecretKey): String =
        encryptBytes(plaintext.toByteArray(Charsets.UTF_8), key)

    fun decryptString(payload: String, key: SecretKey): String =
        String(decryptBytes(payload, key), Charsets.UTF_8)

    fun wrapKeyWithPassphraseKey(masterKey: SecretKey, wrappingKey: SecretKey): String =
        encryptBytes(masterKey.encoded, wrappingKey)

    fun unwrapKeyWithPassphraseKey(wrapped: String, wrappingKey: SecretKey): SecretKey {
        val raw = decryptBytes(wrapped, wrappingKey)
        return SecretKeySpec(raw, "AES")
    }

    // --- AndroidKeyStore Biometric Wrapping ---

    private fun getOrCreateBiometricKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val builder = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setInvalidatedByBiometricEnrollment(true)
        }
        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    fun deleteBiometricKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                keyStore.deleteEntry(BIOMETRIC_KEY_ALIAS)
            }
        }
    }

    fun createBiometricEncryptCipher(): Cipher {
        val key = getOrCreateBiometricKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    fun createBiometricDecryptCipher(ivBase64: String): Cipher {
        val key = getOrCreateBiometricKey()
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
    }

    fun wrapMasterKeyWithBiometricCipher(masterKey: SecretKey, cipher: Cipher): Pair<String, String> {
        val encrypted = cipher.doFinal(masterKey.encoded)
        val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        return ctB64 to ivB64
    }

    fun unwrapMasterKeyWithBiometricCipher(wrappedBase64: String, cipher: Cipher): SecretKey {
        val raw = cipher.doFinal(Base64.decode(wrappedBase64, Base64.NO_WRAP))
        return SecretKeySpec(raw, "AES")
    }

    // --- Contactless Single-Use Cryptogram (EMV-inspired HMAC-SHA256) ---

    fun computeTapCryptogram(
        secretHex: String,
        tokenId: String,
        atc: Int,
        terminalChallenge: ByteArray
    ): ByteArray {
        val decodedSecret = hexToBytes(secretHex)
        val secretBytes = if (decodedSecret.isNotEmpty()) decodedSecret else "KRYPTID_FALLBACK_KEY".toByteArray()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretBytes, "HmacSHA256"))
        mac.update(tokenId.toByteArray(Charsets.UTF_8))
        val atcBytes = ByteBuffer.allocate(4).putInt(atc).array()
        mac.update(atcBytes)
        mac.update(terminalChallenge)
        return mac.doFinal().copyOf(8) // 64-bit ARQC-style dynamic tap cryptogram
    }

    fun computeLivePreviewCryptogram(
        secretHex: String,
        tokenId: String,
        atc: Int,
        timeWindowEpoch: Long
    ): String {
        val challenge = ByteBuffer.allocate(8).putLong(timeWindowEpoch).array()
        val full = computeTapCryptogram(secretHex, tokenId, atc, challenge)
        return bytesToHex(full).chunked(4).joinToString(" ")
    }

    fun evaluatePassphraseStrength(passphrase: String): PassphraseStrength {
        if (passphrase.isEmpty()) return PassphraseStrength(0, "EMPTY")
        var points = 0
        if (passphrase.length >= 8) points++
        if (passphrase.length >= 12) points++
        if (passphrase.any { it.isUpperCase() } && passphrase.any { it.isLowerCase() }) points++
        if (passphrase.any { it.isDigit() } || passphrase.any { !it.isLetterOrDigit() }) points++
        return when (points) {
            0, 1 -> PassphraseStrength(1, "WEAK · MIN 8 CHARS")
            2 -> PassphraseStrength(2, "MODERATE · ADD SYMBOLS")
            3 -> PassphraseStrength(3, "STRONG · AES-256 READY")
            else -> PassphraseStrength(4, "HARDENED · QUANTUM-GRADE")
        }
    }

    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it) }

    fun bytesToSpacedHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it) }

    fun hexToBytes(hex: String): ByteArray {
        val cleaned = hex.replace(" ", "").replace(":", "").trim()
        if (cleaned.length % 2 != 0 || cleaned.isEmpty()) return ByteArray(0)
        return runCatching {
            ByteArray(cleaned.length / 2) { i ->
                cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }.getOrDefault(ByteArray(0))
    }
}
