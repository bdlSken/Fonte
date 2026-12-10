# Changelog

All notable changes in this fork of [Turtlecute33/Fonte](https://github.com/Turtlecute33/Fonte) are documented here.

## [v0.1.20-shizuku.2] - 2026-12-10

### Changed
- Pointed Fonte's built-in self-update source (`Library.SELF`) to `bdlSken/Fonte` so fork builds update from this repository instead of upstream `Turtlecute33/Fonte`.
- Automatically migrates an existing `Turtlecute33/Fonte` self-update entry (from `v0.1.20-shizuku.1` or an adopted install) to `bdlSken/Fonte` on startup, preserving options and pinned certificates.

## [v0.1.20-shizuku.1] - 2026-12-10

Based on upstream [Fonte 0.1.20](https://github.com/Turtlecute33/Fonte/releases/tag/v0.1.20).

### Added
- Optional **Install with Shizuku** mode (`Settings › Installer`) for silent installs and updates without system prompts, including first-time installs and updates for apps originally installed by another store.
- `ShizukuInstaller` and `ShizukuUserService` (`IShizukuInstaller.aidl`) supporting Shizuku v11+ and Sui, streaming verified APK bytes over `ParcelFileDescriptor` to `cmd package install` with installer attribution (`-i`) and Android 14+ update ownership (`--update-ownership`).
- Adaptive home screen permission banner when Shizuku is enabled (prompts to grant Shizuku permission, start Shizuku, or open Settings).
- Unit tests in `ShizukuTest` covering `cmd package install` failure parsing and `Settings.shizuku` persistence.

### Changed
- Background automatic-install subtitle in Settings reflects Shizuku mode when enabled.
- Release signing config (`app/build.gradle.kts`) supports local `storePassword` / `keyPassword` properties in gitignored `keystore.properties` alongside the existing macOS Keychain lookup.

### Security & Privacy
- All Fonte `Gate` security checks (SHA-256 digest, ABI compatibility, package name, pinned signing certificate / key rotation, signed F-Droid/IzzyOnDroid index) run before any Shizuku install begins.
- No world-readable temporary APK copies and no shell string interpolation (`ProcessBuilder` with explicit argument array and `ParcelFileDescriptor` pipe).
- Zero native `.so` libraries and no dynamic code loading.
- `Settings › Installer` opens `shizuku.rikka.app` in your browser only when you tap *Get Shizuku* or *Update Shizuku*.
