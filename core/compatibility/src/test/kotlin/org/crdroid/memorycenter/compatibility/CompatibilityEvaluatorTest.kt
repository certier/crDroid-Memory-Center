package org.crdroid.memorycenter.compatibility

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CompatibilityEvaluatorTest {
    private fun validRedmi9tSnapshot() =
        DeviceBuildSnapshot(
            productDevice = "lime",
            vendorDevice = "lime",
            buildProduct = "chime",
            crdroidDevice = "chime",
            lineageDevice = "chime",
            buildFingerprint = "Redmi/lime_global/lime:12/RKQ1.211130.001/V14.0.5.0.SJQMIXM:user/release-keys",
            versionRelease = "16",
            sdkInt = 36,
            versionIncremental = "eng.jomadeto.20261206",
            securityPatch = "2026-11-01",
            crdroidBuildVersion = "12.14",
            crdroidVersion = "16.0",
            boardPlatform = "bengal",
            totalRamBytes = 3_900_000_000L,
            hardwareSku = "lime",
            )

    @Test
    fun `accepts genuine Redmi 9T lime on crDroid 12_14 Android 16`() {
        val report = CompatibilityEvaluator.evaluate(validRedmi9tSnapshot())
        assertThat(report.isSupported).isTrue()
        assertThat(report.blockingFailures).isEmpty()
    }

    @Test
    fun `accepts Redmi 9T NFC lemon variant on chime crDroid 12_14`() {
        val report =
            CompatibilityEvaluator.evaluate(
                validRedmi9tSnapshot().copy(productDevice = "lemon", vendorDevice = "lemon", hardwareSku = "lemon"),
            )
        assertThat(report.isSupported).isTrue()
    }

    @Test
    fun `rejects MIUI or HyperOS devices`() {
        val report =
            CompatibilityEvaluator.evaluate(
                validRedmi9tSnapshot().copy(miuiVersionName = "V14.0.5.0.SJQMIXM", crdroidBuildVersion = ""),
            )
        assertThat(report.isSupported).isFalse()
        assertThat(report.blockingFailures.map { it.id }).containsAtLeast("foreign_rom", "crdroid_12_14")
    }

    @Test
    fun `rejects Samsung One UI device`() {
        val report =
            CompatibilityEvaluator.evaluate(
                validRedmi9tSnapshot().copy(
                    productDevice = "a04s",
                    vendorDevice = "a04s",
                    buildProduct = "a04s",
                    crdroidDevice = "",
                    lineageDevice = "",
                    versionRelease = "14",
                    sdkInt = 34,
                    crdroidBuildVersion = "",
                    boardPlatform = "exynos850",
                    oneUiVersion = "60100",
                ),
            )
        assertThat(report.isSupported).isFalse()
        assertThat(report.blockingFailures).hasSize(6)
    }

    @Test
    fun `rejects older crDroid 12_13 or wrong Android SDK`() {
        val report =
            CompatibilityEvaluator.evaluate(
                validRedmi9tSnapshot().copy(crdroidBuildVersion = "12.13", sdkInt = 35, versionRelease = "15"),
            )
        assertThat(report.isSupported).isFalse()
        assertThat(report.blockingFailures.map { it.id }).containsExactly("android_16", "crdroid_12_14")
    }

    @Test
    fun `rejects non-Redmi-9T sibling or other device`() {
        val report =
            CompatibilityEvaluator.evaluate(
                validRedmi9tSnapshot().copy(productDevice = "citrus", vendorDevice = "citrus"),
            )
        assertThat(report.isSupported).isFalse()
        assertThat(report.blockingFailures.map { it.id }).containsExactly("device_codename")
    }
}
