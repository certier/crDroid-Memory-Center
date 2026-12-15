package org.crdroid.memorycenter.engine

import android.app.usage.UsageStatsManager
import kotlinx.coroutines.delay
import org.crdroid.memorycenter.apps.AppSafetyTier
import org.crdroid.memorycenter.apps.ManagedAppEntry
import org.crdroid.memorycenter.apps.SleepState
import org.crdroid.memorycenter.compatibility.CompatibilityReport
import org.crdroid.memorycenter.diagnostics.DiagnosticLogger
import org.crdroid.memorycenter.monitor.MemoryPressureLevel
import org.crdroid.memorycenter.monitor.MemorySnapshotSource
import org.crdroid.memorycenter.system.PlatformActionResult
import org.crdroid.memorycenter.system.PlatformControlBridge

/**
 * Genuine Smart RAM Cleaner.
 *
 * - Never clears useful filesystem page caches (`drop_caches`).
 * - Never interrupts foreground activities, games, calls, media, IMEs, accessibility, VPN, or SystemUI.
 * - Tracks apps that immediately respawn and suppresses repeated futile kills.
 * - Reports strictly measured before-and-after MemAvailable deltas rather than fabricated estimates.
 */
class SmartCleanerEngine(
    private val snapshotSource: MemorySnapshotSource,
    private val bridge: PlatformControlBridge,
    private val stateStore: CleanerStateStore,
    private val logger: DiagnosticLogger,
    private val settleDelayMs: Long = 450L,
) {
    suspend fun cleanMemory(
        inventory: List<ManagedAppEntry>,
        compatibility: CompatibilityReport,
        mode: CleanupMode = CleanupMode.SMART,
        userApprovedPackages: Set<String>? = null,
    ): CleanupResult {
        val now = System.currentTimeMillis()
        val before = snapshotSource.captureSnapshot(includeProcesses = true)

        if (!compatibility.isSupported) {
            return CleanupResult(
                timestampEpochMs = now,
                mode = mode,
                executed = false,
                blockedReason = compatibility.summary,
                beforeAvailableBytes = before.memInfo.memAvailableBytes,
                afterAvailableBytes = before.memInfo.memAvailableBytes,
                beforeUsedBytes = before.memInfo.usedBytes,
                afterUsedBytes = before.memInfo.usedBytes,
                beforePressure = before.pressureLevel,
                afterPressure = before.pressureLevel,
                targetedApps = emptyList(),
                skippedAutoRestartApps = emptyList(),
                explanation = "Cleanup refused: ${compatibility.summary}",
            )
        }

        val prefs = stateStore.load()
        val skippedRespawn = mutableListOf<String>()

        val candidates =
            inventory.filter { app ->
                if (!app.isBackgroundRunning) return@filter false
                if (userApprovedPackages != null && app.packageName !in userApprovedPackages) return@filter false
                if (!app.canAutoClean) return@filter false
                if (app.packageName in prefs.excludedPackages) return@filter false

                val respawnStrikes = prefs.restartSuppressionCounts[app.packageName] ?: 0
                if (respawnStrikes >= MAX_RESPAWN_STRIKES && mode != CleanupMode.AGGRESSIVE) {
                    skippedRespawn.add(app.packageName)
                    return@filter false
                }
                true
            }

        val outcomes = mutableListOf<AppCleanupOutcome>()
        candidates.forEach { app ->
            val outcome = executeAppReclaim(app, mode)
            outcomes.add(outcome)
        }

        if (outcomes.isNotEmpty() && settleDelayMs > 0L) {
            delay(settleDelayMs)
        }

        val after = snapshotSource.captureSnapshot(includeProcesses = true)
        val stillRunningBg =
            after.processes
                .filter { it.importanceBucket.name != "FOREGROUND" }
                .flatMap { it.packageNames }
                .toSet()

        val updatedStrikes = prefs.restartSuppressionCounts.toMutableMap()
        outcomes.filter { it.stopped }.forEach { item ->
            if (item.packageName in stillRunningBg) {
                updatedStrikes[item.packageName] = (updatedStrikes[item.packageName] ?: 0) + 1
            } else {
                updatedStrikes.remove(item.packageName)
            }
        }

        val gainBytes =
            (after.memInfo.memAvailableBytes - before.memInfo.memAvailableBytes).coerceAtLeast(0L)
        val explanation =
            buildExplanation(
                beforeAvail = before.memInfo.memAvailableBytes,
                afterAvail = after.memInfo.memAvailableBytes,
                gainBytes = gainBytes,
                outcomes = outcomes,
                skippedRespawn = skippedRespawn,
                pressure = before.pressureLevel,
            )

        val result =
            CleanupResult(
                timestampEpochMs = now,
                mode = mode,
                executed = true,
                beforeAvailableBytes = before.memInfo.memAvailableBytes,
                afterAvailableBytes = after.memInfo.memAvailableBytes,
                beforeUsedBytes = before.memInfo.usedBytes,
                afterUsedBytes = after.memInfo.usedBytes,
                beforePressure = before.pressureLevel,
                afterPressure = after.pressureLevel,
                targetedApps = outcomes,
                skippedAutoRestartApps = skippedRespawn,
                explanation = explanation,
            )

        val nextHistory = (listOf(result) + prefs.history).take(MAX_HISTORY_ENTRIES)
        stateStore.save(
            prefs.copy(
                restartSuppressionCounts = updatedStrikes,
                history = nextHistory,
            ),
        )

        logger.audit(
            component = "MemoryEngine",
            action = "cleanMemory",
            message = "Mode=$mode targets=${outcomes.size} gained=${gainBytes / 1024}KB",
            metadata =
                mapOf(
                    "pressureBefore" to before.pressureLevel.name,
                    "pressureAfter" to after.pressureLevel.name,
                ),
        )

        return result
    }

    suspend fun maybeAutoCleanOnPressure(
        inventory: List<ManagedAppEntry>,
        compatibility: CompatibilityReport,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): CleanupResult? {
        if (!compatibility.isSupported) return null
        val prefs = stateStore.load()
        if (!prefs.autoCleanOnHighPressure) return null
        val cooldownMs = prefs.autoCleanCooldownMinutes * 60_000L
        if (nowEpochMs - prefs.lastAutoCleanEpochMs < cooldownMs) return null

        val snap = snapshotSource.captureSnapshot(includeProcesses = false)
        if (snap.pressureLevel != MemoryPressureLevel.HIGH &&
            snap.pressureLevel != MemoryPressureLevel.CRITICAL
        ) {
            return null
        }

        val result = cleanMemory(inventory, compatibility, mode = CleanupMode.GENTLE)
        val latest = stateStore.load()
        stateStore.save(latest.copy(lastAutoCleanEpochMs = nowEpochMs))
        return result
    }

    private fun executeAppReclaim(
        app: ManagedAppEntry,
        mode: CleanupMode,
    ): AppCleanupOutcome {
        return when (mode) {
            CleanupMode.GENTLE -> {
                val res =
                    bridge.setStandbyBucket(
                        app.packageName,
                        UsageStatsManager.STANDBY_BUCKET_RARE,
                    )
                val bgKill = bridge.killBackgroundProcesses(app.packageName)
                val ok = bgKill is PlatformActionResult.Success || res is PlatformActionResult.Success
                AppCleanupOutcome(
                    packageName = app.packageName,
                    label = app.label,
                    priorPssKb = app.ramPssKb,
                    actionTaken = "Standby=RARE + killBackgroundProcesses",
                    stopped = ok,
                    note = (bgKill as? PlatformActionResult.PermissionDenied)?.missingPermission,
                )
            }

            CleanupMode.SMART -> {
                if (app.sleepState == SleepState.DEEP_SLEEPING) {
                    bridge.setStandbyBucket(
                        app.packageName,
                        UsageStatsManager.STANDBY_BUCKET_RESTRICTED,
                    )
                }
                val bgKill = bridge.killBackgroundProcesses(app.packageName)
                AppCleanupOutcome(
                    packageName = app.packageName,
                    label = app.label,
                    priorPssKb = app.ramPssKb,
                    actionTaken = "killBackgroundProcesses",
                    stopped = bgKill is PlatformActionResult.Success,
                    note = (bgKill as? PlatformActionResult.PermissionDenied)?.missingPermission,
                )
            }

            CleanupMode.AGGRESSIVE -> {
                if (app.safetyTier != AppSafetyTier.USER_ELIGIBLE) {
                    val bgKill = bridge.killBackgroundProcesses(app.packageName)
                    return AppCleanupOutcome(
                        packageName = app.packageName,
                        label = app.label,
                        priorPssKb = app.ramPssKb,
                        actionTaken = "killBackgroundProcesses (system-safe)",
                        stopped = bgKill is PlatformActionResult.Success,
                    )
                }
                val forceRes = bridge.forceStopPackage(app.packageName)
                val usedForce = forceRes is PlatformActionResult.Success
                if (!usedForce) {
                    bridge.killBackgroundProcesses(app.packageName)
                }
                AppCleanupOutcome(
                    packageName = app.packageName,
                    label = app.label,
                    priorPssKb = app.ramPssKb,
                    actionTaken =
                        if (usedForce) {
                            "forceStopPackage (manual aggressive)"
                        } else {
                            "killBackgroundProcesses fallback"
                        },
                    stopped = usedForce,
                    note =
                        if (!usedForce) {
                            "FORCE_STOP_PACKAGES unavailable; fell back to background process trim"
                        } else {
                            null
                        },
                )
            }
        }
    }

    private fun buildExplanation(
        beforeAvail: Long,
        afterAvail: Long,
        gainBytes: Long,
        outcomes: List<AppCleanupOutcome>,
        skippedRespawn: List<String>,
        pressure: MemoryPressureLevel,
    ): String {
        val beforeMb = beforeAvail / (1024L * 1024L)
        val afterMb = afterAvail / (1024L * 1024L)
        val gainMb = gainBytes / (1024L * 1024L)
        if (outcomes.isEmpty()) {
            return "Memory pressure is $pressure ($beforeMb MB available). " +
                "No eligible background apps needed stopping; active services and filesystem caches were preserved."
        }

        val stoppedCount = outcomes.count { it.stopped }
        val respawnNote =
            if (skippedRespawn.isNotEmpty()) {
                " Skipped ${skippedRespawn.size} auto-restarting app(s) to avoid futile restart churn."
            } else {
                ""
            }
        return "Processed $stoppedCount/${outcomes.size} eligible background app(s). " +
            "Measured MemAvailable changed from $beforeMb MB to $afterMb MB " +
            "(+$gainMb MB reclaimed; shared pages and kernel page cache remain intact).$respawnNote"
    }

    companion object {
        const val MAX_RESPAWN_STRIKES = 2
        const val MAX_HISTORY_ENTRIES = 30
    }
}
