# MyPrinter — Android LAN Wi-Fi Print & Scan Suite

**MyPrinter** is a native Android printing and document-scanning application built with **Kotlin** and **Jetpack Compose (Material 3)**. Modeled after the clean card workflow of HP Smart—without cloud login walls, subscriptions, or promotional clutter—it discovers, connects to, prints to, and scans from local Wi-Fi printers over standard driverless LAN protocols (**IPP 2.0**, **PWG-Raster**, **eSCL / AirScan**, and **Raw TCP 9100**) with enhanced ink and device telemetry for **HP DeskJet / OfficeJet / LaserJet** printers.

---

## Key Features

### 1. Effortless LAN Wi-Fi Discovery & Persistent Connection
- **Multi-Protocol mDNS Discovery (`NsdManager`)**: Automatically discovers `_ipp._tcp`, `_ipps._tcp`, `_uscan._tcp`, `_uscans._tcp`, and `_pdl-datastream._tcp` services with `WifiManager.MulticastLock` management.
- **Active `/24` Subnet Sweep & Manual IP Entry**: Fast parallel TCP probe (`:631`, `:8080`, `:9100`) finds printers even when router AP multicast filtering blocks Bonjour/mDNS, plus direct IP/Wi-Fi Direct (`192.168.223.1`) connection.
- **Wi-Fi Socket Binding**: Routes local RFC1918 / `.local` traffic explicitly through Android's Wi-Fi `Network` socket factory so LAN printing and scanning work reliably even when cellular mobile data is active or when connected to an offline Wi-Fi Direct printer hotspot.
- **Automatic DHCP IP Recovery**: Matches saved printers by UUID, serial number, or mDNS discovery name and updates their stored IP automatically whenever the router reassigns addresses.

### 2. Live Supply Gauges & Printer Status Header
- Displays **Tri-Color (CMY)** and **Black (K)** ink/toner cartridge gauges with cached offline fallback and last-updated timestamps.
- Queries both standard **IPP (`marker-levels`, `marker-names`, `printer-state`)** and **HP LEDM XML (`/DevMgmt/ConsumableConfigDyn.xml`, `/DevMgmt/ProductConfigDyn.xml`)** for exact parity on models like the **HP DeskJet 2700 All-in-One series**.
- Interactive **Connectivity Help** diagnostic assistant verifying Wi-Fi radio state, phone LAN IP, subnet alignment, and printer reachability.

### 3. Printer Scanner (`eSCL`) & Camera Scan to Searchable PDF
- **Driverless LAN Scanning (`eSCL` / AirScan)**: Communicates directly with `/eSCL/ScannerCapabilities`, `/eSCL/ScannerStatus`, and `/eSCL/ScanJobs` for **Flatbed Glass (Platen)** and **Document Feeder (ADF)** scanning at `150`, `300`, or `600 DPI` in Color, Grayscale, or Black & White.
- **CameraX Document Capture**: Built-in viewfinder with framing guide, flash toggle, and gallery multi-image import.
- **Multi-Page PDF Studio**:
  - Batch **"Scan Next"** loop designed for multi-page flatbed scanning
  - Rotate `90°`, normalized margin crop, page reordering, and page deletion
  - Visual document filters: *Original Color*, *Crisp Color*, *Grayscale*, and *High-Contrast B&W Document*
  - **2-Sided ID Card on 1 Page**: Automatically arranges front and back ID scans onto a single A4/Letter sheet
  - **100% Offline On-Device OCR**: Uses bundled Google ML Kit Text Recognition to embed a selectable/searchable text layer inside generated PDFs and extract copyable plain text

### 4. Universal Document & Photo Printing
- Supports **PDF**, **Images (`JPEG`, `PNG`, `WebP`)**, **Plain Text (`.txt`)**, and **HTML (`.html`)**.
- **Smart Format Negotiation**:
  1. Direct `image/jpeg` for single-sheet photo jobs
  2. Native `application/pdf` over IPP when supported by the printer
  3. Built-in spec-compliant **PWG 5102.4 (`image/pwg-raster` / `RaS2`)** encoder with PackBits pixel run-length compression—ensuring out-of-the-box compatibility with **HP DeskJet 2700** and consumer Mopria/AirPrint inkjets that reject raw PDF streams
  4. **JetDirect Raw Port `9100`** fallback
- Full print preview with **Copies**, **Page Range (`e.g. 1-3, 5`)**, **Color / B&W**, **Paper Size (`A4`, `Letter`, `Legal`, `4×6`, `5×7`)**, **Portrait / Landscape**, **Duplex**, **Print Quality**, and **Photo Fit vs. Fill Crop**.

### 5. System-Wide Android PrintService & Share Integration
- Registers a native Android `PrintService` (`MyPrinter LAN Print Service`) so you can print directly from **WhatsApp, Chrome, Gmail, Google Docs, or Office apps**.
- Handles Android **Share (`ACTION_SEND`, `ACTION_SEND_MULTIPLE`)** and **Open With (`ACTION_VIEW`)** intents for PDFs, photos, and shared text.

### 6. Copy, 1-Tap Shortcuts, Diagnostics, Settings & PDF Library
- **Copy**: One-flow flatbed/camera scan straight to printer output.
- **Shortcuts**: Preloaded with *1-Tap B&W PDF*, *Scan & Share*, *2-Sided ID Card on 1 Page*, and *Quick Copy*, plus custom user shortcuts.
- **Diagnostics & EWS**: Generates and prints a vector **Print Quality & Alignment Diagnostic Test Page**, and provides a LAN-restricted **Embedded Web Server (EWS)** console for printhead cleaning, alignment, and hardware settings.
- **Per-Printer Saved Settings**: Persists nickname, IP/IPP path, default paper size, color mode, duplex, print quality, and scan DPI locally in **Room** (`SQLite`).
- **Scanned PDFs Tab**: Full local PDF manager with filename + OCR full-text search, external viewer launch, Share sheet, 1-tap export to `Downloads/MyPrinter`, OCR text viewer, and direct printing.

---

## Architecture

```mermaid
flowchart TD
    UI["Jetpack Compose UI (Material 3)"] --> VM["MainViewModel (StateFlow)"]
    SysPrint["Android System PrintService & Share Intents"] --> Repo["PrinterRepository"]
    VM --> Repo
    Repo --> Room["Room Local DB (Printers, Scanned PDFs, Jobs, Shortcuts)"]
    Repo --> Net["WifiNetworkHelper & PrinterDiscoveryManager (mDNS + Subnet Probe)"]
    Repo --> IPP["IppClient + PwgRasterEncoder (IPP 2.0 / RaS2 / PDF / JPEG / 9100)"]
    Repo --> ESCL["EsclScannerClient (/eSCL/ScanJobs XML/HTTP)"]
    Repo --> HP["HpLedmClient (/DevMgmt/*.xml Supply & Product Info)"]
    Repo --> PDF["DocumentProcessor (Multi-Page PDF + ID Card Merge + ML Kit OCR)"]
```

---

## Project Structure

```text
MyPrinter/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/myprinter/app/
│       │   │   ├── MainActivity.kt              # App entry, NavHost, floating pill & Share/View intents
│       │   │   ├── MyPrinterApp.kt              # Application singleton
│       │   │   ├── data/
│       │   │   │   ├── AppEntities.kt           # SavedPrinter, ScannedDocument, Job & Shortcut entities
│       │   │   │   ├── AppDao.kt                # Room DAOs
│       │   │   │   └── AppDatabase.kt           # Room database + default smart shortcuts
│       │   │   ├── network/
│       │   │   │   ├── WifiNetworkHelper.kt     # Wi-Fi Network socket binding & LAN TLS handling
│       │   │   │   ├── PrinterDiscoveryManager.kt # NsdManager mDNS + parallel /24 subnet sweep
│       │   │   │   ├── IppClient.kt             # Binary RFC 8010/8011 IPP 2.0 client
│       │   │   │   ├── PwgRasterEncoder.kt      # PWG 5102.4 (RaS2) 24-bit sRGB / 8-bit sGray encoder
│       │   │   │   ├── EsclScannerClient.kt     # Mopria eSCL / AirScan flatbed & ADF client
│       │   │   │   └── HpLedmClient.kt          # HP Embedded Web Server LEDM XML parser
│       │   │   ├── pdf/
│       │   │   │   └── DocumentProcessor.kt     # Filters, crop/rotate, PDF writer, test page & ML Kit OCR
│       │   │   ├── repository/
│       │   │   │   └── PrinterRepository.kt     # State coordination & DHCP auto-IP recovery
│       │   │   ├── service/
│       │   │   │   └── LanPrintService.kt       # Android OS-wide PrintService integration
│       │   │   ├── ui/
│       │   │   │   ├── screens/                 # HomeDashboard, Discovery, ScanStudio, Camera, PrintPreview, etc.
│       │   │   │   └── theme/Theme.kt           # Material 3 Light/Dark palette
│       │   │   └── viewmodel/
│       │   │       └── MainViewModel.kt         # Reactive UI state & job orchestration
│       │   └── res/                             # Adaptive icons, FileProvider paths, PrintService & network XML
│       └── test/java/com/myprinter/app/
│           └── LanProtocolUnitTest.kt           # Unit tests for LAN host validation
├── build.gradle.kts
├── gradle/libs.versions.toml
└── settings.gradle.kts
```

---

## Requirements & Building

- **JDK**: Java 17 (`JDK 17`)
- **Android SDK**: `compileSdk 35`, `minSdk 26` (Android 8.0 Oreo through Android 15/16)
- **Gradle**: `8.13` (included via `./gradlew`)

### Build Debug APK & Run Unit Tests

```powershell
# Windows PowerShell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug
```

```bash
# macOS / Linux
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew testDebugUnitTest assembleDebug
```

The compiled APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

### Install onto a USB-Connected Android Phone

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Quick Usage Guide

1. **Connect a Wi-Fi Printer**: Open **MyPrinter**, tap **Connect Printer / Scan LAN**, and select your discovered printer—or enter its LAN IP manually (for Wi-Fi Direct on HP printers, typically `192.168.223.1`).
2. **Scan to Searchable PDF**: Tap **Scan**, place your page on the scanner glass, tap **Scan Page** (and **Scan Next** for additional pages), apply optional **B&W Document** or **Crisp Color** filters, toggle **Searchable PDF (Offline OCR)** or **2-Sided ID Card on 1 Page**, and tap **Create & Save PDF**.
3. **Print from Any App**: Either tap **Print documents / Print photos** inside MyPrinter, use **Share -> MyPrinter** from WhatsApp/Files, or enable **MyPrinter LAN Print Service** in Android's *Settings -> Print* to print from any app on your phone.
