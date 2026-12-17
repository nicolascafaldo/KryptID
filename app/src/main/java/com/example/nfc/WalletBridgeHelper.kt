package com.example.nfc

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.provider.Settings
import com.example.data.model.ShortcutTarget

data class SystemWalletStatus(
    val hasNfcHardware: Boolean,
    val isNfcEnabled: Boolean,
    val hasHceFeature: Boolean,
    val hasGoogleWallet: Boolean,
    val hasSamsungWallet: Boolean
)

object WalletBridgeHelper {
    const val PKG_GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
    const val PKG_SAMSUNG_WALLET = "com.samsung.android.spay"

    fun inspectStatus(context: Context): SystemWalletStatus {
        val adapter = NfcAdapter.getDefaultAdapter(context)
        val pm = context.packageManager
        val hasHce = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        return SystemWalletStatus(
            hasNfcHardware = adapter != null,
            isNfcEnabled = adapter?.isEnabled == true,
            hasHceFeature = hasHce,
            hasGoogleWallet = isPackageInstalled(pm, PKG_GOOGLE_WALLET),
            hasSamsungWallet = isPackageInstalled(pm, PKG_SAMSUNG_WALLET)
        )
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return runCatching {
            pm.getLaunchIntentForPackage(packageName) != null
        }.getOrDefault(false)
    }

    fun launchSystemWallet(context: Context, target: ShortcutTarget): String {
        val pm = context.packageManager
        val primaryPkg = when (target) {
            ShortcutTarget.GOOGLE_WALLET -> PKG_GOOGLE_WALLET
            ShortcutTarget.SAMSUNG_WALLET -> PKG_SAMSUNG_WALLET
            ShortcutTarget.NFC_SETTINGS, ShortcutTarget.NONE -> null
        }

        if (primaryPkg != null) {
            val launchIntent = pm.getLaunchIntentForPackage(primaryPkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return "Launched ${target.displayName}"
            }
        }

        // Graceful fallback to Android's Contactless Payment Settings, then general NFC settings
        val paymentIntent = Intent(Settings.ACTION_NFC_PAYMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val startedPayment = runCatching {
            context.startActivity(paymentIntent)
            true
        }.getOrDefault(false)
        if (startedPayment) {
            return "Opened Android Contactless Payment Settings"
        }

        val nfcSettingsIntent = Intent(Settings.ACTION_NFC_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(nfcSettingsIntent) }
        return "Opened Android NFC Settings"
    }

    fun openNfcSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NFC_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
