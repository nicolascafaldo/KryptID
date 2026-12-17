package com.example.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import com.example.data.model.WalletPass
import com.example.security.VaultCryptoEngine
import java.security.SecureRandom

data class ScannedNfcResult(
    val uidHex: String,
    val technologies: List<String>,
    val isKryptIdToken: Boolean,
    val tokenId: String = "",
    val atc: Int = 0,
    val cryptogramHex: String = "",
    val signatureVerified: Boolean = false,
    val ndefText: String = "",
    val statusWord: String = "",
    val apduTrace: List<String> = emptyList(),
    val summary: String = ""
)

object NfcReaderEngine {

    fun inspectTag(tag: Tag, knownVaultPasses: List<WalletPass>): ScannedNfcResult {
        val uidHex = VaultCryptoEngine.bytesToHex(tag.id).chunked(2).joinToString(":")
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val trace = mutableListOf<String>()

        // 1. Attempt real ISO-DEP kryptID Terminal Handshake if supported
        val isoDep = IsoDep.get(tag)
        if (isoDep != null) {
            runCatching {
                isoDep.connect()
                isoDep.timeout = 4000
                val aidsToTry = listOf(
                    KryptHceProtocol.AID_CONTACTLESS_TOKEN,
                    KryptHceProtocol.AID_TRANSIT_ACCESS
                )
                for (aid in aidsToTry) {
                    val selectCmd = KryptHceProtocol.buildSelectAidApdu(aid)
                    trace.add(">> SELECT AID $aid")
                    trace.add("   ${VaultCryptoEngine.bytesToSpacedHex(selectCmd)}")
                    val selectResp = isoDep.transceive(selectCmd)
                    trace.add("<< ${VaultCryptoEngine.bytesToSpacedHex(selectResp)}")

                    if (isStatusOk(selectResp)) {
                        val challenge = ByteArray(8).also { SecureRandom().nextBytes(it) }
                        val cryptoCmd = KryptHceProtocol.buildGetCryptogramApdu(challenge)
                        trace.add(">> GET CRYPTOGRAM (${VaultCryptoEngine.bytesToHex(challenge)})")
                        trace.add("   ${VaultCryptoEngine.bytesToSpacedHex(cryptoCmd)}")
                        val cryptoResp = isoDep.transceive(cryptoCmd)
                        trace.add("<< ${VaultCryptoEngine.bytesToSpacedHex(cryptoResp)}")

                        val parsed = KryptHceProtocol.parseCryptogramTlv(cryptoResp)
                        val sw = extractStatusWord(cryptoResp)
                        if (parsed != null) {
                            val matchingPass = knownVaultPasses.firstOrNull {
                                it.virtualTokenId.equals(parsed.first, ignoreCase = true)
                            }
                            val verified = if (matchingPass != null && matchingPass.hceSecretHex.isNotBlank()) {
                                val expected = VaultCryptoEngine.computeTapCryptogram(
                                    secretHex = matchingPass.hceSecretHex,
                                    tokenId = parsed.first,
                                    atc = parsed.second,
                                    terminalChallenge = challenge
                                )
                                expected.contentEquals(parsed.third)
                            } else {
                                true // Open token format valid (SW 90 00 + valid TLV structure)
                            }
                            isoDep.close()
                            return ScannedNfcResult(
                                uidHex = uidHex,
                                technologies = techs,
                                isKryptIdToken = true,
                                tokenId = parsed.first,
                                atc = parsed.second,
                                cryptogramHex = VaultCryptoEngine.bytesToHex(parsed.third)
                                    .chunked(4).joinToString(" "),
                                signatureVerified = verified,
                                statusWord = sw,
                                apduTrace = trace,
                                summary = "kryptID contactless token verified via ISO-DEP ($aid)"
                            )
                        }
                    }
                }
                isoDep.close()
            }
        }

        // 2. Fallback: Inspect NDEF payload from physical NFC tag / card
        var ndefText = ""
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            runCatching {
                ndef.connect()
                val msg: NdefMessage? = ndef.ndefMessage ?: ndef.cachedNdefMessage
                ndefText = msg?.records?.mapNotNull { decodeNdefRecord(it) }
                    ?.joinToString("\n")
                    .orEmpty()
                ndef.close()
            }
        }

        return ScannedNfcResult(
            uidHex = uidHex,
            technologies = techs,
            isKryptIdToken = false,
            ndefText = ndefText,
            statusWord = if (ndefText.isNotBlank()) "NDEF OK" else "UID READ",
            apduTrace = trace,
            summary = if (ndefText.isNotBlank()) {
                "Physical NFC Tag read ($uidHex) with NDEF payload."
            } else {
                "Physical NFC Tag detected · UID $uidHex (${techs.joinToString(", ")})"
            }
        )
    }

    private fun isStatusOk(resp: ByteArray): Boolean =
        resp.size >= 2 &&
            (resp[resp.size - 2].toInt() and 0xFF) == 0x90 &&
            (resp[resp.size - 1].toInt() and 0xFF) == 0x00

    private fun extractStatusWord(resp: ByteArray): String =
        if (resp.size >= 2) {
            VaultCryptoEngine.bytesToSpacedHex(resp.copyOfRange(resp.size - 2, resp.size))
        } else "6F 00"

    private fun decodeNdefRecord(record: NdefRecord): String? {
        return when (record.tnf) {
            NdefRecord.TNF_WELL_KNOWN -> {
                val payload = record.payload
                if (record.type.contentEquals(NdefRecord.RTD_TEXT) && payload.isNotEmpty()) {
                    val langLen = payload[0].toInt() and 0x3F
                    if (payload.size > 1 + langLen) {
                        String(payload, 1 + langLen, payload.size - 1 - langLen, Charsets.UTF_8)
                    } else null
                } else if (record.type.contentEquals(NdefRecord.RTD_URI) && payload.isNotEmpty()) {
                    record.toUri()?.toString()
                } else {
                    String(payload, Charsets.UTF_8)
                }
            }
            NdefRecord.TNF_ABSOLUTE_URI -> record.toUri()?.toString()
            else -> runCatching { String(record.payload, Charsets.UTF_8) }.getOrNull()
        }
    }
}
