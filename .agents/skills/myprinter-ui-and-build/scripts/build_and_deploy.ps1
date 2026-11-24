param(
    [switch]$SkipInstall
)

$ErrorActionPreference = "Stop"
$projectRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..\..\..")
Set-Location $projectRoot

if (Test-Path "C:\Program Files\Java\jdk-17") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
}

# Ensure a persistent production release signing configuration exists (env vars or gitignored keystore.properties)
$hasEnvSigning = (
    -not [string]::IsNullOrWhiteSpace($env:MYPRINTER_RELEASE_STORE_FILE) -and
    -not [string]::IsNullOrWhiteSpace($env:MYPRINTER_RELEASE_STORE_PASSWORD) -and
    -not [string]::IsNullOrWhiteSpace($env:MYPRINTER_RELEASE_KEY_ALIAS) -and
    -not [string]::IsNullOrWhiteSpace($env:MYPRINTER_RELEASE_KEY_PASSWORD)
)
$keystorePropsPath = Join-Path $projectRoot "keystore.properties"
$keystoreJksPath = Join-Path $projectRoot "myprinter-release.jks"

if (-not $hasEnvSigning -and -not (Test-Path $keystorePropsPath)) {
    Write-Output "Provisioning persistent local production keystore (gitignored) for signed release APK builds..."
    $keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\keytool.exe" } else { "keytool.exe" }
    $rngBytes = New-Object byte[] 24
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($rngBytes)
    $generatedSecret = [Convert]::ToBase64String($rngBytes) -replace '[^a-zA-Z0-9]', 'A'
    $alias = "myprinter"

    if (-not (Test-Path $keystoreJksPath)) {
        & $keytool -genkeypair -v `
            -keystore $keystoreJksPath `
            -storetype PKCS12 `
            -alias $alias `
            -keyalg RSA `
            -keysize 2048 `
            -validity 10000 `
            -storepass $generatedSecret `
            -keypass $generatedSecret `
            -dname "CN=MyPrinter, OU=Mobile, O=MyPrinter, L=Local, ST=Local, C=US"
        if ($LASTEXITCODE -ne 0) {
            throw "Failed generating local release keystore via keytool."
        }
    }

    $propLines = @(
        "storeFile=myprinter-release.jks",
        "storePassword=$generatedSecret",
        "keyAlias=$alias",
        "keyPassword=$generatedSecret"
    )
    [System.IO.File]::WriteAllLines($keystorePropsPath, $propLines, (New-Object System.Text.UTF8Encoding($false)))
}

Write-Output "Running unit tests and assembling signed PRODUCTION (release) APK in $projectRoot..."
& .\gradlew.bat testDebugUnitTest assembleRelease
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

$apkPath = Join-Path $projectRoot "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $apkPath)) {
    throw "Signed production APK was not produced at $apkPath. Verify release signing configuration."
}
$apkItem = Get-Item $apkPath
Write-Output "Built Production APK: $($apkItem.FullName) ($([math]::Round($apkItem.Length / 1MB, 2)) MB)"

if (-not $SkipInstall) {
    $adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $adb) {
        $devLines = & $adb devices | Select-String -Pattern "\tdevice$"
        if ($devLines) {
            $serial = ($devLines[0].ToString() -split "\s+")[0]
            Write-Output "Installing PRODUCTION APK onto connected device $serial..."
            & $adb -s $serial logcat -c
            $prevEap = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            $installOut = & $adb -s $serial install -r $apkItem.FullName 2>&1
            $installCode = $LASTEXITCODE
            $ErrorActionPreference = $prevEap
            Write-Output $installOut
            if ($installCode -ne 0 -and ($installOut -join "`n") -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
                Write-Output "Replacing previous non-matching signature build with signed production APK..."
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
