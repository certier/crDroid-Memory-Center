package org.crdroid.memorycenter.apps

import com.google.common.truth.Truth.assertThat
import org.crdroid.memorycenter.system.InstalledPackagePlatformInfo
import org.crdroid.memorycenter.system.LiveProtectionSignals
import org.junit.Test

class AppSafetyClassifierTest {
    private fun samplePkg(
        pkg: String,
        isSystem: Boolean = false,
        persistent: Boolean = false,
    ) = InstalledPackagePlatformInfo(
        packageName = pkg,
        uid = 10200,
        label = pkg,
        isSystemApp = isSystem,
        isUpdatedSystemApp = false,
        isPersistent = persistent,
        category = -1,
        lastTimeUsedEpochMs = 0L,
        totalForegroundTimeMs = 0L,
        standbyBucket = 10,
        backgroundRestrictedByAppOps = false,
        backgroundNetworkRestricted = false,
    )

    private val signals =
        LiveProtectionSignals(
            foregroundPackage = "com.example.game",
            defaultLauncherPackage = "com.android.launcher3",
            activeInputMethodPackages = setOf("com.google.android.inputmethod.latin"),
            activeAccessibilityPackages = setOf("com.example.talkback"),
            activeVpnPackages = setOf("org.wireguard.android"),
            activeMediaPackages = setOf("com.spotify.music"),
            defaultDialerPackage = "com.android.dialer",
            isCallActive = false,
            thermalStatus = 0,
        )

    @Test
    fun `protects critical components, foreground game, IME, VPN, and active media`() {
        val critical =
            listOf(
                "com.android.systemui" to true,
                "com.example.game" to false,
                "com.android.launcher3" to true,
                "com.google.android.inputmethod.latin" to false,
                "com.example.talkback" to false,
                "org.wireguard.android" to false,
                "com.spotify.music" to false,
                "org.crdroid.memorycenter" to true,
            )
        critical.forEach { (pkg, sys) ->
            val (tier, reason) =
                AppSafetyClassifier.classify(
                    samplePkg(pkg, isSystem = sys),
                    signals,
                )
            assertThat(tier).isEqualTo(AppSafetyTier.PROTECTED_CRITICAL)
            assertThat(reason).isNotNull()
        }
    }

    @Test
    fun `marks GMS as essential service and regular user apps as eligible`() {
        val (gmsTier, _) =
            AppSafetyClassifier.classify(
                samplePkg("com.google.android.gms", isSystem = true),
                signals,
            )
        assertThat(gmsTier).isEqualTo(AppSafetyTier.ESSENTIAL_SERVICE)

        val (userTier, reason) =
            AppSafetyClassifier.classify(
                samplePkg("com.instagram.android"),
                signals,
            )
        assertThat(userTier).isEqualTo(AppSafetyTier.USER_ELIGIBLE)
        assertThat(reason).isNull()
    }
}
