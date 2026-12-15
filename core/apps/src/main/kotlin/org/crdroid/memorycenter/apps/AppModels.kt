package org.crdroid.memorycenter.apps

import org.crdroid.memorycenter.monitor.ProcessImportanceBucket

/** Samsung Device Care-inspired background lifecycle states. */
enum class SleepState {
    NORMAL,
    SLEEPING,
    DEEP_SLEEPING,
    NEVER_SLEEPING,
}

/** Safety tier governing whether an app may be cleaned, slept, or must stay protected. */
enum class AppSafetyTier {
    PROTECTED_CRITICAL,
    ESSENTIAL_SERVICE,
    SYSTEM_DISCOVERABLE,
    USER_ELIGIBLE,
}

/** Required 8 application management filter categories. */
enum class AppCategoryFilter {
    ALL,
    RUNNING,
    BACKGROUND,
    SLEEPING,
    DEEP_SLEEPING,
    NEVER_SLEEPING,
    SYSTEM,
    RECENTLY_ACTIVE,
}

/** Unified inventory entry combining PackageManager, UsageStats, RAM, and Sleep state. */
data class ManagedAppEntry(
    val packageName: String,
    val uid: Int,
    val label: String,
    val isSystemApp: Boolean,
    val isPersistent: Boolean,
    val isGame: Boolean,
    val ramPssKb: Long,
    val importanceBucket: ProcessImportanceBucket?,
    val isRunning: Boolean,
    val isBackgroundRunning: Boolean,
    val lastUsedEpochMs: Long,
    val standbyBucket: Int,
    val appOpsRestricted: Boolean,
    val networkRestricted: Boolean,
    val sleepState: SleepState,
    val safetyTier: AppSafetyTier,
    val protectionReason: String?,
    val excludedFromCleaner: Boolean,
) {
    val canAutoClean: Boolean
        get() =
            safetyTier == AppSafetyTier.USER_ELIGIBLE &&
                !excludedFromCleaner &&
                sleepState != SleepState.NEVER_SLEEPING &&
                protectionReason == null

    val canAutoSleep: Boolean
        get() =
            safetyTier == AppSafetyTier.USER_ELIGIBLE &&
                sleepState != SleepState.NEVER_SLEEPING &&
                protectionReason == null
}
