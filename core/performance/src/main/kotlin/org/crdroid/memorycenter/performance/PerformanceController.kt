package org.crdroid.memorycenter.performance

import android.os.PowerManager
import android.provider.DeviceConfig
import org.crdroid.memorycenter.compatibility.CompatibilityReport
import org.crdroid.memorycenter.diagnostics.DiagnosticLogger
import org.crdroid.memorycenter.monitor.MemoryPressureLevel
import org.crdroid.memorycenter.monitor.MemorySnapshot
import org.crdroid.memorycenter.system.LiveProtectionSignals
import org.crdroid.memorycenter.system.PlatformActionResult
import org.crdroid.memorycenter.system.PlatformControlBridge

/**
 * Manages adaptive 4 GB memory policies through existing Android 16 platform services
 * (`DeviceConfig` / `CachedAppOptimizer` / `ActivityManagerConstants`) with instant rollback.
 */
class PerformanceController(
    private val store: PerformanceStateStore,
    private val bridge: PlatformControlBridge,
    private val logger: DiagnosticLogger,
) {

    fun parametersFor(profile: PerformanceProfile, manual: TuningParameters): TuningParameters =
        when (profile) {
            PerformanceProfile.BALANCED -> TuningParameters(
                useFreezer = true,
                freezeDebounceMs = 300_000L,
                maxCachedProcesses = 32,
                useCompaction = true,
            )
            PerformanceProfile.PERFORMANCE -> TuningParameters(
                useFreezer = true,
                freezeDebounceMs = 180_000L,
                maxCachedProcesses = 24,
                useCompaction = true,
            )
            PerformanceProfile.GAMING -> TuningParameters(
                useFreezer = true,
                freezeDebounceMs = 60_000L,
                maxCachedProcesses = 16,
                // Avoid compaction CPU spikes during active frame pacing.
                useCompaction = false,
            )
            PerformanceProfile.BATTERY -> TuningParameters(
                useFreezer = true,
                freezeDebounceMs = 60_000L,
                maxCachedProcesses = 20,
                useCompaction = true,
            )
            PerformanceProfile.MANUAL -> manual.copy(
                freezeDebounceMs = manual.freezeDebounceMs.coerceIn(30_000L, 600_000L),
                maxCachedProcesses = manual.maxCachedProcesses.coerceIn(12, 48),
            )
        }

    fun evaluateAdvisory(
        snapshot: MemorySnapshot,
        signals: LiveProtectionSignals,
        isForegroundGame: Boolean,
    ): AdaptiveAdvisory {
        val zramHigh = snapshot.zram.enabled && snapshot.zram.zramUsagePercent >= 75f
        val thermalHot = signals.thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE

        val action = when {
            thermalHot -> "Thermal pressure detected: avoid aggressive compaction or background churn."
            isForegroundGame && snapshot.pressureLevel >= MemoryPressureLevel.HIGH ->
                "Game active under memory pressure: trim non-essential cached apps while keeping game untouched."
            snapshot.pressureLevel == MemoryPressureLevel.CRITICAL ->
                "Critical memory pressure: gentle cleanup and tighter freezer debounce recommended."
            zramHigh ->
                "zRAM utilization above 75%: deep-sleeping idle background apps will reduce swap thrashing."
            else ->
                "Memory headroom is healthy for 4 GB multitasking."
        }

        return AdaptiveAdvisory(
            pressureLevel = snapshot.pressureLevel,
            zramPressureHigh = zramHigh,
            thermalThrottled = thermalHot,
            foregroundGameActive = isForegroundGame,
            recommendedAction = action,
        )
    }

    suspend fun applyProfile(
        profile: PerformanceProfile,
        compatibility: CompatibilityReport,
        manualParams: TuningParameters? = null,
    ): PlatformActionResult<PerformancePolicyState> {
        if (!compatibility.isSupported) {
            return PlatformActionResult.Failed(compatibility.summary)
        }

        val current = store.load()
        val chosenManual = manualParams ?: current.manualParameters
        val params = parametersFor(profile, chosenManual)

        val writes = listOf(
            Triple(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT, "use_freezer", params.useFreezer.toString()),
            Triple(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER, "freeze_debounce_timeout", params.freezeDebounceMs.toString()),
            Triple(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER, "max_cached_processes", params.maxCachedProcesses.toString()),
            Triple(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER, "use_compaction", params.useCompaction.toString()),
        )

        val warnings = mutableListOf<String>()
        for ((ns, key, value) in writes) {
            when (val res = bridge.setDeviceConfig(ns, key, value, makeDefault = false)) {
                is PlatformActionResult.PermissionDenied -> {
                    val saved = current.copy(
                        profile = profile,
                        emergencyDisabled = false,
                        manualParameters = chosenManual,
                        lastAppliedSummary =
                            "Profile saved locally; WRITE_DEVICE_CONFIG not granted (${res.missingPermission}).",
                    )
                    store.save(saved)
                    return PlatformActionResult.PermissionDenied(res.missingPermission, res.detail)
                }
                is PlatformActionResult.Failed -> warnings.add("$key: ${res.reason}")
                is PlatformActionResult.Success -> Unit
            }
        }

        val summary = if (warnings.isEmpty()) {
            "Applied $profile (freezer=${params.useFreezer}, " +
                "debounce=${params.freezeDebounceMs / 1000}s, " +
                "maxCached=${params.maxCachedProcesses}, compact=${params.useCompaction})."
        } else {
            "Applied $profile with warnings: ${warnings.joinToString()}"
        }

        val nextState = current.copy(
            profile = profile,
            emergencyDisabled = false,
            manualParameters = chosenManual,
            lastAppliedSummary = summary,
        )
        store.save(nextState)
        logger.audit("PerformanceController", "applyProfile", summary)
        return PlatformActionResult.Success(nextState)
    }

    /** Reverts custom DeviceConfig overrides to ROM stock values and engages emergency kill-switch. */
    suspend fun emergencyDisableAndRestore(): PerformancePolicyState {
        val keys = listOf(
            DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT to "use_freezer",
            DeviceConfig.NAMESPACE_ACTIVITY_MANAGER to "freeze_debounce_timeout",
            DeviceConfig.NAMESPACE_ACTIVITY_MANAGER to "max_cached_processes",
            DeviceConfig.NAMESPACE_ACTIVITY_MANAGER to "use_compaction",
        )
        keys.forEach { (ns, key) ->
            bridge.setDeviceConfig(ns, key, null, makeDefault = false)
        }
        val next = store.load().copy(
            profile = PerformanceProfile.BALANCED,
            emergencyDisabled = true,
            lastAppliedSummary = "Emergency disable active: custom tuning cleared back to crDroid defaults.",
        )
        store.save(next)
        logger.warn("PerformanceController", "emergencyDisable", next.lastAppliedSummary)
        return next
    }
}
