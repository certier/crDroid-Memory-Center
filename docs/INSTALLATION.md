# Installation, Build & Recovery Instructions

## Target and build type

This project targets Xiaomi Redmi 9T family devices (chime / lime / lemon) on crDroid 12.14 / Android 16 (API 36). A standalone APK is not a full system integration and does not grant privileged permissions.

There are two different outputs:
- **Standalone APK:** useful for UI and limited inspection/testing. It is not the complete privileged feature set.
- **Integrated ROM image:** a full crDroid build containing Memory Center as a platform-signed, privileged system_ext app. This is the production target.

## A. Full crDroid 12.14 ROM build

A full Android ROM build requires a supported x86_64 Linux host, substantial RAM and disk space (plan for at least 300 GB free storage; 32 GB RAM or more is strongly recommended), a complete crDroid 16.0 source checkout, and matching device, kernel, and vendor trees. GitHub Actions in this repository does not compile the full ROM.

1. Initialize and sync the crDroid 16.0 source tree following the official crDroid build instructions. Ensure the chime device, kernel, and vendor repositories are synced to compatible revisions.
2. From the Android source root, clone this fork:
   ```bash
   git clone -b fix/ci-ktlint-and-github-release https://github.com/certier/crDroid-Memory-Center.git packages/apps/MemoryCenter
   cp packages/apps/MemoryCenter/system-integration/Android.bp packages/apps/MemoryCenter/Android.bp
   ```
3. Apply the integration patches from the Android source root:
   ```bash
   git -C frameworks/base apply packages/apps/MemoryCenter/system-integration/patches/frameworks_base/0001-fwb-MemoryCenter-wake-hook-and-4gb-defaults.patch
   git -C packages/apps/crDroidSettings apply ../../packages/apps/MemoryCenter/system-integration/patches/packages_apps_crDroidSettings/0001-crDroidSettings-Add-Memory-Center-entry.patch
   git -C device/xiaomi/chime apply ../../packages/apps/MemoryCenter/system-integration/patches/device_xiaomi_chime/0001-chime-4gb-memory-and-MemoryCenter-integration.patch
   git -C vendor/crdroid apply ../../packages/apps/MemoryCenter/system-integration/patches/vendor_crdroid/0001-vendor_crdroid-Include-MemoryCenter.patch
   ```
   Confirm every patch applies to your exact synced source revision before continuing. Do not force-apply a patch that reports conflicts.
4. Review and integrate the SELinux policy files under packages/apps/MemoryCenter/system-integration/sepolicy/ into the device policy build. Confirm the seapp context and file/service access rules compile cleanly; policy files are not automatically installed just because the app is cloned.
5. Build the ROM:
   ```bash
   source build/envsetup.sh
   lunch lineage_chime-bp1a-userdebug
   mka bacon
   ```
   The exact lunch target can vary with the device tree. Use the target declared by the synced device/xiaomi/chime tree (inspect its vendorsetup.sh and product makefiles) rather than assuming the example exists.
6. Verify the generated ROM package and checksums. Do not flash until the image has been tested and you have a recovery/backup plan.

**Important:** the framework/device/vendor patches and Soong module still require a real full-source compile. A successful APK build or patch dry-run alone does not prove that the ROM will compile or boot.

## B. Standalone APK build (development inspection only)

```bash
./gradlew :app:assembleDebug :app:assembleRelease testDebugUnitTest
```

The debug APK can be installed for limited inspection. The release APK produced by Gradle is unsigned. Neither sideloading APK grants platform privileges. Full management features require the app to be built into the ROM with the platform certificate, privileged placement, permission allowlist, and compatible SELinux policy.

## C. Recovery and rollback

1. Use the in-app Emergency Disable only after verifying that its rollback behavior matches the current implementation.
2. The ADB rollback helper is at system-integration/recovery/rollback-memory-center.sh. Inspect it before running it.
3. For a ROM-level rollback, restore a known-good ROM backup or install a compatible clean ROM package using the device's documented recovery procedure. Do not assume a dirty flash is safe across builds.
