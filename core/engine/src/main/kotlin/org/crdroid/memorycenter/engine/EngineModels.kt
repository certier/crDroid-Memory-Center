package org.crdroid.memorycenter.engine

import kotlinx.serialization.Serializable
import org.crdroid.memorycenter.monitor.MemoryPressureLevel

/** Cleanup aggressiveness preset. */
enum class CleanupMode {
    GENTLE,
    SMART,
    AGGRESSIVE,
}

/** Per-application outcome from a cleanup pass. */
@Serializable
data class AppCleanupOutcome(
    val packageName: String,
    val label: String,
    val priorPssKb: Long,
    val actionTaken: String,
    val stopped: Boolean,
    val note: String? = null,
)

/** Verifiable before-and-after report for a single Smart Cleaner execution. */
@Serializable
data class CleanupResult(
    val timestampEpochMs: Long,
    val mode: CleanupMode,
    val executed: Boolean,
    val blockedReason: String? = null,
    val beforeAvailableBytes: Long,
    val afterAvailableBytes: Long,
    val beforeUsedBytes: Long,
    val afterUsedBytes: Long,
    val beforePressure: MemoryPressureLevel,
    val afterPressure: MemoryPressureLevel,
    val targetedApps: List<AppCleanupOutcome>,
    val skippedAutoRestartApps: List<String>,
    val explanation: String,
) {
    /** Real measured change in kernel MemAvailable (may be 0 if memory wasn't freed or was shared). */
    val measuredAvailableGainBytes: Long
        get() = (afterAvailableBytes - beforeAvailableBytes).coerceAtLeast(0L)
}

/** Persisted Smart Cleaner exclusions, auto-clean policy, and bounded cleanup history. */
@Serializable
data class CleanerPreferences(
    val autoCleanOnHighPressure: Boolean = false,
    val autoCleanCooldownMinutes: Int = 60,
    val lastAutoCleanEpochMs: Long = 0L,
    val excludedPackages: Set<String> = emptySet(),
    val restartSuppressionCounts: Map<String, Int> = emptyMap(),
    val history: List<CleanupResult> = emptyList(),
)

interface CleanerStateStore {
    suspend fun load(): CleanerPreferences

    suspend fun save(prefs: CleanerPreferences)
}
