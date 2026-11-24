param(
    [switch]$SkipInstall
)

$ErrorActionPreference = "Stop"
$projectRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..\..\..")
Set-Location $projectRoot

if (Test-Path "C:\Program Files\Java\jdk-17") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
}

Write-Output "Running unit tests and assembling debug APK in $projectRoot..."
& .\gradlew.bat testDebugUnitTest assembleDebug
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

$apkPath = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk"
$apkItem = Get-Item $apkPath
Write-Output "Built APK: $($apkItem.FullName) ($([math]::Round($apkItem.Length / 1MB, 2)) MB)"

if (-not $SkipInstall) {
    $adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $adb) {
        $devLines = & $adb devices | Select-String -Pattern "\tdevice$"
        if ($devLines) {
            $serial = ($devLines[0].ToString() -split "\s+")[0]
            Write-Output "Installing onto connected device $serial..."
            & $adb -s $serial logcat -c
            $prevEap = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            $installOut = & $adb -s $serial install -r $apkItem.FullName 2>&1
            $installCode = $LASTEXITCODE
            $ErrorActionPreference = $prevEap
            Write-Output $installOut
            if ($installCode -ne 0 -and ($installOut -join "`n") -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
                Write-Output "Signature mismatch with existing install; reinstalling cleanly..."
                & $adb -s $serial uninstall com.myprinter.app
                & $adb -s $serial install $apkItem.FullName
                if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
            } elseif ($installCode -ne 0) {
                exit $installCode
            }
            & $adb -s $serial shell am start -n com.myprinter.app/.MainActivity
            Start-Sleep -Seconds 3
            $crashes = & $adb -s $serial logcat -d AndroidRuntime:E *:S
            Write-Output "Runtime crash check output:"
            Write-Output $crashes
        } else {
            Write-Output "No authorized USB Android device attached; skipped adb install."
        }
    }
}
