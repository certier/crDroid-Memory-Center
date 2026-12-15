package org.crdroid.memorycenter.apps

import org.crdroid.memorycenter.system.InstalledPackagePlatformInfo
import org.crdroid.memorycenter.system.LiveProtectionSignals

/**
 * Classifies applications into safety tiers so critical platform components,
 * active media/calls/navigation, IMEs, accessibility, launchers, and VPNs are never disrupted.
 */
object AppSafetyClassifier {
    private val CRITICAL_SYSTEM_PACKAGES =
        setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.providers.telephony",
            "com.android.providers.settings",
            "com.android.providers.contacts",
            "com.android.providers.media",
            "com.android.providers.downloads",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.se",
            "com.android.networkstack",
            "com.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.android.deskclock",
            "com.google.android.deskclock",
            "org.crdroid.memorycenter",
        )

    private val ESSENTIAL_GMS_AND_SYSTEM =
        setOf(
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.qualcomm.qti.telephonyservice",
            "org.lineageos.settings",
        )

    private val CRITICAL_PREFIXES =
        listOf(
            "com.android.internal.",
            "com.qualcomm.qti.ims",
            "com.qti.service.",
        )

    fun classify(
        pkg: InstalledPackagePlatformInfo,
        signals: LiveProtectionSignals,
    ): Pair<AppSafetyTier, String?> {
        val name = pkg.packageName
        if (name == signals.foregroundPackage) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Foreground active"
        }
        if (name == signals.defaultLauncherPackage) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Default launcher"
        }
        if (name == signals.defaultDialerPackage ||
            (signals.isCallActive && name.contains("dialer"))
        ) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Active/default telephony"
        }
        if (name in signals.activeInputMethodPackages) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Active input method"
        }
        if (name in signals.activeAccessibilityPackages) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Active accessibility service"
        }
        if (name in signals.activeVpnPackages) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Active VPN service"
        }
        if (name in signals.activeMediaPackages) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Active media playback"
        }
        if (name in CRITICAL_SYSTEM_PACKAGES ||
            CRITICAL_PREFIXES.any { name.startsWith(it) } ||
            pkg.isPersistent
        ) {
            return AppSafetyTier.PROTECTED_CRITICAL to "Critical system process"
        }
        if (name in ESSENTIAL_GMS_AND_SYSTEM) {
            return AppSafetyTier.ESSENTIAL_SERVICE to "Essential platform service (GMS/Play)"
        }
        if (pkg.isSystemApp) {
            return AppSafetyTier.SYSTEM_DISCOVERABLE to null
        }
        return AppSafetyTier.USER_ELIGIBLE to null
    }
}
