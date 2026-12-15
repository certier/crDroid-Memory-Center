# Testing & Baseline Validation Protocol (Redmi 9T 4 GB chime)

## 1. Automated CI status

**Status: not yet verified as passing.** The last recorded fork workflow run (commit ba301032949417a96f02835de43ebbe2edde0fa8) failed at ktlintCheck in AppSafetyClassifierTest.kt. Unit tests, Android lint, APK assembly, and packaging were skipped in that run. The formatting violation has been corrected in the current branch; a new successful run is still required before claiming CI is green.

The CI workflow is intended to run:
- ./gradlew ktlintCheck
- ./gradlew testDebugUnitTest
- ./gradlew :app:lintDebug
- ./gradlew :app:assembleDebug :app:assembleRelease
- XML and shell syntax checks, integration bundle packaging, and patch dry-runs against the crDroid 16.0 source branches.

A green patch dry-run means only that the patch applies to the checked-out source revision. It does not prove the Android framework, Soong module, SELinux policy, or complete ROM compiles.

## 2. On-device baseline and A/B validation (not yet completed)

No device validation result is recorded here. Run the following on a test device before treating this ROM integration as production-ready:

1. Capture a clean-boot baseline after five minutes idle:
   ```bash
   adb shell dumpsys meminfo --oom
   adb shell cat /proc/meminfo /proc/pressure/memory /sys/block/zram0/mm_stat
   ```
2. Measure cold/warm launch latency and background app retention while switching between six apps.
3. Verify Play Services, messaging notifications, phone calls, accessibility services, and VPN connectivity remain uninterrupted.
4. Run a 20-minute gaming session and compare thermal status (dumpsys thermalservice) and LMKD events (logcat -d -s lowmemorykiller).
5. Compare PSI, MemAvailable, swap activity, app relaunches, and battery impact with Memory Center disabled and enabled.

Do not interpret a lower displayed RAM-used percentage as success by itself. Preserve filesystem cache and judge memory pressure using MemAvailable, PSI, swap activity, responsiveness, and app retention.
