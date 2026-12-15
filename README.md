# crDroid Memory Center (org.crdroid.memorycenter)

System-integrated Android 16 memory manager, real-time kernel RAM/zRAM/PSI monitor, Sleep & Deep Sleep manager, and Smart RAM Cleaner for the **Xiaomi Redmi 9T family (chime / lime / lemon) on crDroid 12.14 (Android 16, SDK 36)**.

> **Build status:** the standalone app and full ROM integration are separate deliverables. CI must pass and a complete crDroid source build plus device testing are still required before this can be called a verified ROM release. The integration ZIP is not a flashable ROM.

## Strict target compatibility

- **Supported device family:** Xiaomi Redmi 9T (chime; lime / lemon runtime variants where supported by the device tree)
- **Chipset target:** Qualcomm Snapdragon 662 (SM6115 / bengal), 4 GB configuration
- **Supported ROM target:** crDroid 12.14 / Android 16 (API 36)
- **Unsupported:** MIUI, HyperOS, Samsung One UI, other devices, and other Android versions. Active management must remain gated outside the supported target.

## Modules

| Module | Responsibility |
| --- | --- |
| :app | Compose UI, dashboard, cleaner, app manager, policies, tile, receivers, worker |
| :core:compatibility | ROM, SDK, SoC, and device compatibility gate |
| :core:monitor | RAM, zRAM, PSI, vmstat, and PSS monitoring |
| :core:system | Android platform service bridge |
| :core:apps | App inventory and critical-app protection classifier |
| :core:sleep | Sleep / Deep Sleep policy controller |
| :core:engine | Smart Cleaner engine and before/after memory measurements |
| :core:performance | Adaptive profiles and emergency disable |
| :core:diagnostics | Audit log and diagnostic export |
| :system-stubs | Compile-only hidden API stubs for Gradle/CI |

## System integration

The system-integration/ directory contains the Soong module, privileged-permission allowlist, SELinux policy, and patches for crDroid Settings, frameworks/base, the chime device tree, and vendor/crDroid.

A full-featured installation requires the app to be built into the ROM with the platform certificate, installed as a privileged system_ext app, and integrated with the matching permission allowlist and SELinux policy. Sideloading the debug APK is for limited inspection only and does not grant these privileges.

## Build and validation

- [Installation and full ROM build guide](docs/INSTALLATION.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Testing and baseline protocol](docs/TESTING_AND_BASELINE.md)

The maintained fork is https://github.com/certier/crDroid-Memory-Center. Current CI status and device validation must be checked before using any artifact.
