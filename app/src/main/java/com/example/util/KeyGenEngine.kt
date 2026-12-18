package com.example.util

import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.CardLanguage
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.WalletPass
import com.example.security.VaultCryptoEngine
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Payload modes supported by the Chip / Tag / Coin generator.
 * Cryptographic hashing is completely optional — users can also save plain passwords/PINs,
 * raw QR codes/URLs, real-world phrases/notes, or physical item serials/tags verbatim.
 */
enum class KeyAssetMode(
    val displayName: String,
    val shortLabel: String,
    val badgeTag: String
) {
    PASSWORD("Password / PIN", "Password", "PASSWORD"),
    QR_CODE("QR Code / Link", "QR Code", "QR CODE"),
    PHRASE("Phrase / Note", "Phrase", "PHRASE"),
    REAL_ITEM("Real-World Item", "Item Tag", "ITEM TAG"),
    CRYPTO_KEY("Crypto Key / Hash", "Crypto Key", "CRYPTO")
}

enum class KeyHashAlgorithm(val displayName: String, val shortCode: String) {
    SHA_256("SHA-256 Digest", "SHA256"),
    SHA_512("SHA-512 Digest", "SHA512"),
    SHA_384("SHA-384 Digest", "SHA384"),
    HMAC_SHA256("HMAC-SHA256 Keyed", "HMAC256"),
    PBKDF2_SHA256("PBKDF2 Stretched", "PBKDF2"),
    RAW_HEX("Raw Key / Hex", "RAW")
}

data class GeneratedKeyDigest(
    val algorithm: KeyHashAlgorithm,
    val fullHashHex: String,
    val shortFingerprint: String
)

/**
 * 100% Offline Token & Key Generation Engine.
 * Packages passwords, QR codes, phrases, real-world item IDs, OR optional cryptographic keys/hashes
 * into compact 3D hardware assets (Chip, Tag, or Coin) with 100 dedicated styles and 10 form factors per type.
 */
object KeyGenEngine {

    private val secureRandom = SecureRandom()
    private const val PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#\$%&*"

    fun generateRandomSecret(byteLength: Int = 24): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
    }

    fun generateReadablePassword(length: Int = 16): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(PASSWORD_ALPHABET[secureRandom.nextInt(PASSWORD_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun computeDigest(
        rawKeyInput: String,
        saltOrContext: String,
        algorithm: KeyHashAlgorithm
    ): GeneratedKeyDigest {
        val normalized = rawKeyInput.trim().ifBlank { generateRandomSecret(16) }
        val saltBytes = saltOrContext.trim().ifBlank { "kryptID-offline-keygen-v1" }.toByteArray(Charsets.UTF_8)

        val fullHex = when (algorithm) {
            KeyHashAlgorithm.SHA_256 -> digestHex("SHA-256", normalized.toByteArray(Charsets.UTF_8))
            KeyHashAlgorithm.SHA_384 -> digestHex("SHA-384", normalized.toByteArray(Charsets.UTF_8))
            KeyHashAlgorithm.SHA_512 -> digestHex("SHA-512", normalized.toByteArray(Charsets.UTF_8))
            KeyHashAlgorithm.HMAC_SHA256 -> {
                val mac = Mac.getInstance("HmacSHA256")
                mac.init(SecretKeySpec(saltBytes, "HmacSHA256"))
                mac.doFinal(normalized.toByteArray(Charsets.UTF_8)).toHexString()
            }
            KeyHashAlgorithm.PBKDF2_SHA256 -> {
                val spec = PBEKeySpec(normalized.toCharArray(), saltBytes, 24_000, 256)
                val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                val out = skf.generateSecret(spec).encoded
                spec.clearPassword()
                out.toHexString()
            }
            KeyHashAlgorithm.RAW_HEX -> {
                val cleanHex = normalized.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.uppercase()
                if (cleanHex.length >= 8) cleanHex
                else normalized.toByteArray(Charsets.UTF_8).toHexString()
            }
        }

        val fingerprint = fullHex.take(16).chunked(4).joinToString(" ")
        return GeneratedKeyDigest(
            algorithm = algorithm,
            fullHashHex = fullHex,
            shortFingerprint = fingerprint
        )
    }

    fun buildTokenAssetPass(
        mode: KeyAssetMode,
        title: String,
        labelOrIssuer: String,
        primaryValue: String,
        secondaryDetail: String = "",
        algorithm: KeyHashAlgorithm = KeyHashAlgorithm.SHA_256,
        assetType: AssetType,
        formFactorIndex: Int,
        styleId: Int,
        language: CardLanguage,
        presetSymbolId: String,
        customFrontText: String,
        customBackText: String,
        enableQr: Boolean,
        enableNfc: Boolean
    ): WalletPass {
        if (mode == KeyAssetMode.CRYPTO_KEY) {
            return buildKeyAssetPass(
                title = title,
                issuer = labelOrIssuer,
                rawKeyInput = primaryValue,
                saltOrContext = secondaryDetail,
                algorithm = algorithm,
                assetType = assetType,
                formFactorIndex = formFactorIndex,
                styleId = styleId,
                language = language,
                presetSymbolId = presetSymbolId,
                customFrontText = customFrontText,
                customBackText = customBackText,
                enableQr = enableQr,
                enableNfc = enableNfc
            )
        }

        val safeType = if (assetType == AssetType.CARD) AssetType.CHIP else assetType
        val style = AssetDesignCatalog.styleFor(safeType, styleId)
        val form = AssetDesignCatalog.formFactorFor(safeType, formFactorIndex)

        val cleanValue = primaryValue.trim()
        val cleanLabel = labelOrIssuer.trim()
        val cleanDetail = secondaryDetail.trim()

        val defaultTitle = when (mode) {
            KeyAssetMode.PASSWORD -> "SAVED PASSWORD"
            KeyAssetMode.QR_CODE -> "QR TOKEN"
            KeyAssetMode.PHRASE -> "SAVED PHRASE"
            KeyAssetMode.REAL_ITEM -> "ITEM TAG"
            KeyAssetMode.CRYPTO_KEY -> "VAULT KEY"
        }
        val effectiveTitle = title.trim().ifBlank { defaultTitle }
        val effectiveIssuer = cleanLabel.ifBlank { mode.badgeTag }

        val shouldAttachQr = (mode == KeyAssetMode.QR_CODE || enableQr) && cleanValue.isNotBlank()
        val fieldsMap = LinkedHashMap<String, String>().apply {
            put("MODE", mode.displayName)
            when (mode) {
                KeyAssetMode.PASSWORD -> {
                    if (cleanLabel.isNotBlank()) put("ACCOUNT", cleanLabel)
                    if (cleanValue.isNotBlank()) put("PASSWORD", cleanValue)
                    if (cleanDetail.isNotBlank()) put("HINT", cleanDetail)
                }
                KeyAssetMode.QR_CODE -> {
                    if (cleanValue.isNotBlank()) put("QR PAYLOAD", cleanValue)
                    if (cleanDetail.isNotBlank()) put("NOTE", cleanDetail)
                }
                KeyAssetMode.PHRASE -> {
                    if (cleanValue.isNotBlank()) put("PHRASE", cleanValue)
                    if (cleanDetail.isNotBlank()) put("CONTEXT", cleanDetail)
                }
                KeyAssetMode.REAL_ITEM -> {
                    if (cleanValue.isNotBlank()) put("ID / SERIAL", cleanValue)
                    if (cleanLabel.isNotBlank()) put("OWNER / PLACE", cleanLabel)
                    if (cleanDetail.isNotBlank()) put("DETAIL", cleanDetail)
                }
                KeyAssetMode.CRYPTO_KEY -> Unit
            }
            put("FORM", "${safeType.displayName} · ${form.name}")
        }

        val subtitleText = when {
            cleanLabel.isNotBlank() -> cleanLabel
            cleanDetail.isNotBlank() -> cleanDetail
            cleanValue.isNotBlank() -> cleanValue.take(28)
            else -> mode.displayName
        }

        val backBody = listOf(cleanValue, cleanDetail)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")

        return WalletPass(
            title = effectiveTitle,
            issuer = effectiveIssuer,
            subtitle = subtitleText,
            category = when {
                enableNfc -> PassCategory.CONTACTLESS_TOKEN
                mode == KeyAssetMode.REAL_ITEM -> PassCategory.TRANSIT_ACCESS
                else -> PassCategory.PERSONAL_INFO
            },
            assetType = safeType,
            formFactorIndex = form.index,
            styleId = style.id,
            patternMotif = style.motif,
            fontStyle = style.fontStyle,
            language = language,
            presetSymbolId = presetSymbolId,
            customFrontText = customFrontText.trim(),
            customBackText = customBackText.trim(),
            keyAlgorithm = mode.badgeTag,
            keyHashHex = "",
            hasChip = false,
            hasMagstripe = false,
            isNfcEnabled = enableNfc,
            virtualTokenId = cleanValue.ifBlank { effectiveTitle },
            hceSecretHex = if (enableNfc) VaultCryptoEngine.generateRandomHex(32) else "",
            barcodeType = if (shouldAttachQr) BarcodeType.QR_CODE else BarcodeType.NONE,
            barcodeValue = if (shouldAttachQr) cleanValue else "",
            backBarcodeType = BarcodeType.NONE,
            backBarcodeValue = "",
            fields = fieldsMap,
            notes = cleanValue,
            backNotes = backBody,
            primaryHex = style.primaryHex,
            secondaryHex = style.secondaryHex,
            accentHex = style.accentHex,
            skinStyle = HoloSkinStyle.CIRCUIT_PRISM,
            colorLayout = style.colorLayout
        )
    }

    fun buildKeyAssetPass(
        title: String,
        issuer: String,
        rawKeyInput: String,
        saltOrContext: String,
        algorithm: KeyHashAlgorithm,
        assetType: AssetType,
        formFactorIndex: Int,
        styleId: Int,
        language: CardLanguage,
        presetSymbolId: String,
        customFrontText: String,
        customBackText: String,
        enableQr: Boolean,
        enableNfc: Boolean
    ): WalletPass {
        val safeType = if (assetType == AssetType.CARD) AssetType.CHIP else assetType
        val style = AssetDesignCatalog.styleFor(safeType, styleId)
        val form = AssetDesignCatalog.formFactorFor(safeType, formFactorIndex)
        val digest = computeDigest(rawKeyInput, saltOrContext, algorithm)

        val effectiveTitle = title.trim().ifBlank { "${safeType.shortLabel} ${digest.fullHashHex.take(6)}" }
        val effectiveIssuer = issuer.trim().ifBlank { "${algorithm.shortCode} · ${form.name}" }

        return WalletPass(
            title = effectiveTitle,
            issuer = effectiveIssuer,
            subtitle = "${algorithm.shortCode} · ${digest.fullHashHex.take(12)}",
            category = if (enableNfc) PassCategory.CONTACTLESS_TOKEN else PassCategory.TRANSIT_ACCESS,
            assetType = safeType,
            formFactorIndex = form.index,
            styleId = style.id,
            patternMotif = style.motif,
            fontStyle = style.fontStyle,
            language = language,
            presetSymbolId = presetSymbolId,
            customFrontText = customFrontText.trim(),
            customBackText = customBackText.trim(),
            keyAlgorithm = algorithm.shortCode,
            keyHashHex = digest.fullHashHex,
            hasChip = false,
            hasMagstripe = false,
            isNfcEnabled = enableNfc,
            virtualTokenId = digest.shortFingerprint,
            hceSecretHex = if (enableNfc) VaultCryptoEngine.generateRandomHex(32) else "",
            barcodeType = if (enableQr) BarcodeType.QR_CODE else BarcodeType.NONE,
            barcodeValue = if (enableQr) "${algorithm.shortCode.lowercase()}:${digest.fullHashHex}" else "",
            backBarcodeType = BarcodeType.NONE,
            backBarcodeValue = "",
            fields = linkedMapOf(
                "ALGO" to algorithm.displayName,
                "HASH" to digest.fullHashHex.take(32),
                "FORM" to "${safeType.displayName} · ${form.name}"
            ),
            notes = "Full Digest: ${digest.fullHashHex}",
            backNotes = digest.fullHashHex.chunked(24).take(3).joinToString(" "),
            primaryHex = style.primaryHex,
            secondaryHex = style.secondaryHex,
            accentHex = style.accentHex,
            skinStyle = HoloSkinStyle.CIRCUIT_PRISM,
            colorLayout = style.colorLayout
        )
    }

    private fun digestHex(algo: String, input: ByteArray): String =
        MessageDigest.getInstance(algo).digest(input).toHexString()

    private fun ByteArray.toHexString(): String = joinToString("") { "%02X".format(it) }
}
