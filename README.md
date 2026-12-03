# MyPrinter — Android LAN Wi-Fi Print & Scan Suite

**MyPrinter** is a native Android printing and document-scanning application built with **Kotlin** and **Jetpack Compose (Material 3)**. Styled directly after the modern HP App interface—with bundled geometric sans-serif typography, custom vector illustrations, and zero cloud login walls, ads, or subscriptions—it discovers, connects to, prints to, monitors, and scans from local Wi-Fi printers over standard driverless LAN protocols (**IPP 2.0**, **PWG-Raster**, **eSCL / AirScan**, and **Raw TCP 9100**) with deep **HP LEDM & IoMgmt XML** integration for HP DeskJet, OfficeJet, and LaserJet printers.

---

## Key Features

### 1. Effortless LAN Wi-Fi Discovery (`Connect to Wi-Fi` Stepper)
- **Multi-Protocol mDNS Discovery (`NsdManager`)**: Automatically discovers `_ipp._tcp`, `_ipps._tcp`, `_uscan._tcp`, `_uscans._tcp`, and `_pdl-datastream._tcp` services under a `WifiManager.MulticastLock`.
- **Sub-Second `/24` Subnet Sweep & Manual IP Entry**: Parallel 64-host TCP probes (`180 ms` timeout on `:631` and `:9100`) discover printers even when router AP multicast filtering blocks mDNS, alongside direct IP / Wi-Fi Direct (`192.168.223.1`) setup.
- **Wi-Fi Socket Binding & Shared Keep-Alive Pool**: Routes local RFC1918 / `.local` traffic through Android's `TRANSPORT_WIFI` `Network` socket factory with a shared `OkHttp` keep-alive `ConnectionPool`, ensuring reliable operation even while mobile cellular data is turned on.
- **Automatic DHCP IP Recovery**: Matches saved printers by UUID, serial number, or Bonjour discovery name and updates their stored IP automatically when router leases change.

### 2. HP-Matched Home Dashboard, Live Status & Print Pool Cancellation
- **`My Printer` Hero Card**: Displays editable nickname, model subtitle, vertical `C M Y K` supply capsules (` marker-levels` + HP `/DevMgmt/ConsumableConfigDyn.xml`), and custom two-tone All-in-One printer vector artwork.
- **Real-Time Printer Status & Hardware Pool Cancellation (`Print dashboard`)**:
  - Auto-polls live printer state (`Ready`, `Printing`, `Tray Empty or Open`, `Door Open`, `Paper Jam`, `Offline`), ink percentages, and active spool jobs every 4 seconds while open.
  - Inspects active/queued jobs across **RFC 8011 IPP `Get-Jobs` (`0x000A`)**, **HP `/Jobs/JobList`**, and in-flight phone-to-printer transfers.
  - Supports **per-job `Cancel`** and **`Cancel all`**, aborting active HTTP upload streams and sending **IPP `Cancel-Job` (`0x0008`)** + **HP `PUT /Jobs/JobList/{id}` (`Canceled`)** directly to the printer hardware.

### 3. High-Speed `Scan preview` Studio (`eSCL` & CameraX -> PDF)
- **Fast Driverless LAN Scanning (`eSCL` / AirScan) with 8K+ (`34.8 MP`) `600 DPI` Clarity**:
  - Races `:80`, `:8080`, and `:443` `/eSCL/ScannerCapabilities` via a first-winner coroutine channel with zero-latency capability caching, negotiating hardware `TextAndGraphic` / `Photo` intent and minimum `<scan:CompressionFactor>` (with automatic baseline XML fallback).
  - Defaults to **`600 DPI` (`4962 × 7014 px` • `34.8 MP` on A4)** with selectable `150`, `200`, `300`, and `600 DPI` modes across **Flatbed Glass** and continuous multi-page **ADF Feeder** passes in Color, Grayscale, or Black & White.
  - **1:1 Lossless `/DCTDecode` PDF Embedding (`HighResPdfWriter.kt`)**: Streams full-resolution `600 DPI` JPEGs directly into PDF 1.4 `XObject`s without `Canvas` downsampling or re-compression, supporting lossless `90°`/`180°`/`270°` matrix rotation and `3 Tr` invisible selectable OCR text.
  - **Live Progressive Flatbed Preview**: Concurrently decodes incoming Baseline Sequential JPEG scanlines (`ProgressiveScanDecoder.kt`) from zero-copy buffer snapshots every ~110 ms while streaming `32 KB` chunks straight to `64 KB`-buffered disk—continuously revealing the scanned document top-to-bottom at 1080p with mid-scan **Cancel** support.
- **HP-Style `Scan preview` Workflow**:
  - Outlined `+ Add` (Printer Scan / CameraX Capture / Gallery Import), `Rotate`, and `DPI • Color` pills, `•••` page options circle (Crisp Color, Grayscale, High-Contrast B&W filters, margin crop, page reorder/delete), and bottom `Print` / `Share/Save` / `Shortcuts` action dock.
  - **2-Sided ID Card on 1 Page** layout composer and optional **100% Offline On-Device OCR** (Google ML Kit Text Recognition) embedding a selectable PDF text layer.

### 4. Universal `Print preview` & System-Wide Android `PrintService`
- Supports **PDF**, **Images (`JPEG`, `PNG`, `WebP`)**, **Plain Text (`.txt`)**, and **HTML (`.html`)** with a framed paper-sheet preview and bottom drawer (`Printer`, `Copies`, **`A4` default `Paper Size`**, **`Best` default `Print Quality`**, `Color/B&W`, `Duplex`, `Landscape`, `Page Range`, `Photo Fit/Fill`).
- **Smart Format Negotiation**: Negotiates `image/jpeg`, `application/pdf`, spec-compliant **PWG 5102.4 (`image/pwg-raster` / `RaS2`)** (required by HP DeskJet 2700 and Mopria/AirPrint inkjets), and **Raw Port `9100`**.
- **OS Integration**: Registers `MyPrinter LAN Print Service` (`android.printservice.PrintService`) plus `Share` / `Open With` intent filters so users can print directly from WhatsApp, Chrome, Gmail, or Office apps.

### 5. `Printer Information` (`General`, `Network`, `Reports`), Shortcuts & EWS
- Clicking **More information and reports** under `Product information` opens the full **Printer Information** hierarchy:
  - **General**: Live *Name*, *Status*, *Model Name*, *Connection type*, *Connection status*, *IP Address*, *Host Name*, *Product Number*, *Serial Number*, *Service ID*, *Firmware Version*, *Country/Region*, and *Language*.
  - **Network**: Live **Wireless** (*On/Off*, *Status*, *Bonjour Name*, *IP Address*, decoded *Network Name (SSID)*, *MAC Address*, *Host Name*), **Ethernet** (*Status*), and **Wi-Fi Direct** (*Status*).
  - **Reports**: One-tap printing for *Printer status report*, *Network Configuration Page*, *PQ Diagnostics Report*, *Wireless Test Report*, and *Web Access Report* via native HP `POST /DevMgmt/InternalPrintDyn.xml` (with IPP PDF fallback for non-HP printers).
- **1-Tap Shortcuts, Diagnostics & Scanned PDFs Hub**: Preloaded smart shortcuts (*1-Tap B&W PDF*, *Scan & Share*, *2-Sided ID Card on 1 Page*, *Quick Copy*) + custom shortcuts, per-printer HTTPS **Embedded Web Server (EWS)** console (e.g., `https://<printer-ip>/` synced automatically to each connected printer's IP and settings), and a dedicated **Scanned documents** library tab with thumbnails, OCR search, Share, Print, and `Downloads/MyPrinter` export.

---

## Architecture

```mermaid
flowchart TD
    UI["HP-Styled Jetpack Compose UI + Bundled Sans-Serif Font"] --> VM["MainViewModel (StateFlow)"]
    SysPrint["Android System PrintService & Share Intents"] --> Repo["PrinterRepository"]
    VM --> Repo
    Repo --> Room["Room Local DB v4 (Printers, Scanned PDFs, Jobs, Shortcuts)"]
    Repo --> Net["WifiNetworkHelper (Pooled Keep-Alive) & PrinterDiscoveryManager"]
    Repo --> IPP["IppClient + PwgRasterEncoder (Print, Get-Jobs, Cancel-Job)"]
    Repo --> ESCL["EsclScannerClient (Parallel Probe + Zero-Copy Disk Stream)"]
    Repo --> HP["HpLedmClient (General/Network XML, Internal Reports & /Jobs/JobList Cancel)"]
    Repo --> PDF["DocumentProcessor (Multi-Page PDF, ID Card Merge & ML Kit OCR)"]
```

---

## Project Structure

```text
MyPrinter/
├── AGENTS.md                                    # Workspace guardrails & skill index for AI agents
├── .agents/skills/
│   ├── myprinter-lan-protocols/                 # Skill + HP XML schemas + probe_printer.ps1 helper
│   └── myprinter-ui-and-build/                  # Skill + UI/Room rules + build_and_deploy.ps1 helper
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/myprinter/app/
│       │   │   ├── MainActivity.kt              # App entry, NavHost, floating pill & Share/View intents
│       │   │   ├── MyPrinterApp.kt              # Application singleton
│       │   │   ├── data/                        # Room entities, DAOs & non-destructive migrations
│       │   │   ├── network/                     # WifiNetworkHelper, Discovery, IPP, PWG-Raster, eSCL, HP LEDM
│       │   │   ├── pdf/DocumentProcessor.kt     # Filters, crop/rotate, PDF writer, test page & ML Kit OCR
│       │   │   ├── repository/PrinterRepository.kt # State, DHCP IP recovery, reports & pool cancellation
│       │   │   ├── service/LanPrintService.kt   # Android OS-wide PrintService integration
│       │   │   ├── ui/
│       │   │   │   ├── components/HpComponents.kt # Custom Canvas printer illustrations & circular pills
│       │   │   │   ├── screens/
│       │   │   │   │   ├── HomeDashboardScreen.kt
│       │   │   │   │   ├── PrinterDiscoveryScreen.kt
│       │   │   │   │   ├── ScanStudioScreen.kt
│       │   │   │   │   ├── CameraCaptureScreen.kt
│       │   │   │   │   ├── PrintPreviewScreen.kt
│       │   │   │   │   ├── PrinterInformationScreens.kt
│       │   │   │   │   └── ManagementScreens.kt
│       │   │   │   └── theme/Theme.kt           # HP color tokens, window insets & bundled font family
│       │   │   └── viewmodel/MainViewModel.kt   # Reactive UI state & job orchestration
│       │   └── res/
│       │       ├── font/hp_sans_*.ttf           # Bundled static Regular/Medium/SemiBold/Bold fonts
│       │       └── xml/                         # FileProvider paths, PrintService & LAN security config
│       └── test/java/com/myprinter/app/
│           └── LanProtocolUnitTest.kt           # Unit tests
├── build.gradle.kts
├── gradle/libs.versions.toml
└── settings.gradle.kts
```

---

## Requirements, Building & Agent Automation

- **JDK**: Java 17 (`JDK 17`)
- **Android SDK**: `compileSdk 35`, `minSdk 26` (Android 8.0+)
- **Gradle**: `8.13` (included via `./gradlew`)

### Build, Test & Deploy Production APK onto Connected Phone

```powershell
# Using the workspace helper script (runs unit tests, builds signed production app-release.apk, installs via adb & checks logcat)
powershell -ExecutionPolicy Bypass -File .agents/skills/myprinter-ui-and-build/scripts/build_and_deploy.ps1

# Or manually with Gradle + ADB (using MYPRINTER_RELEASE_* env vars or gitignored keystore.properties)
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat testDebugUnitTest assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

### AI Agent Skills Included in Repository

Future coding agents working in this repository automatically discover:
- **`AGENTS.md`**: Core architectural invariants (offline-first privacy, bundled typography, window inset rules, non-destructive Room migrations).
- **`.agents/skills/myprinter-lan-protocols/`**: Protocol workflows, live printer probing script (`scripts/probe_printer.ps1`), and verified HP LEDM/IoMgmt XML schemas (`references/hp-ledm-iomgmt-schemas.md`).
- **`.agents/skills/myprinter-ui-and-build/`**: HP design tokens, route map, Kotlin 2.0/JDK 17 notes, and one-command build/deploy verification (`scripts/build_and_deploy.ps1`).
