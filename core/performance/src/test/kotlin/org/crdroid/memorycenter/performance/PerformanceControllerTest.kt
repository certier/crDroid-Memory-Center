package org.crdroid.memorycenter.performance

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.crdroid.memorycenter.compatibility.CompatibilityEvaluator
import org.crdroid.memorycenter.compatibility.DeviceBuildSnapshot
import org.crdroid.memorycenter.diagnostics.DiagnosticLogger
import org.crdroid.memorycenter.system.InstalledPackagePlatformInfo
import org.crdroid.memorycenter.system.LiveProtectionSignals
import org.crdroid.memorycenter.system.PlatformActionResult
import org.crdroid.memorycenter.system.PlatformControlBridge
import org.crdroid.memorycenter.system.PrivilegeStatus
import org.junit.Test

class PerformanceControllerTest {

    private class InMemoryStore(var state: PerformancePolicyState = PerformancePolicyState()) : PerformanceStateStore {
        override suspend fun load() = state
        override suspend fun save(state: PerformancePolicyState) {
            this.state = state
        }
    }

    private val supported = CompatibilityEvaluator.evaluate(
        DeviceBuildSnapshot(
            productDevice = "lime",
            vendorDevice = "lime",
            buildProduct = "chime",
            crdroidDevice = "chime",
            lineageDevice = "chime",
            buildFingerprint = "fp",
            versionRelease = "16",
            sdkInt = 36,
            versionIncremental = "1",
            securityPatch = "2026-11-01",
            crdroidBuildVersion = "12.14",
            crdroidVersion = "16.0",
            boardPlatform = "bengal",
            totalRamBytes = 3_900_000_000L,
        ),
    )

    @Test
    fun `applies gaming profile and restores stock defaults on emergency disable`() = runTest {
        val deviceConfigWrites = mutableListOf<Triple<String, String, String?>>()
        val bridge = object : PlatformControlBridge {
            override fun auditPrivileges() = PrivilegeStatus(true, true, true, true, true, true, true, true, true, true)
            override fun readLiveProtectionSignals() = LiveProtectionSignals(null, null, emptySet(), emptySet(), emptySet(), emptySet(), null, false, 0)
            override fun queryInstalledPackages(lookbackDays: Int) = emptyList<InstalledPackagePlatformInfo>()
            override fun queryRecentlyResumedPackages(sinceEpochMs: Long) = emptySet<String>()
            override fun setStandbyBucket(packageName: String, bucket: Int) = PlatformActionResult.Success(Unit)
            override fun setBackgroundAppOpsRestricted(packageName: String, uid: Int, restricted: Boolean) = PlatformActionResult.Success(Unit)
            override fun setBackgroundNetworkRestricted(uid: Int, restricted: Boolean) = PlatformActionResult.Success(Unit)
            override fun killBackgroundProcesses(packageName: String) = PlatformActionResult.Success(Unit)
            override fun forceStopPackage(packageName: String) = PlatformActionResult.Success(Unit)
            override fun getDeviceConfig(namespace: String, key: String): String? = null
            override fun setDeviceConfig(namespace: String, key: String, value: String?, makeDefault: Boolean): PlatformActionResult<Unit> {
                deviceConfigWrites.add(Triple(namespace, key, value))
                return PlatformActionResult.Success(Unit)
            }
            override fun readSystemProperty(key: String, defaultValue: String) = defaultValue
            override fun readKernelVersion() = "4.19.325"
        }

        val controller = PerformanceController(InMemoryStore(), bridge, DiagnosticLogger())
        val applied = controller.applyProfile(PerformanceProfile.GAMING, supported)
        assertThat(applied).isInstanceOf(PlatformActionResult.Success::class.java)
        assertThat(deviceConfigWrites).contains(Triple("activity_manager", "max_cached_processes", "16"))
        assertThat(deviceConfigWrites).contains(Triple("activity_manager", "use_compaction", "false"))

        deviceConfigWrites.clear()
        val reset = controller.emergencyDisableAndRestore()
        assertThat(reset.emergencyDisabled).isTrue()
        assertThat(deviceConfigWrites).hasSize(4)
        assertThat(deviceConfigWrites.all { it.third == null }).isTrue()
    }
}
