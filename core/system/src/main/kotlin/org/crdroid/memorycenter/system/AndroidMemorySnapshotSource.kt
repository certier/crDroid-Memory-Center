package org.crdroid.memorycenter.system

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.crdroid.memorycenter.monitor.MemorySnapshot
import org.crdroid.memorycenter.monitor.MemorySnapshotSource
import org.crdroid.memorycenter.monitor.ProcfsParsers
import org.crdroid.memorycenter.monitor.ProcessImportanceBucket
import org.crdroid.memorycenter.monitor.ProcessMemoryEntry
import org.crdroid.memorycenter.monitor.PsiMemoryStats
import org.crdroid.memorycenter.monitor.ZramStats
import java.io.File

/**
 * Reads genuine kernel memory telemetry (`/proc/meminfo`, `/proc/pressure/memory`,
 * `zRAM sysfs statistics`, `/proc/swaps`, `/proc/vmstat`, `/proc/loadavg`) and ActivityManager PSS.
 */
class AndroidMemorySnapshotSource(
    private val context: Context,
    private val platformBridge: PlatformControlBridge,
) : MemorySnapshotSource {

    private val am = context.getSystemService(ActivityManager::class.java)
    private val pm = context.packageManager

    override suspend fun captureSnapshot(includeProcesses: Boolean): MemorySnapshot = withContext(Dispatchers.IO) {
        val memInfoRaw = readTextOrEmpty("/proc/meminfo")
        val memInfo = ProcfsParsers.parseMemInfo(memInfoRaw)

        val psiRaw = readTextOrEmpty("/proc/pressure/memory")
        val psi = if (psiRaw.isNotBlank()) ProcfsParsers.parsePsiMemory(psiRaw) else PsiMemoryStats.EMPTY

        val zram = readZramStats()
        val (load1, load5, load15) = ProcfsParsers.parseLoadAvg(readTextOrEmpty("/proc/loadavg"))
        val freezerEnabled = detectFreezerEnabled()
        val processes = if (includeProcesses) collectProcessMemory() else emptyList()

        MemorySnapshot(
            timestampEpochMs = System.currentTimeMillis(),
            memInfo = memInfo,
            psi = psi,
            zram = zram,
            cpuLoadAvg1m = load1,
            cpuLoadAvg5m = load5,
            cpuLoadAvg15m = load15,
            freezerEnabled = freezerEnabled,
            processes = processes,
        )
    }

    private fun readZramStats(): ZramStats {
        val diskSize = readTextOrEmpty("/sys/block/zram0/disksize")
        val mmStat = readTextOrEmpty("/sys/block/zram0/mm_stat")
        val compAlgo = readTextOrEmpty("/sys/block/zram0/comp_algorithm")
        val swaps = readTextOrEmpty("/proc/swaps")
        val vmstat = readTextOrEmpty("/proc/vmstat")
        return ProcfsParsers.parseZramMmStat(
            mmStatRaw = mmStat,
            diskSizeRaw = diskSize,
            compAlgorithmRaw = compAlgo,
            swapsRaw = swaps,
            vmStatRaw = vmstat,
        )
    }

    private fun detectFreezerEnabled(): Boolean {
        val prop = platformBridge.getDeviceConfig("activity_manager_native_boot", "use_freezer")
        if (prop != null) {
            return prop.equals("true", ignoreCase = true)
        }
        return File("/sys/fs/cgroup/uid_0").exists() || File("/dev/freezer").exists()
    }

    private fun collectProcessMemory(): List<ProcessMemoryEntry> {
        val running = runCatching { am.runningAppProcesses }.getOrNull().orEmpty()
        if (running.isEmpty()) return emptyList()

        val pids = running.map { it.pid }.toIntArray()
        val memInfos = runCatching { am.getProcessMemoryInfo(pids) }.getOrNull() ?: return emptyList()

        return running.mapIndexedNotNull { idx, proc ->
            val info = memInfos.getOrNull(idx) ?: return@mapIndexedNotNull null
            val pkgs = proc.pkgList?.toList().orEmpty()
            val primaryPkg = pkgs.firstOrNull()
            val appInfo = primaryPkg?.let {
                runCatching { pm.getApplicationInfo(it, PackageManager.ApplicationInfoFlags.of(0L)) }.getOrNull()
            }
            val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isPersistent = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0

            ProcessMemoryEntry(
                pid = proc.pid,
                uid = proc.uid,
                processName = proc.processName,
                packageNames = pkgs,
                importanceBucket = mapImportance(proc.importance, isPersistent),
                isSystemApp = isSystem,
                totalPssKb = info.totalPss.toLong(),
                dalvikPssKb = info.dalvikPss.toLong(),
                nativePssKb = info.nativePss.toLong(),
                privateDirtyKb = info.totalPrivateDirty.toLong(),
            )
        }
    }

    private fun mapImportance(importance: Int, isPersistent: Boolean): ProcessImportanceBucket {
        if (isPersistent) return ProcessImportanceBucket.SYSTEM_PERSISTENT
        return when {
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ->
                ProcessImportanceBucket.FOREGROUND
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE ->
                ProcessImportanceBucket.FOREGROUND_SERVICE
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE ->
                ProcessImportanceBucket.VISIBLE
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE ->
                ProcessImportanceBucket.PERCEPTIBLE
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE ->
                ProcessImportanceBucket.BACKGROUND
            else ->
                ProcessImportanceBucket.CACHED
        }
    }

    private fun readTextOrEmpty(path: String): String = runCatching {
        File(path).readText()
    }.getOrDefault("")
}
