param(
    [Parameter(Mandatory = $true)]
    [string]$PrinterIp,

    [Parameter(Mandatory = $true)]
    [string]$OutputFile
)

$endpoints = @(
    "http://$PrinterIp/DevMgmt/ProductConfigDyn.xml",
    "http://$PrinterIp/DevMgmt/ConsumableConfigDyn.xml",
    "http://$PrinterIp/DevMgmt/ProductStatusDyn.xml",
    "http://$PrinterIp/DevMgmt/NetAppsDyn.xml",
    "http://$PrinterIp/DevMgmt/InternalPrintCap.xml",
    "http://$PrinterIp/IoMgmt/IoConfig.xml",
    "http://$PrinterIp/IoMgmt/Adapters",
    "http://$PrinterIp/Jobs/JobList",
    "http://$PrinterIp:80/eSCL/ScannerCapabilities",
    "http://$PrinterIp:8080/eSCL/ScannerCapabilities"
)

$outDir = Split-Path -Parent $OutputFile
if ($outDir -and -not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
}

$lines = New-Object System.Collections.Generic.List[string]
foreach ($url in $endpoints) {
    $lines.Add("=== $url ===")
    try {
        $resp = Invoke-WebRequest -Uri $url -TimeoutSec 3 -UseBasicParsing
        $lines.Add($resp.Content)
    } catch {
        $lines.Add("ERROR: $($_.Exception.Message)")
    }
    $lines.Add("")
}

$lines | Set-Content -Path $OutputFile -Encoding UTF8
Write-Output "Success! Printer probe written to: $OutputFile"
