---
name: myprinter-ui-and-build
description: >-
  Guide and runbook for updating MyPrinter's HP-matched Jetpack Compose UI,
  bundled sans-serif typography, screen navigation, Room database migrations,
  Gradle JDK 17 builds, and USB Android device deployment/verification.
  Use whenever editing UI screens, adding features, changing Room schemas,
  or compiling and testing the APK.
---

# MyPrinter UI Design, Room DB & Build/Deploy Skill

## Overview

MyPrinter uses Jetpack Compose (Material 3) styled after the modern HP App UI, backed by Room (`SQLite`), CameraX, and bundled offline ML Kit Text Recognition.

## 1. UI & Typography Rules

- **Bundled Static Sans-Serif Font (`HpSansFontFamily`)**:
  - Defined in `app/src/main/java/com/myprinter/app/ui/theme/Theme.kt` using `res/font/hp_sans_{regular,medium,semibold,bold}.ttf`.
  - **Never** replace `HpSansFontFamily` with `FontFamily.SansSerif` or `FontFamily.Default`: OEM Android skins (such as OPPO ColorOS) remap system `sans-serif` when a user enables a custom serif theme font.
- **Color & Surface Tokens**:
  - App background canvas: `HpSoftBlueBg` (`#EAEAF2`)
  - Primary accent: `HpElectricBlue` (`#3B5BFD`), subtitle accent: `HpSubtitleBlue` (`#3454D1`)
  - Top circular/pill navigation buttons: `HpTopCircleBg` (`#D8DAE5`)
  - Cards: `RoundedCornerShape(20.dp..26.dp)` with crisp `#FFFFFF` surface and `0.dp–1.dp` elevation
  - Custom vector illustrations and high-contrast controls (`HpHeroPrinterIllustration`, `HpWifiSetupIllustration`, `HpCircleIconButton`, `HpDockCircleButton`, `HpSwitch`, `HpCheckbox`) live in `ui/components/HpComponents.kt`. Always use `HpSwitch` and `HpCheckbox` instead of bare Material 3 `Switch`/`Checkbox` so `OFF` states remain crisp and clearly visible against `#FFFFFF` cards, sheets, and dialogs; use `MaterialTheme.colorScheme.outlineVariant` (`#E2E5F0`) for subtle hairline `HorizontalDivider`s and `outline` (`#6E758A`) for interactive control borders.
- **System Bars & Screen Insets**:
  - Keep `WindowCompat.setDecorFitsSystemWindows(window, true)` in `MyPrinterTheme` and **do not** call `enableEdgeToEdge()` without full top/bottom inset padding—otherwise headers overlap the status bar clock/battery and content bleeds under 3-button Android navigation bars.
  - Top-level screens rendered inside `MainActivity`'s root `Scaffold` (`HomeDashboardScreen`, `ScannedDocumentsTabScreen`) must include `bottomPadding.calculateTopPadding()` and `bottomPadding.calculateBottomPadding() + 92.dp` (clearing the floating dual-tab pill).

## 2. Screen Navigation Map (`MainActivity.kt`)

- `"home"` <-> `"documents"` (switched via the bottom frosted floating dual-tab pill)
- `"discovery"` (`Connect to Wi-Fi` vertical numbered stepper, `<- Exit setup` pill)
- `"scan_studio"` (`Scan preview` with `+ Add`, `Rotate`, `DPI` pills, `...` menu, and bottom `Print` / `Share/Save` / `Shortcuts` dock) -> `"camera_capture"`
- `"print_preview"` (`Print preview` framed sheet + bottom rounded drawer)
- `"shortcuts"` (`1-Tap Shortcuts`), `"jobs"` (`Print dashboard` with 4s live status & print pool cancel controls)
- `"printer_settings"` (`Saved preferences` including per-printer `ewsUrl`), `"printer_ews"` (LAN-restricted `WebView` EWS console opening the connected printer's `https://<ipAddress>/` with Wi-Fi network binding and LAN-scoped self-signed TLS support)
- `"printer_info"` (`<- Back`) -> `"printer_info_general"`, `"printer_info_network"`, `"printer_info_reports"` (each with `<- Printer Information` back pill)

## 3. Room Database Evolution (`AppDatabase.kt`)

- Current schema version: `version = 4` (`myprinter_local.db`), storing per-printer HTTPS EWS URLs (`ewsUrl`, e.g., `https://192.168.100.15/`) and defaulting saved printers and shortcuts to `A4` (`iso_a4_210x297mm`), `Best` (`defaultPrintQuality = 5`), and `600 DPI` (`defaultScanDpi = 600`).
- Whenever adding columns or changing defaults on `SavedPrinterEntity`, `ScannedDocumentEntity`, `PrintScanJobEntity`, or `ShortcutEntity`:
  1. Increment `version` in `@Database(...)`.
  2. Add an explicit `Migration(old, new)` to `.addMigrations(...)` so existing saved printers, nicknames, and scanned PDFs on the user's phone are preserved across installs.

## 4. Kotlin 2.0 & Gradle Build Pitfalls

- **JDK 17 Requirement**: The host machine may have JDK 27 on `PATH`, which is incompatible with Gradle 8.13 / AGP 8.9.1. Always set `JAVA_HOME = "C:\Program Files\Java\jdk-17"` (also configured in `gradle.properties`).
- **Nested KDoc Comments**: Kotlin nests `/* ... */` block comments. Never write literal `(/eSCL/*)` or `/*` inside a `/** ... */` KDoc block.
- **Inline Lambdas**: On Kotlin `2.0.21`, do not put non-local `break` or `continue` inside `.use { ... }` lambdas; use a `while (keepPolling)` boolean flag instead.

## 5. Build, Test & Production APK Device Deployment

- **CRITICAL RULE — Always Install Production (`release`) APK**:
  - **Always** build and install the signed production APK (`assembleRelease` -> `app/build/outputs/apk/release/app-release.apk`) onto the user's connected phone. **Never** install `app-debug.apk` on the phone.
  - Release signing in `app/build.gradle.kts` reads `MYPRINTER_RELEASE_STORE_FILE`, `MYPRINTER_RELEASE_STORE_PASSWORD`, `MYPRINTER_RELEASE_KEY_ALIAS`, and `MYPRINTER_RELEASE_KEY_PASSWORD` environment variables first, falling back to gitignored `keystore.properties` (`myprinter-release.jks`) in the project root.
  - If neither env vars nor `keystore.properties` exists yet, [build_and_deploy.ps1](./scripts/build_and_deploy.ps1) automatically provisions a persistent gitignored `myprinter-release.jks` + `keystore.properties` once and reuses it on every subsequent release build so `adb install -r` updates in place without wiping user data.

Run [build_and_deploy.ps1](./scripts/build_and_deploy.ps1) to execute unit tests, assemble the signed production `app-release.apk`, install it onto a connected USB Android device, relaunch `MainActivity`, and verify zero runtime crashes in `logcat`:

```powershell
powershell -ExecutionPolicy Bypass -File .agents/skills/myprinter-ui-and-build/scripts/build_and_deploy.ps1
```
