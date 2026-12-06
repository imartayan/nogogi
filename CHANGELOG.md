# Changelog

All notable changes to NoGogi are documented in this file.

## [Unreleased]

## [1.0.3] - 2026-12-06

### Changed
- Redesigned adaptive app icon (scanner viewfinder + two-tone botanical leaf on soft sage) with Android 13+ Material You monochrome support.

## [1.0.2] - 2026-12-06

### Changed
- Updated Kotlin Compose plugin (`2.5.0`), Jetpack Compose BOM (`2026.12.00`), AndroidX Core (`1.19.1`), Activity Compose (`1.13.0`), Lifecycle (`2.11.1`), ExifInterface (`1.4.2`), and Kotlin Coroutines (`1.11.0`).
- Updated GitHub Actions workflows (`checkout` v7, `setup-java` v6, `setup-gradle` v6, `action-gh-release` v3).

## [1.0.1] - 2026-12-02

### Changed
- Updated Jetpack Compose (`2026.11.01`), CameraX (`1.7.0`), Android Gradle Plugin (`9.5.3`), Gradle (`9.9.3`), and Kotlin (`2.3.0`).
- Raised `targetSdk` to 36 (Android 16) and `compileSdk` to 37.1.

## [1.0.0] - 2026-12-02

### Added
- Offline OCR for Korean and Japanese (bundled ML Kit models), with automatic recognition of English, French, German, and Spanish labels.
- Optional one-time downloadable offline translation packs (`KR→EN` and `JP→EN`) with translation fallback checks.
- Always-on color-coded categories: Meat, Fish / Seafood, Caution (broths, dashi, gelatin, ambiguous dishes), and Dairy / Eggs / Honey.
- Interactive category toggles per scan and configurable global default visibility in Settings.
- Shared-facility / trace disclaimer filtering and plant-based whitelists across all supported languages.
- Photo cropping before scanning, tap-to-zoom with pinch/pan on results, and tap-to-jump from detected ingredients to their translation lines.
- Custom Dictionary page with add, edit, delete, sort options, sticky defaults, Safe whitelists, and JSON import/export.
- Local scan history with manual delete, annotated image export (Gallery & Share), and Share-to-NoGogi from other apps.
- Live EAN/UPC barcode lookup via Open Food Facts and optional Food Safety Korea API key.
