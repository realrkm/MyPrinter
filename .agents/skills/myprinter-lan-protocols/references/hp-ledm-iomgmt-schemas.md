# HP LEDM & IoMgmt XML Endpoint Reference

Verified against live **HP DeskJet 2700 All-in-One series** firmware (`TCP1FN2550DR`). All endpoints below are served over HTTP port `80` (and HTTPS `443`) on the printer's LAN IP.

## 1. General & Supply Endpoints

| Endpoint | Method | Key Elements | Notes |
| :--- | :--- | :--- | :--- |
| `/DevMgmt/ProductConfigDyn.xml` | `GET` | `MakeAndModel`, `ProductNumber`, `SerialNumber`, `ServiceID`, `ProductInformation/Version/Revision`, `CountryAndRegionName`, `DeviceLanguage` | Only read `<Revision>` when inside `<ProductInformation>`. `CountryAndRegionName` is lowercase English (e.g. `germany`). |
| `/DevMgmt/ConsumableConfigDyn.xml` | `GET` | `ConsumableInfo` -> `ConsumableLabelCode` (`CMY`, `K`, `C`, `M`, `Y`), `ConsumablePercentageLevelRemaining` | Returns integer `0..100` supply levels. |
| `/DevMgmt/ProductStatusDyn.xml` | `GET` | `Status/StatusCategory`, `AlertTable/Alert/ProductStatusAlertID` | Values include `ready`, `trayEmpty` ("Tray Empty or Open"), `doorOpen`, `paperJam`, `inPowerSave`. |
| `/DevMgmt/NetAppsDyn.xml` | `GET` | `DNSSDConfig/ApplicationServiceName`, `DNSSDConfig/DomainName` | Provides exact Bonjour discovery name (e.g. `HP DeskJet 2700 series [1262EC]`). |
| `/IoMgmt/IoConfig.xml` | `GET` | `IoDeviceConfig/Hostname` | Provides network hostname (e.g. `HP1262EC`). |

## 2. Network Adapters (`/IoMgmt/Adapters`)

`GET /IoMgmt/Adapters` returns multiple `<io:Adapter>` nodes distinguished by `<io:IoMgmtResourceType>`:

- **`WifiAdapter` (`Wifi0`)**:
  - `<dd:Power>` (`on` / `off`) -> Wireless radio state
  - `<dd:IsConnected>` (`true` / `false`) -> Wireless connection status
  - `<dd:MacAddress>` -> 12-char hex without colons (e.g. `C018031262EC` -> format as `C0:18:03:12:62:EC`)
  - `<wifi:SSID>` -> Often hex-encoded UTF-8 bytes (e.g. `53616d75726169` = `Samurai`)
- **`AccessPointAdapter` (`Wifi1`)**:
  - Represents **Wi-Fi Direct** (`<dd:Power>off</dd:Power>` or `on`).
- **`EthernetAdapter`** (when present on OfficeJet/LaserJet):
  - `<dd:IsConnected>` (`true` / `false`).

## 3. Printable Internal Hardware Reports

- Capability discovery: `GET /DevMgmt/InternalPrintCap.xml` lists supported `<ipdyn:JobType>` values.
- Trigger report print: `POST /DevMgmt/InternalPrintDyn.xml` (`Content-Type: text/xml; charset=utf-8`):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<ipdyn:InternalPrintDyn xmlns:ipdyn="http://www.hp.com/schemas/imaging/con/ledm/internalprintdyn/2008/03/21">
    <ipdyn:JobType>configurationPage</ipdyn:JobType>
</ipdyn:InternalPrintDyn>
```

Standard report mappings used in `PrinterReportKind`:
- **Printer status report**: `configurationPage`
- **Network Configuration Page**: `networkSummary`
- **PQ Diagnostics Report**: `pqDiagnosticsPage`
- **Wireless Test Report**: `wirelessNetworkPage`
- **Web Access Report**: `webAccessReport`

## 4. Hardware Job Pool & Cancellation (`/Jobs/JobList`)

- Inspect pool: `GET /Jobs/JobList` returns `<j:Job>` entries with `<j:JobUrl>` (e.g. `/Jobs/JobList/8`), `<j:JobCategory>` (`Print`, `Scan`, `Copy`), and `<j:JobState>` (`Processing`, `Pending`, `Blocked`, `Completed`, `Canceled`).
- Cancel active job: `PUT /Jobs/JobList/{id}` (`Content-Type: text/xml; charset=utf-8`):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<j:Job xmlns:j="http://www.hp.com/schemas/imaging/con/ledm/jobs/2009/04/30">
    <j:JobUrl>/Jobs/JobList/8</j:JobUrl>
    <j:JobState>Canceled</j:JobState>
</j:Job>
```
