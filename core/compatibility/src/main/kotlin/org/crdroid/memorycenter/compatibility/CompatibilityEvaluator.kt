package org.crdroid.memorycenter.compatibility

/** Snapshot of device and ROM properties inspected before enabling policy management. */
data class DeviceBuildSnapshot(
    val productDevice: String,
    val vendorDevice: String,
    val buildProduct: String,
    val crdroidDevice: String,
    val lineageDevice: String,
    val buildFingerprint: String,
    val versionRelease: String,
    val sdkInt: Int,
    val versionIncremental: String,
    val securityPatch: String,
    val crdroidBuildVersion: String,
    val crdroidVersion: String,
    val boardPlatform: String,
    val totalRamBytes: Long,
    val miuiVersionName: String = "",
    val oneUiVersion: String = "",
    val hardwareSku: String = "",
)

/** Individual verification check in the compatibility gate. */
data class CompatibilityCheck(
    val id: String,
    val label: String,
    val expected: String,
    val actual: String,
    val passed: Boolean,
    val blocking: Boolean = true,
)

/** Final gate result deciding whether management policies are permitted to run. */
data class CompatibilityReport(
    val isSupported: Boolean,
    val summary: String,
    val snapshot: DeviceBuildSnapshot,
    val checks: List<CompatibilityCheck>,
) {
    val blockingFailures: List<CompatibilityCheck>
        get() = checks.filter { !it.passed && it.blocking }
}

/**
 * Enforces strict compatibility with Xiaomi Redmi 9T (chime/lime) running crDroid 12.14 (Android 16).
 *
 * Per device tree `libinit_variant.cpp` on `chime`, `ro.product.device` and `ro.product.vendor.device`
 * are overridden at boot to `lime` (Redmi 9T) or `lemon` (Redmi 9T NFC), while the ROM target
 * (`ro.crdroid.device` / `ro.lineage.device` / `ro.build.product`) remains `chime`.
 */
object CompatibilityEvaluator {
    const val REQUIRED_SDK = 36
    const val REQUIRED_RELEASE = "16"
    const val REQUIRED_CRDROID_BUILD = "12.14"
    const val REQUIRED_CRDROID_ANDROID = "16.0"
    const val REQUIRED_ROM_TARGET = "chime"
    const val REQUIRED_PLATFORM = "bengal"

    private val ALLOWED_REDMI_9T_DEVICES = setOf("chime", "lime", "lemon")
    private const val MAX_4GB_MEM_BYTES = 4_831_838_208L // 4.5 GiB ceiling for 4 GB LPDDR4X

    fun evaluate(snapshot: DeviceBuildSnapshot): CompatibilityReport {
        val checks =
            buildList {
                add(evaluateForeignRomCheck(snapshot))
                add(evaluateAndroidVersionCheck(snapshot))
                add(evaluateCrdroidVersionCheck(snapshot))
                add(evaluateRomTargetCheck(snapshot))
                add(evaluateDeviceCodenameCheck(snapshot))
                add(evaluatePlatformCheck(snapshot))
                add(evaluateRamTierCheck(snapshot))
            }

        val failures = checks.filter { !it.passed && it.blocking }
        val isSupported = failures.isEmpty()
        val summary =
            if (isSupported) {
                "Verified Redmi 9T (${snapshot.productDevice.ifBlank { REQUIRED_ROM_TARGET }}) " +
                    "on crDroid ${snapshot.crdroidBuildVersion} (Android ${snapshot.versionRelease})."
            } else {
                "Unsupported environment: ${failures.joinToString("; ") { "${it.label}=${it.actual}" }}. " +
                    "All active memory policies are disabled."
            }

        return CompatibilityReport(
            isSupported = isSupported,
            summary = summary,
            snapshot = snapshot,
            checks = checks,
        )
    }

    private fun evaluateForeignRomCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val detected =
            buildList {
                if (snapshot.miuiVersionName.isNotBlank()) add("MIUI/HyperOS(${snapshot.miuiVersionName})")
                if (snapshot.oneUiVersion.isNotBlank()) add("OneUI(${snapshot.oneUiVersion})")
            }
        return CompatibilityCheck(
            id = "foreign_rom",
            label = "Non-OEM / Stock ROM Check",
            expected = "No MIUI, HyperOS, or One UI properties",
            actual = if (detected.isEmpty()) "Clean AOSP/crDroid environment" else detected.joinToString(),
            passed = detected.isEmpty(),
        )
    }

    private fun evaluateAndroidVersionCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val releaseOk =
            snapshot.versionRelease == REQUIRED_RELEASE ||
                snapshot.versionRelease.startsWith("$REQUIRED_RELEASE.")
        val sdkOk = snapshot.sdkInt == REQUIRED_SDK
        return CompatibilityCheck(
            id = "android_16",
            label = "Android Version",
            expected = "Android $REQUIRED_RELEASE (SDK $REQUIRED_SDK)",
            actual = "Android ${snapshot.versionRelease.ifBlank { "?" }} (SDK ${snapshot.sdkInt})",
            passed = releaseOk && sdkOk,
        )
    }

    private fun evaluateCrdroidVersionCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val buildVer = snapshot.crdroidBuildVersion.trim()
        val buildOk = buildVer == REQUIRED_CRDROID_BUILD || buildVer.startsWith("$REQUIRED_CRDROID_BUILD.")
        val androidVer = snapshot.crdroidVersion.trim()
        val versionOk = androidVer.isEmpty() || androidVer == REQUIRED_CRDROID_ANDROID
        return CompatibilityCheck(
            id = "crdroid_12_14",
            label = "crDroid Version",
            expected = "crDroid $REQUIRED_CRDROID_BUILD ($REQUIRED_CRDROID_ANDROID)",
            actual = "crDroid ${buildVer.ifBlank { "missing" }} (${androidVer.ifBlank { "unset" }})",
            passed = buildOk && versionOk,
        )
    }

    private fun evaluateRomTargetCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val target =
            listOf(snapshot.crdroidDevice, snapshot.lineageDevice, snapshot.buildProduct)
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        val passed = target.equals(REQUIRED_ROM_TARGET, ignoreCase = true)
        return CompatibilityCheck(
            id = "rom_target",
            label = "crDroid Build Target",
            expected = REQUIRED_ROM_TARGET,
            actual = target.ifBlank { "unknown" },
            passed = passed,
        )
    }

    private fun evaluateDeviceCodenameCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val product = snapshot.productDevice.lowercase()
        val vendor = snapshot.vendorDevice.lowercase()
        val productOk = product in ALLOWED_REDMI_9T_DEVICES
        val vendorOk = vendor.isBlank() || vendor in ALLOWED_REDMI_9T_DEVICES
        return CompatibilityCheck(
            id = "device_codename",
            label = "Redmi 9T Device Codename",
            expected = "lime, lemon, or chime",
            actual = "product=${product.ifBlank { "?" }}, vendor=${vendor.ifBlank { "?" }}",
            passed = productOk && vendorOk,
        )
    }

    private fun evaluatePlatformCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val platform = snapshot.boardPlatform.lowercase()
        val passed = platform == REQUIRED_PLATFORM
        return CompatibilityCheck(
            id = "soc_platform",
            label = "SoC Platform (SM6115)",
            expected = REQUIRED_PLATFORM,
            actual = platform.ifBlank { "unknown" },
            passed = passed,
        )
    }

    private fun evaluateRamTierCheck(snapshot: DeviceBuildSnapshot): CompatibilityCheck {
        val gib = snapshot.totalRamBytes / (1024.0 * 1024.0 * 1024.0)
        val in4GbRange = snapshot.totalRamBytes in 1L..MAX_4GB_MEM_BYTES
        return CompatibilityCheck(
            id = "ram_4gb",
            label = "4 GB Physical RAM Profile",
            expected = "<= 4.5 GiB (4 GB LPDDR4X)",
            actual = String.format(java.util.Locale.US, "%.2f GiB", gib),
            passed = in4GbRange,
            // Warn on 6 GB variants without crashing UI; tuning adjusts dynamically.
            blocking = false,
        )
    }
}
