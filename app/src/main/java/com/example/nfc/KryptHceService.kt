package com.example.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/**
 * Genuine Android Host Card Emulation (HCE) Service registered under category="other".
 * Responds to real ISO-DEP contactless readers and phone-to-phone kryptID terminals
 * without overriding Google Wallet or Samsung Wallet as the default payment service.
 */
class KryptHceService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        if (commandApdu == null || commandApdu.isEmpty()) {
            return KryptHceProtocol.SW_WRONG_LENGTH
        }
        return KryptHceProtocol.processApdu(commandApdu)
    }

    override fun onDeactivated(reason: Int) {
        KryptHceProtocol.resetSession()
    }
}
