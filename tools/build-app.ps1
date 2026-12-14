<#
.SYNOPSIS
  Builds the moto-11 Android app (app/, module mobile/) from the command line, runs its unit
  tests, and optionally installs it on the phone over adb. No Android Studio window needed.

.DESCRIPTION
  Uses the Gradle version named in app\gradle\wrapper\gradle-wrapper.properties, as already
  downloaded by Android Studio (~\.gradle\wrapper\dists), and a JBR 17/21. The project has no
  gradlew, so this stands in for it.

  -Release   builds the signed Play bundle (AAB) with the upload key: asks for the key password
             (never stored), key file -KeyStore (default ~\.moto11\upload-key.jks, outside the
             repo). Output: app\mobile\build\outputs\bundle\release\mobile-release.aab.
  -NewKey    creates that upload key once with keytool (asks for a password and your name).
             BACK UP the .jks file and the password: without them you can't update the app
             (Play App Signing can reset a lost upload key, but only through Google support).

.EXAMPLE
  .\tools\build-app.ps1               # unit tests + debug APK
  .\tools\build-app.ps1 -Install      # ... and install + start it on the USB-connected phone
  .\tools\build-app.ps1 -SkipTests -Install
  .\tools\build-app.ps1 -NewKey       # once: create the Play upload key
  .\tools\build-app.ps1 -Release      # unit tests + signed AAB for Play
#>
param(
    [switch]$Install,
    [switch]$SkipTests,
    [switch]$Release,
    [switch]$NewKey,
    [string]$KeyStore = "$env:USERPROFILE\.moto11\upload-key.jks",
    # Which adb device to install on when several are attached: 'emulator' (first emulator),
    # 'usb' (first USB device), or an adb serial. Empty = the only one attached.
    [string]$Device = '',
    [string]$Studio = 'C:\Program Files\Android\Android Studio',
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)

$ErrorActionPreference = 'Stop'
$appDir = Join-Path $PSScriptRoot '..\app' | Resolve-Path

$wrapperProps = Join-Path $appDir 'gradle\wrapper\gradle-wrapper.properties'
$gradleDist = (Select-String -Path $wrapperProps -Pattern 'distributions/(gradle-[^/]+-bin)\.zip').Matches[0].Groups[1].Value
$gradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\$gradleDist" -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $gradle) {
    Write-Host "$gradleDist not found. Open app/ once in Android Studio so it downloads Gradle, then retry." -ForegroundColor Yellow
    exit 1
}
# Use the same Java as Android Studio's Gradle for this project (Gradle 8.9 can't run on
# Java 25, which newer Studio versions bundle): app\.gradle\config.properties java.home,
# else a JBR 17/21 under ~\.jdks, else Studio's own jbr.
$jbr = $null
$cfg = Join-Path $appDir '.gradle\config.properties'
if (Test-Path $cfg) {
    $line = Select-String -Path $cfg -Pattern '^java\.home=(.+)$' | Select-Object -First 1
    if ($line) { $jbr = $line.Matches[0].Groups[1].Value -replace '\\:', ':' -replace '\\\\', '\' }
}
if (-not $jbr -or -not (Test-Path (Join-Path $jbr 'bin\java.exe'))) {
    $jbr = Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '^(jbr|jdk)-?(17|21)' } | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $jbr) { $jbr = Join-Path $Studio 'jbr' }
if (-not (Test-Path (Join-Path $jbr 'bin\java.exe'))) {
    Write-Host "No Java for Gradle found (tried $jbr). Open app/ once in Android Studio." -ForegroundColor Yellow
    exit 1
}
Write-Host "[build] Java: $jbr"
$env:JAVA_HOME = $jbr

if ($NewKey) {
    $keytool = Join-Path $jbr 'bin\keytool.exe'
    if (Test-Path $KeyStore) { Write-Host "$KeyStore already exists; not overwriting it." -ForegroundColor Yellow; exit 1 }
    New-Item -ItemType Directory -Force (Split-Path $KeyStore) | Out-Null
    Write-Host "[key] Creating the Play upload key in $KeyStore (alias 'upload', RSA 4096, 30 years)."
    Write-Host '[key] keytool asks for a password (twice) and your name; the rest can be left empty.'
    & $keytool -genkeypair -v -storetype PKCS12 -keystore $KeyStore -alias upload -keyalg RSA -keysize 4096 -validity 10950
    if ($LASTEXITCODE -ne 0) { Write-Host 'keytool failed.' -ForegroundColor Red; exit 1 }
    Write-Host "[key] Done. BACK UP $KeyStore and its password (e.g. a password manager + a USB stick)." -ForegroundColor Green
    exit 0
}

if ($Release) {
    if ($Install) { Write-Host '-Release makes an AAB for Play; it cannot be installed with adb. Drop -Install.' -ForegroundColor Yellow; exit 1 }
    if (-not (Test-Path $KeyStore)) {
        Write-Host "No upload key at $KeyStore. Create it once with: .\tools\build-app.ps1 -NewKey" -ForegroundColor Yellow
        exit 1
    }
    $sec = Read-Host -AsSecureString "Password for $KeyStore"
    $env:MOTO11_UPLOAD_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
    $env:MOTO11_UPLOAD_STORE = $KeyStore
}

$tasks = @()
if (-not $SkipTests) { $tasks += ':mobile:testDebugUnitTest' }
$tasks += $(if ($Release) { ':mobile:bundleRelease' } else { ':mobile:assembleDebug' })

Write-Host "[build] $($tasks -join ' ')"
Push-Location $appDir
try {
    # Gradle/Java print warnings on stderr; PowerShell 5.1 would treat them as errors.
    $ErrorActionPreference = 'Continue'
    & $gradle --console=plain @tasks 2>&1 | ForEach-Object { "$_" }
    $ErrorActionPreference = 'Stop'
    if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED' -ForegroundColor Red; exit $LASTEXITCODE }
}
finally {
    Pop-Location
    Remove-Item Env:MOTO11_UPLOAD_PASSWORD, Env:MOTO11_UPLOAD_STORE -ErrorAction SilentlyContinue
}

if ($Release) {
    $aab = Join-Path $appDir 'mobile\build\outputs\bundle\release\mobile-release.aab'
    Write-Host "[build] OK: $aab  (upload this in Play Console > Testing > Internal testing)"
    exit 0
}
$apk = Join-Path $appDir 'mobile\build\outputs\apk\debug\mobile-debug.apk'
Write-Host "[build] OK: $apk"

if ($Install) {
    $adb = Join-Path $Sdk 'platform-tools\adb.exe'
    if (-not (Test-Path $adb)) { Write-Host "adb not found at $adb" -ForegroundColor Yellow; exit 1 }
    $ErrorActionPreference = 'Continue'   # adb reports progress on stderr
    $serials = @((& $adb devices) | Select-String -Pattern "^(\S+)	device$" | ForEach-Object { $_.Matches[0].Groups[1].Value })
    $target = switch ($Device) {
        ''         { if ($serials.Count -eq 1) { $serials[0] } else { $null } }
        'emulator' { $serials | Where-Object { $_ -like 'emulator-*' } | Select-Object -First 1 }
        'usb'      { $serials | Where-Object { $_ -notlike 'emulator-*' } | Select-Object -First 1 }
        default    { if ($serials -contains $Device) { $Device } else { $null } }
    }
    if (-not $target) {
        Write-Host "No device to install on (attached: $($serials -join ', '); -Device '$Device')." -ForegroundColor Red
        Write-Host 'With several attached, pass -Device emulator / usb / <serial>.'
        exit 1
    }
    Write-Host "[install] adb -s $target install -r"
    & $adb -s $target install -r $apk 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) {
        # MIUI/Xiaomi: the first try can fail while the phone shows "Install via USB?"; accept it and rerun.
        Write-Host 'INSTALL FAILED (phone connected? USB debugging on? accept the prompt on the phone and rerun)' -ForegroundColor Red
        exit 1
    }
    & $adb -s $target shell am start -n io.github.mixajlo.moto11/.MainActivity | Out-Null
    Write-Host "[install] started moto-11 on $target"
}
exit 0
