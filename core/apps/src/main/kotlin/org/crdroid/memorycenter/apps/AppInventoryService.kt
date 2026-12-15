package org.crdroid.memorycenter.apps

import android.content.pm.ApplicationInfo
import org.crdroid.memorycenter.monitor.MemorySnapshot
import org.crdroid.memorycenter.monitor.ProcessImportanceBucket
import org.crdroid.memorycenter.system.PlatformControlBridge
import java.util.concurrent.TimeUnit

/**
 * Builds the categorized application inventory across all 8 required views.
 */
class AppInventoryService(
    private val platformBridge: PlatformControlBridge,
) {
    fun buildInventory(
        snapshot: MemorySnapshot,
        sleepStates: Map<String, SleepState>,
        cleanerExclusions: Set<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<ManagedAppEntry> {
        val signals = platformBridge.readLiveProtectionSignals()
        val installed = platformBridge.queryInstalledPackages(lookbackDays = 30)

        val processesByPackage =
            HashMap<String, MutableList<org.crdroid.memorycenter.monitor.ProcessMemoryEntry>>()
        snapshot.processes.forEach { proc ->
            proc.packageNames.forEach { pkg ->
                processesByPackage.getOrPut(pkg) { mutableListOf() }.add(proc)
            }
        }

        return installed.map { info ->
            val procs = processesByPackage[info.packageName].orEmpty()
            val ramPssKb = procs.sumOf { it.totalPssKb }
            val bestImportance = procs.minByOrNull { it.importanceBucket.ordinal }?.importanceBucket
            val isRunning = procs.isNotEmpty()
            val isBg =
                isRunning && bestImportance != ProcessImportanceBucket.FOREGROUND &&
                    bestImportance != ProcessImportanceBucket.VISIBLE
            val (tier, reason) = AppSafetyClassifier.classify(info, signals)

            ManagedAppEntry(
                packageName = info.packageName,
                uid = info.uid,
                label = info.label,
                isSystemApp = info.isSystemApp,
                isPersistent = info.isPersistent,
                isGame = info.category == ApplicationInfo.CATEGORY_GAME,
                ramPssKb = ramPssKb,
                importanceBucket = bestImportance,
                isRunning = isRunning,
                isBackgroundRunning = isBg,
                lastUsedEpochMs = info.lastTimeUsedEpochMs,
                standbyBucket = info.standbyBucket,
                appOpsRestricted = info.backgroundRestrictedByAppOps,
                networkRestricted = info.backgroundNetworkRestricted,
                sleepState = sleepStates[info.packageName] ?: SleepState.NORMAL,
                safetyTier = tier,
                protectionReason = reason,
                excludedFromCleaner = info.packageName in cleanerExclusions,
            )
        }.sortedWith(
            compareByDescending<ManagedAppEntry> { it.ramPssKb }
                .thenBy { it.label.lowercase() },
        )
    }

    fun filter(
        entries: List<ManagedAppEntry>,
        category: AppCategoryFilter,
        query: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<ManagedAppEntry> {
        val recentCutoff = nowEpochMs - TimeUnit.HOURS.toMillis(24)
        val q = query.trim().lowercase()
        return entries.filter { app ->
            val matchesCat =
                when (category) {
                    AppCategoryFilter.ALL -> true
                    AppCategoryFilter.RUNNING -> app.isRunning
                    AppCategoryFilter.BACKGROUND -> app.isBackgroundRunning
                    AppCategoryFilter.SLEEPING -> app.sleepState == SleepState.SLEEPING
                    AppCategoryFilter.DEEP_SLEEPING -> app.sleepState == SleepState.DEEP_SLEEPING
                    AppCategoryFilter.NEVER_SLEEPING -> app.sleepState == SleepState.NEVER_SLEEPING
                    AppCategoryFilter.SYSTEM -> app.isSystemApp
                    AppCategoryFilter.RECENTLY_ACTIVE -> app.lastUsedEpochMs >= recentCutoff
                }
            val matchesQuery =
                q.isEmpty() || app.label.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q)
            matchesCat && matchesQuery
        }
    }
}
