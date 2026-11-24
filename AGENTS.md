# MyPrinter — Agent Workspace Guidelines

When modifying or extending **MyPrinter**, activate the matching workspace skill under `.agents/skills/`:

- **LAN Discovery, IPP, PWG-Raster, eSCL Scanning, HP LEDM/IoMgmt Telemetry, Reports & Print Pool Cancellation**:
  Read [`.agents/skills/myprinter-lan-protocols/SKILL.md`](./.agents/skills/myprinter-lan-protocols/SKILL.md).
- **Compose UI Screens, Bundled Sans-Serif Typography, Navigation, Room Migrations & APK Build/Deploy**:
  Read [`.agents/skills/myprinter-ui-and-build/SKILL.md`](./.agents/skills/myprinter-ui-and-build/SKILL.md).

## Critical Invariants

1. **100% Local & Ad-Free**: Keep all features offline/LAN-first with zero cloud login walls, upsell banners, or external telemetry.
2. **Preserve Bundled Font & Window Bounds**: Keep `HpSansFontFamily` (`res/font/hp_sans_*.ttf`) and `WindowCompat.setDecorFitsSystemWindows(window, true)` in `Theme.kt` so OEM skins do not substitute serif fonts or overlap system status/navigation bars.
3. **Preserve User Data on Upgrades**: Any Room schema change in `AppDatabase.kt` must include a non-destructive `Migration`.
4. **Restrict WebViews & Self-Signed TLS to Local LAN**: Only trust self-signed certificates and allow EWS `WebView` navigation when `WifiNetworkHelper.isLanHost(host)` returns `true`.
5. **Always Install Production APK on Phone**: Always build and install the signed production release APK (`assembleRelease` -> `app/build/outputs/apk/release/app-release.apk`) onto the connected phone—never install `app-debug.apk`. Use `.agents/skills/myprinter-ui-and-build/scripts/build_and_deploy.ps1`.
