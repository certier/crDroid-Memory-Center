package org.crdroid.memorycenter.engine

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.crdroid.memorycenter.apps.AppSafetyTier
import org.crdroid.memorycenter.apps.ManagedAppEntry
import org.crdroid.memorycenter.apps.SleepState
import org.crdroid.memorycenter.compatibility.CompatibilityEvaluator
import org.crdroid.memorycenter.compatibility.DeviceBuildSnapshot
import org.crdroid.memorycenter.diagnostics.DiagnosticLogger
import org.crdroid.memorycenter.monitor.MemInfo
import org.crdroid.memorycenter.monitor.MemorySnapshot
import org.crdroid.memorycenter.monitor.MemorySnapshotSource
import org.crdroid.memorycenter.monitor.ProcessImportanceBucket
import org.crdroid.memorycenter.monitor.ProcessMemoryEntry
import org.crdroid.memorycenter.monitor.PsiMemoryStats
import org.crdroid.memorycenter.monitor.ZramStats
import org.crdroid.memorycenter.system.InstalledPackagePlatformInfo
import org.crdroid.memorycenter.system.LiveProtectionSignals
import org.crdroid.memorycenter.system.PlatformActionResult
import org.crdroid.memorycenter.system.PlatformControlBridge
import org.crdroid.memorycenter.system.PrivilegeStatus
import org.junit.Test

class SmartCleanerEngineTest {
    private class InMemoryStore(
        var prefs: CleanerPreferences = CleanerPreferences(),
    ) : CleanerStateStore {
        override suspend fun load() = prefs

        override suspend fun save(prefs: CleanerPreferences) {
            this.prefs = prefs
        }
    }

    private fun makeSnapshot(
        availMb: Long,
        runningBg: List<String>,
    ): MemorySnapshot {
        val availBytes = availMb * 1024L * 1024L
        val totalBytes = 3800L * 1024L * 1024L
        return MemorySnapshot(
            timestampEpochMs = 1_000L,
            memInfo =
                MemInfo(
                    totalBytes,
                    100L,
                    availBytes,
                    20L,
                    400L,
                    10L,
                    200L,
                    100L,
                    100L,
                    20L,
                    30L,
                    40L,
                    1200L,
                    200L,
                    200L,
                    0L,
                    0L,
                ),
            psi = PsiMemoryStats.EMPTY,
            zram = ZramStats.DISABLED,
            cpuLoadAvg1m = 0.5f,
            cpuLoadAvg5m = 0.4f,
            cpuLoadAvg15m = 0.3f,
            freezerEnabled = true,
            processes =
                runningBg.mapIndexed { index, packageName ->
                    ProcessMemoryEntry(
                        pid = 1000 + index,
                        uid = 10200 + index,
                        processName = packageName,
                        packageNames = listOf(packageName),
                        importanceBucket = ProcessImportanceBucket.BACKGROUND,
                        isFrozen = false,
                        totalPssKb = 80_000L,
                        nativePssKb = 20_000L,
                        dalvikPssKb = 40_000L,
                        otherPssKb = 50_000L,
                    )
                },
        )
    }

    private val supported =
        CompatibilityEvaluator.evaluate(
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

    private fun appEntry(
        packageName: String,
        label: String,
        ramPssKb: Long,
        safetyTier: AppSafetyTier = AppSafetyTier.USER_ELIGIBLE,
        protectionReason: String? = null,
        isSystemApp: Boolean = false,
        isPersistent: Boolean = false,
        sleepState: SleepState = SleepState.NORMAL,
        importanceBucket: ProcessImportanceBucket = ProcessImportanceBucket.BACKGROUND,
    ): ManagedAppEntry {
        return ManagedAppEntry(
            packageName = packageName,
            uid = 10200,
            label = label,
            isSystemApp = isSystemApp,
            isPersistent = isPersistent,
            isGame = false,
            ramPssKb = ramPssKb,
            importanceBucket = importanceBucket,
            isRunning = true,
            isBackgroundRunning = true,
            lastUsedEpochMs = 0L,
            standbyBucket = 10,
            appOpsRestricted = false,
            networkRestricted = false,
            sleepState = sleepState,
            safetyTier = safetyTier,
            protectionReason = protectionReason,
            excludedFromCleaner = false,
        )
    }

    @Test
    fun `measures real delta, preserves protected apps, and suppresses auto-restarting apps`() =
        runTest {
            var callCount = 0
            val source =
                object : MemorySnapshotSource {
                    override suspend fun captureSnapshot(includeProcesses: Boolean): MemorySnapshot {
                        callCount++
                        return if (callCount == 1) {
                            makeSnapshot(700, listOf("com.example.heavy", "com.example.sticky"))
                        } else {
                            // Only com.example.heavy actually stayed stopped; sticky restarted immediately!
                            makeSnapshot(840, listOf("com.example.sticky"))
                        }
                    }
                }

            val killed = mutableListOf<String>()
            val bridge =
                object : PlatformControlBridge {
                    override fun auditPrivileges() =
                        PrivilegeStatus(
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                            true,
                        )

                    override fun readLiveProtectionSignals() =
                        LiveProtectionSignals(
                            null,
                            null,
                            emptySet(),
                            emptySet(),
                            emptySet(),
                            emptySet(),
                            null,
                            false,
                            0,
                        )

                    override fun queryInstalledPackages(lookbackDays: Int) = emptyList<InstalledPackagePlatformInfo>()

                    override fun queryRecentlyResumedPackages(sinceEpochMs: Long) = emptySet<String>()

                    override fun setStandbyBucket(
                        packageName: String,
                        bucket: Int,
                    ) = PlatformActionResult.Success(Unit)

                    override fun setBackgroundAppOpsRestricted(
                        packageName: String,
                        uid: Int,
                        restricted: Boolean,
                    ) = PlatformActionResult.Success(Unit)

                    override fun setBackgroundNetworkRestricted(
                        uid: Int,
                        restricted: Boolean,
                    ) = PlatformActionResult.Success(Unit)

                    override fun killBackgroundProcesses(packageName: String): PlatformActionResult<Unit> {
                        killed.add(packageName)
                        return PlatformActionResult.Success(Unit)
                    }

                    override fun forceStopPackage(packageName: String) = PlatformActionResult.Success(Unit)

                    override fun getDeviceConfig(
                        namespace: String,
                        key: String,
                    ): String? = null

                    override fun setDeviceConfig(
                        namespace: String,
                        key: String,
                        value: String?,
                        makeDefault: Boolean,
                    ) = PlatformActionResult.Success(Unit)

                    override fun readSystemProperty(
                        key: String,
                        defaultValue: String,
                    ) = defaultValue

                    override fun readKernelVersion() = "4.19.325"
                }

            val store =
                InMemoryStore(
                    CleanerPreferences(
                        restartSuppressionCounts = mapOf("com.example.sticky" to 2),
                    ),
                )
            val engine = SmartCleanerEngine(source, bridge, store, DiagnosticLogger(), settleDelayMs = 0L)

            val inventory =
                listOf(
                    appEntry(
                            packageName = "com.example.heavy",
                            label = "Heavy",
                            ramPssKb = 90_000,
                    ),
                    appEntry(
                        packageName = "com.example.sticky",
                        label = "Sticky",
                        ramPssKb = 70_000,
                    ),
                    appEntry(
                        packageName = "com.android.systemui",
                        label = "SystemUI",
                        ramPssKb = 150_000,
                        safetyTier = AppSafetyTier.PROTECTED_CRITICAL,
                        protectionReason = "Critical system process",
                        isSystemApp = true,
                        isPersistent = true,
                        sleepState = SleepState.NEVER_SLEEPING,
                        importanceBucket = ProcessImportanceBucket.SYSTEM_PERSISTENT,
                    ),
                )

            val result = engine.cleanMemory(inventory, supported, CleanupMode.SMART)

            assertThat(result.executed).isTrue()
            assertThat(killed).containsExactly("com.example.heavy")
            assertThat(result.skippedAutoRestartApps).containsExactly("com.example.sticky")
            assertThat(result.measuredAvailableGainBytes).isEqualTo(140L * 1024L * 1024L)
            assertThat(store.prefs.history).hasSize(1)
        }
}
