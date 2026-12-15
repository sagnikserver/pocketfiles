<#
.SYNOPSIS
Builds a signed v1 (versionCode 1) and signed v2 (versionCode 2) release APK pair
plus a matching version.json so you can test an in-place signed update on your phone
and verify that app settings and remembered folders survive.

No passwords or keys are stored in this script or committed to Git.
#>
param(
    [string]$KeystorePath = "local-signing\pocketfiles-release.jks",
    [string]$KeyAlias = "pocketfiles",
    [string]$GitHubRepo = ""
)

$ErrorActionPreference = "Stop"

$JavaHome = "E:\Program Files\Android Studio\jbr"
if (Test-Path $JavaHome) {
    $env:JAVA_HOME = $JavaHome
}

$Keytool = Join-Path $env:JAVA_HOME "bin\keytool.exe"
$Apksigner = "E:\steam\build-tools\36.0.0\apksigner.bat"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

try {
    $FullKeystore = Join-Path $ProjectRoot $KeystorePath
    $OutDir = Join-Path $ProjectRoot "local-signing\v1-v2-test"
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $FullKeystore) | Out-Null
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

    if (-not (Test-Path $FullKeystore)) {
        Write-Host "Keystore not found at $FullKeystore. Creating a new release keystore..."
        & $Keytool -genkeypair -v `
            -keystore $FullKeystore `
            -keyalg RSA -keysize 4096 -validity 10000 `
            -alias $KeyAlias
        if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
    }

    $secPass = Read-Host -Prompt "Enter keystore/key password for $KeyAlias" -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secPass)
    $plainPass = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)

    $env:ANDROID_KEYSTORE_PATH = $FullKeystore
    $env:ANDROID_KEYSTORE_PASSWORD = $plainPass
    $env:ANDROID_KEY_ALIAS = $KeyAlias
    $env:ANDROID_KEY_PASSWORD = $plainPass

    Write-Host "`nBuilding signed v1.0.0 (versionCode=1)..."
    & .\gradlew.bat assembleRelease -PversionCode=1 -PversionName=1.0.0 --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "v1 assembleRelease failed" }
    $v1Src = Get-ChildItem "app\build\outputs\apk\release\*.apk" | Select-Object -First 1
    $v1Dest = Join-Path $OutDir "pocketfiles-v1.0.0-release.apk"
    Copy-Item $v1Src.FullName $v1Dest -Force

    Write-Host "`nBuilding signed v1.1.0 (versionCode=2)..."
    & .\gradlew.bat assembleRelease -PversionCode=2 -PversionName=1.1.0 --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "v2 assembleRelease failed" }
    $v2Src = Get-ChildItem "app\build\outputs\apk\release\*.apk" | Select-Object -First 1
    $v2Dest = Join-Path $OutDir "pocketfiles-v1.1.0-release.apk"
    Copy-Item $v2Src.FullName $v2Dest -Force

    if (Test-Path $Apksigner) {
        Write-Host "`nVerifying signatures with apksigner:"
        & $Apksigner verify --print-certs $v1Dest
        & $Apksigner verify --print-certs $v2Dest
    }

    $sha256 = (Get-FileHash -Path $v2Dest -Algorithm SHA256).Hash.ToLowerInvariant()
    $sizeBytes = (Get-Item $v2Dest).Length
    $repoSlug = if ([string]::IsNullOrWhiteSpace($GitHubRepo)) { "OWNER/REPO" } else { $GitHubRepo.Trim() }

    $manifest = [ordered]@{
        packageName = "com.pocketfiles.explorer"
        versionCode = 2
        versionName = "1.1.0"
        apkName = "pocketfiles-v1.1.0-release.apk"
        apkUrl = "https://github.com/$repoSlug/releases/download/v1.1.0/pocketfiles-v1.1.0-release.apk"
        apkSha256 = $sha256
        apkSizeBytes = $sizeBytes
        releaseNotes = "v1.1.0 test update: verifies settings and remembered folders survive."
    } | ConvertTo-Json -Depth 3

    $manifestPath = Join-Path $OutDir "version.json"
    Set-Content -Path $manifestPath -Value $manifest -Encoding UTF8

    Write-Host "`nDone! Test artifacts created in: $OutDir"
    Write-Host " - v1 APK: $v1Dest"
    Write-Host " - v2 APK: $v2Dest"
    Write-Host " - v2 manifest: $manifestPath"
}
finally {
    $env:ANDROID_KEYSTORE_PATH = $null
    $env:ANDROID_KEYSTORE_PASSWORD = $null
    $env:ANDROID_KEY_ALIAS = $null
    $env:ANDROID_KEY_PASSWORD = $null
    Pop-Location
}
