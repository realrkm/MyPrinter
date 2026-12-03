---
name: myprinter-lan-protocols
description: >-
  Guide and workflow for updating LAN Wi-Fi printer discovery, IPP 2.0 printing,
  PWG-Raster (RaS2) encoding, eSCL (AirScan) scanning, HP LEDM/IoMgmt XML parsing,
  internal hardware report printing, and print pool job cancellation in MyPrinter.
  Use whenever modifying networking, scanner speed, supply levels, printer info
  telemetry, or print job spooling.
---

# MyPrinter LAN Protocols & Telemetry Skill

## Overview

MyPrinter communicates directly with local Wi-Fi printers without vendor cloud accounts or proprietary binary plugins. It layers universal driverless standards (**mDNS**, **IPP 2.0**, **PWG-Raster**, **eSCL / AirScan**, **Raw TCP 9100**) with **HP LEDM & IoMgmt XML** extensions for exact HP Smart parity on HP DeskJet / OfficeJet / LaserJet hardware.

For exact XML paths, namespaces, and payload schemas verified on real HP DeskJet 2700 hardware, read [hp-ledm-iomgmt-schemas.md](./references/hp-ledm-iomgmt-schemas.md).

## Core Source Modules

- `app/src/main/java/com/myprinter/app/network/WifiNetworkHelper.kt` — Binds `OkHttpClient` and raw TCP sockets to Android's `TRANSPORT_WIFI` `Network` and shares a single keep-alive `ConnectionPool` across requests.
- `app/src/main/java/com/myprinter/app/network/PrinterDiscoveryManager.kt` — Runs `NsdManager` (`_ipp._tcp`, `_ipps._tcp`, `_uscan._tcp`, `_uscans._tcp`, `_pdl-datastream._tcp`) under a `WifiManager.MulticastLock` alongside a 4-batch parallel `/24` subnet sweep (`180 ms` connect timeout).
- `app/src/main/java/com/myprinter/app/network/IppClient.kt` — Binary RFC 8010/8011 client (`Get-Printer-Attributes` `0x000B`, `Print-Job` `0x0002`, `Get-Jobs` `0x000A`, `Cancel-Job` `0x0008`, and `abortActiveTransfer()`).
- `app/src/main/java/com/myprinter/app/network/PwgRasterEncoder.kt` — Spec-compliant PWG 5102.4 (`image/pwg-raster`, `"RaS2"` header + 1796-byte page header + PackBits RLE scanlines). Essential for consumer inkjets like HP DeskJet 2700 that reject raw `application/pdf` over IPP.
- `app/src/main/java/com/myprinter/app/network/EsclScannerClient.kt` — True first-response `:80`/`:8080`/`:443` `/eSCL/ScannerCapabilities` channel racer with `ConcurrentHashMap` caching, `<pwg:Intent>` / `<scan:CompressionFactor>` hardware clarity negotiation (with baseline XML fallback), continuous multi-page ADF `/NextDocument` streaming, and zero-copy `32 KB` HTTP-to-`64 KB`-buffered-disk JPEG streaming.
- `app/src/main/java/com/myprinter/app/pdf/HighResPdfWriter.kt` — Direct ISO 32000-1 (`/DCTDecode`) PDF 1.4 writer that embeds `600 DPI` (`4962 × 7014 px`, `34.8 MP` / 8K+) JPEG streams losslessly with PDF matrix rotation and `3 Tr` invisible selectable OCR text.
- `app/src/main/java/com/myprinter/app/network/HpLedmClient.kt` — Parallel LEDM/IoMgmt XML parser, internal hardware report launcher, and `/Jobs/JobList` pool inspector/canceler.

## Workflow for Adding or Debugging Printer Capabilities

1. **Probe Live Printer Endpoints First**:
   When a printer is reachable on the LAN, inspect its live XML/IPP responses instead of guessing tag names by running [probe_printer.ps1](./scripts/probe_printer.ps1):
   ```powershell
   powershell -ExecutionPolicy Bypass -File .agents/skills/myprinter-lan-protocols/scripts/probe_printer.ps1 -PrinterIp 192.168.100.15 -OutputFile build/printer_probe.txt
   ```
2. **Maintain Connection Pooling & Parallelism**:
   - Always obtain HTTP clients via `WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs, readTimeoutMs)` so calls reuse `sharedPool` and stay bound to the Wi-Fi interface even when mobile data is active.
   - Run independent status/capability endpoints concurrently with `coroutineScope { async { ... } }`.
3. **Default Print & Scan Preferences and Live Progressive Preview**:
   - Default preferences across entities, ViewModel states, and protocol clients are **Paper Size `A4` (`iso_a4_210x297mm` / `ScanPaperSize.A4`)**, **Print Quality `Best` (`quality = 5`, `300 DPI` raster)**, and **Scanner Resolution `600 DPI`**. Keep `120_000L` `readTimeoutMs` on eSCL `/NextDocument` so full-page `600 DPI` CIS flatbed scans never time out.
   - Stream `/NextDocument` directly to `FileOutputStream` (`8 KB` non-blocking socket reads) while `ProgressiveScanDecoder` decodes partial Baseline Sequential JPEG strips on `Dispatchers.Default` (~110 ms cadence) so the UI reveals the scanned document continuously without stalling the printer's TCP window.
4. **Dual-Path Print Pool Cancellation**:
   - When canceling jobs (`PrinterRepository.cancelPrinterPoolJob`), always abort any in-flight local `OkHttp` call (`ippClient.abortActiveTransfer()`), send IPP `Cancel-Job` (`0x0008`), **and** send `PUT /Jobs/JobList/{id}` (`<j:JobState>Canceled</j:JobState>`) for HP LEDM jobs.

## Common Mistakes to Avoid

- **Root `<dd:Revision>` vs. Firmware `<dd:Revision>`**: In HP's `ProductConfigDyn.xml`, the root `<dd:Version><dd:Revision>` is the schema revision (e.g., `SVN-IPG-LEDM.690`). Only `<dd:Revision>` nested inside `<ProductInformation>` holds the actual firmware version (e.g., `TCP1FN2550DR`).
- **Hex-Encoded Wi-Fi SSIDs**: HP `/IoMgmt/Adapters` often returns `<wifi:SSID>` as hexadecimal UTF-8 bytes (e.g., `53616d75726169` -> `"Samurai"`). Always run through `decodeHexOrPlainSsid()`.
- **Cleartext & Self-Signed LAN TLS**: Never remove `cleartextTrafficPermitted="true"` from `res/xml/network_security_config.xml`, and keep LAN-scoped self-signed certificate trust restricted strictly to `WifiNetworkHelper.isLanHost(hostname)`.
