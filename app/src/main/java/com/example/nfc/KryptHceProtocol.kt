package com.example.nfc

import com.example.data.model.WalletPass
import com.example.security.VaultCryptoEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.security.SecureRandom

data class LiveHceTapEvent(
    val passId: String,
    val passTitle: String,
    val tokenId: String,
    val atc: Int,
    val cryptogramHex: String,
    val aidHex: String,
    val statusWord: String,
    val apduTrace: List<String>,
    val timestamp: Long = System.currentTimeMillis()
)

data class LoopbackResult(
    val success: Boolean,
    val passTitle: String,
    val tokenId: String,
    val atc: Int,
    val cryptogramHex: String,
    val verifiedSignature: Boolean,
    val statusWord: String,
    val apduTrace: List<String>
)

object ActiveHceSession {
    private val _armedPass = MutableStateFlow<WalletPass?>(null)
    val armedPass: StateFlow<WalletPass?> = _armedPass.asStateFlow()

    private val _armedUntilMillis = MutableStateFlow(0L)
    val armedUntilMillis: StateFlow<Long> = _armedUntilMillis.asStateFlow()

    private val _tapEvents = MutableSharedFlow<LiveHceTapEvent>(extraBufferCapacity = 16)
    val tapEvents: SharedFlow<LiveHceTapEvent> = _tapEvents.asSharedFlow()

    fun armPass(pass: WalletPass, durationMillis: Long = 60_000L) {
        _armedPass.value = pass
        _armedUntilMillis.value = System.currentTimeMillis() + durationMillis
    }

    fun disarm() {
        _armedPass.value = null
        _armedUntilMillis.value = 0L
    }

    fun currentActivePassOrNull(): WalletPass? {
        val pass = _armedPass.value ?: return null
        val expiry = _armedUntilMillis.value
        if (expiry > 0L && System.currentTimeMillis() > expiry) {
            disarm()
            return null
        }
        return pass
    }

    fun updateArmedAtc(newAtc: Int) {
        val current = _armedPass.value ?: return
        _armedPass.value = current.copy(atc = newAtc)
    }

    fun emitTapEvent(event: LiveHceTapEvent) {
        _tapEvents.tryEmit(event)
    }
}

/**
 * Pure ISO 7816-4 APDU protocol engine shared by both the real Android [KryptHceService]
 * and the in-app Loopback / Terminal Verifier so every byte is real and verifiable.
 */
object KryptHceProtocol {
    const val AID_CONTACTLESS_TOKEN = "F04B5259505401"
    const val AID_TRANSIT_ACCESS = "F04B5259505402"
    const val AID_NDEF_TYPE4 = "D2760000850101"

    val SW_OK = byteArrayOf(0x90.toByte(), 0x00.toByte())
    val SW_SECURITY_NOT_SATISFIED = byteArrayOf(0x69.toByte(), 0x82.toByte())
    val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
    val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    val SW_WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())

    private var selectedAid: String? = null
    private var selectedNdefFile: Int = 0
    private val currentSessionTrace = mutableListOf<String>()

    // Standard NFC Forum Type 4 Capability Container (15 bytes)
    private val CC_FILE = byteArrayOf(
        0x00, 0x0F, // CCLEN = 15
        0x20,       // Mapping Version 2.0
        0x00, 0x3B, // MLe
        0x00, 0x34, // MLc
        0x04, 0x06, // NDEF File Control TLV
        0xE1.toByte(), 0x04, // NDEF File ID
        0x01, 0x00, // Max NDEF size = 256 bytes
        0x00,       // Read access granted without security
        0xFF.toByte() // Write access denied (read-only pass)
    )

    @Synchronized
    fun resetSession() {
        selectedAid = null
        selectedNdefFile = 0
        currentSessionTrace.clear()
    }

    @Synchronized
    fun processApdu(commandApdu: ByteArray): ByteArray {
        val cmdHex = VaultCryptoEngine.bytesToSpacedHex(commandApdu)
        currentSessionTrace.add(">> $cmdHex")

        if (commandApdu.size < 4) {
            return recordResponse(SW_WRONG_LENGTH)
        }

        val cla = commandApdu[0].toInt() and 0xFF
        val ins = commandApdu[1].toInt() and 0xFF
        val p1 = commandApdu[2].toInt() and 0xFF
        val p2 = commandApdu[3].toInt() and 0xFF

        // 1. SELECT AID (00 A4 04 00 <Lc> <AID>)
        if (cla == 0x00 && ins == 0xA4 && p1 == 0x04) {
            val lc = if (commandApdu.size > 4) commandApdu[4].toInt() and 0xFF else 0
            if (commandApdu.size < 5 + lc) return recordResponse(SW_WRONG_LENGTH)
            val aidBytes = commandApdu.copyOfRange(5, 5 + lc)
            val aidHex = VaultCryptoEngine.bytesToHex(aidBytes)

            val activePass = ActiveHceSession.currentActivePassOrNull()
                ?: return recordResponse(SW_SECURITY_NOT_SATISFIED)

            return when (aidHex) {
                AID_CONTACTLESS_TOKEN, AID_TRANSIT_ACCESS -> {
                    selectedAid = aidHex
                    val labelBytes = "kryptID-v1".toByteArray(Charsets.UTF_8)
                    val tokenBytes = activePass.virtualTokenId.ifBlank { activePass.id.take(12) }
                        .toByteArray(Charsets.UTF_8)
                    val fci = ByteArray(4 + labelBytes.size + 2 + tokenBytes.size + 2)
                    var idx = 0
                    fci[idx++] = 0x6F
                    fci[idx++] = (2 + labelBytes.size + 2 + tokenBytes.size).toByte()
                    fci[idx++] = 0x84.toByte()
                    fci[idx++] = labelBytes.size.toByte()
                    labelBytes.copyInto(fci, idx); idx += labelBytes.size
                    fci[idx++] = 0x5A
                    fci[idx++] = tokenBytes.size.toByte()
                    tokenBytes.copyInto(fci, idx); idx += tokenBytes.size
                    SW_OK.copyInto(fci, idx)
                    recordResponse(fci)
                }

                AID_NDEF_TYPE4 -> {
                    selectedAid = AID_NDEF_TYPE4
                    selectedNdefFile = 0
                    recordResponse(SW_OK)
                }

                else -> recordResponse(SW_FILE_NOT_FOUND)
            }
        }

        // 2. NFC Forum Type 4 Tag File Select (00 A4 00 0C 02 <FileId>)
        if (selectedAid == AID_NDEF_TYPE4 && cla == 0x00 && ins == 0xA4 && p1 == 0x00) {
            if (commandApdu.size >= 7) {
                val fid = ((commandApdu[5].toInt() and 0xFF) shl 8) or (commandApdu[6].toInt() and 0xFF)
                if (fid == 0xE103 || fid == 0xE104) {
                    selectedNdefFile = fid
                    return recordResponse(SW_OK)
                }
            }
            return recordResponse(SW_FILE_NOT_FOUND)
        }

        // 3. NFC Forum Type 4 Tag READ BINARY (00 B0 <offsetHi> <offsetLo> <Le>)
        if (selectedAid == AID_NDEF_TYPE4 && cla == 0x00 && ins == 0xB0) {
            val activePass = ActiveHceSession.currentActivePassOrNull()
                ?: return recordResponse(SW_SECURITY_NOT_SATISFIED)
            val offset = (p1 shl 8) or p2
            val le = if (commandApdu.size >= 5) commandApdu[4].toInt() and 0xFF else 0
            val fileBytes = when (selectedNdefFile) {
                0xE103 -> CC_FILE
                0xE104 -> buildNdefFile(
                    activePass.ndefPayload.ifBlank {
                        "kryptid://${activePass.category.name.lowercase()}/${activePass.virtualTokenId.ifBlank { activePass.title }}"
                    }
                )
                else -> return recordResponse(SW_FILE_NOT_FOUND)
            }
            if (offset > fileBytes.size) return recordResponse(SW_WRONG_LENGTH)
            val end = (offset + if (le == 0) fileBytes.size else le).coerceAtMost(fileBytes.size)
            val slice = fileBytes.copyOfRange(offset, end)
            return recordResponse(slice + SW_OK)
        }

        // 4. GET SINGLE-USE CRYPTOGRAM (80 CA 00 00 <Lc> <challenge>)
        if (cla == 0x80 && ins == 0xCA) {
            val activePass = ActiveHceSession.currentActivePassOrNull()
                ?: return recordResponse(SW_SECURITY_NOT_SATISFIED)

            val lc = if (commandApdu.size > 4) commandApdu[4].toInt() and 0xFF else 0
            val challenge = if (lc > 0 && commandApdu.size >= 5 + lc) {
                commandApdu.copyOfRange(5, 5 + lc)
            } else {
                ByteArray(8)
            }

            val nextAtc = activePass.atc + 1
            val tokenId = activePass.virtualTokenId.ifBlank { "KRP-${activePass.id.take(8).uppercase()}" }
            val cryptogram = VaultCryptoEngine.computeTapCryptogram(
                secretHex = activePass.hceSecretHex,
                tokenId = tokenId,
                atc = nextAtc,
                terminalChallenge = challenge
            )
            ActiveHceSession.updateArmedAtc(nextAtc)

            val tokenBytes = tokenId.toByteArray(Charsets.UTF_8)
            val atcBytes = ByteBuffer.allocate(4).putInt(nextAtc).array()
            val tlv = ByteArray(2 + tokenBytes.size + 2 + 4 + 2 + cryptogram.size + 2)
            var idx = 0
            tlv[idx++] = 0x81.toByte()
            tlv[idx++] = tokenBytes.size.toByte()
            tokenBytes.copyInto(tlv, idx); idx += tokenBytes.size
            tlv[idx++] = 0x82.toByte()
            tlv[idx++] = 4
            atcBytes.copyInto(tlv, idx); idx += 4
            tlv[idx++] = 0x83.toByte()
            tlv[idx++] = cryptogram.size.toByte()
            cryptogram.copyInto(tlv, idx); idx += cryptogram.size
            SW_OK.copyInto(tlv, idx)

            val response = recordResponse(tlv)
            ActiveHceSession.emitTapEvent(
                LiveHceTapEvent(
                    passId = activePass.id,
                    passTitle = activePass.title,
                    tokenId = tokenId,
                    atc = nextAtc,
                    cryptogramHex = VaultCryptoEngine.bytesToHex(cryptogram).chunked(4).joinToString(" "),
                    aidHex = selectedAid ?: activePass.hceAid,
                    statusWord = "90 00",
                    apduTrace = currentSessionTrace.toList()
                )
            )
            return response
        }

        return recordResponse(SW_INS_NOT_SUPPORTED)
    }

    private fun recordResponse(response: ByteArray): ByteArray {
        currentSessionTrace.add("<< ${VaultCryptoEngine.bytesToSpacedHex(response)}")
        return response
    }

    private fun buildNdefFile(text: String): ByteArray {
        // Minimal well-known NDEF Text Record ("en") prefixed with 2-byte NLEN
        val lang = "en".toByteArray(Charsets.US_ASCII)
        val payload = text.toByteArray(Charsets.UTF_8)
        val recordPayload = byteArrayOf(lang.size.toByte()) + lang + payload
        val recordHeader = byteArrayOf(
            0xD1.toByte(), // MB=1, ME=1, SR=1, TNF=Well-Known
            0x01,          // Type Length = 1 ("T")
            recordPayload.size.toByte(),
            0x54           // 'T'
        )
        val ndefMessage = recordHeader + recordPayload
        val nlen = byteArrayOf(
            ((ndefMessage.size shr 8) and 0xFF).toByte(),
            (ndefMessage.size and 0xFF).toByte()
        )
        return nlen + ndefMessage
    }

    fun buildSelectAidApdu(aidHex: String): ByteArray {
        val aid = VaultCryptoEngine.hexToBytes(aidHex)
        return byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid
    }

    fun buildGetCryptogramApdu(challenge: ByteArray): ByteArray {
        return byteArrayOf(0x80.toByte(), 0xCA.toByte(), 0x00, 0x00, challenge.size.toByte()) + challenge
    }

    fun parseCryptogramTlv(response: ByteArray): Triple<String, Int, ByteArray>? {
        if (response.size < 4) return null
        val sw1 = response[response.size - 2].toInt() and 0xFF
        val sw2 = response[response.size - 1].toInt() and 0xFF
        if (sw1 != 0x90 || sw2 != 0x00) return null

        val body = response.copyOfRange(0, response.size - 2)
        var i = 0
        var tokenId = ""
        var atc = 0
        var cryptogram = ByteArray(0)
        while (i + 1 < body.size) {
            val tag = body[i++].toInt() and 0xFF
            val len = body[i++].toInt() and 0xFF
            if (i + len > body.size) break
            val value = body.copyOfRange(i, i + len)
            i += len
            when (tag) {
                0x81 -> tokenId = String(value, Charsets.UTF_8)
                0x82 -> if (value.size == 4) atc = ByteBuffer.wrap(value).int
                0x83 -> cryptogram = value
            }
        }
        return if (tokenId.isNotEmpty() && cryptogram.isNotEmpty()) {
            Triple(tokenId, atc, cryptogram)
        } else null
    }

    /**
     * Executes an explicit local loopback APDU handshake through the exact same [processApdu]
     * state machine used by Android's [KryptHceService], allowing verification without a second phone.
     */
    fun runLocalLoopbackHandshake(pass: WalletPass): LoopbackResult {
        val wasArmed = ActiveHceSession.currentActivePassOrNull()
        resetSession()
        ActiveHceSession.armPass(pass, durationMillis = 15_000L)

        val trace = mutableListOf<String>()
        val aid = pass.hceAid.ifBlank { AID_CONTACTLESS_TOKEN }
        val selectCmd = buildSelectAidApdu(aid)
        trace.add("TERMINAL >> SELECT AID ($aid)")
        trace.add("   RAW   >> ${VaultCryptoEngine.bytesToSpacedHex(selectCmd)}")
        val selectResp = processApdu(selectCmd)
        trace.add("CARD     << ${VaultCryptoEngine.bytesToSpacedHex(selectResp)}")

        val challenge = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val getCryptoCmd = buildGetCryptogramApdu(challenge)
        trace.add("TERMINAL >> GET CRYPTOGRAM (CHALLENGE ${VaultCryptoEngine.bytesToHex(challenge)})")
        trace.add("   RAW   >> ${VaultCryptoEngine.bytesToSpacedHex(getCryptoCmd)}")
        val cryptoResp = processApdu(getCryptoCmd)
        trace.add("CARD     << ${VaultCryptoEngine.bytesToSpacedHex(cryptoResp)}")

        val parsed = parseCryptogramTlv(cryptoResp)
        val statusWord = if (cryptoResp.size >= 2) {
            VaultCryptoEngine.bytesToSpacedHex(cryptoResp.copyOfRange(cryptoResp.size - 2, cryptoResp.size))
        } else "6F 00"

        val verified = if (parsed != null) {
            val expected = VaultCryptoEngine.computeTapCryptogram(
                secretHex = pass.hceSecretHex,
                tokenId = parsed.first,
                atc = parsed.second,
                terminalChallenge = challenge
            )
            expected.contentEquals(parsed.third)
        } else false

        if (wasArmed == null) {
            ActiveHceSession.disarm()
        } else {
            ActiveHceSession.armPass(wasArmed, durationMillis = 60_000L)
        }

        return LoopbackResult(
            success = parsed != null && statusWord == "90 00",
            passTitle = pass.title,
            tokenId = parsed?.first ?: pass.virtualTokenId,
            atc = parsed?.second ?: pass.atc,
            cryptogramHex = parsed?.third?.let {
                VaultCryptoEngine.bytesToHex(it).chunked(4).joinToString(" ")
            } ?: "N/A",
            verifiedSignature = verified,
            statusWord = statusWord,
            apduTrace = trace
        )
    }
}
