<#
.SYNOPSIS
  Starts an Android tablet emulator for trying the moto-11 app's TABLET-mode layout on the PC
  (ADR-0023), without a real tablet. Creates the emulator (AVD) the first time.

.DESCRIPTION
  The default profile is close to the target tablet, a Galaxy Tab Active5: 1920 x 1200,
  density 240 (about 800 dp wide), landscape. It uses the newest Google Play x86_64 system
  image found under the SDK.

  The emulator has no Bluetooth link to the ESP, so use the app's DEMO source here; the live
  link is tested on a real tablet.

  Needs, once:
    - Android Studio's SDK with the "Android Emulator" and a Google Play x86_64 system image
      (SDK Manager).
    - On Windows "N" editions: the Media Feature Pack (Settings > Apps > Optional features >
      Add a feature > Media Feature Pack, then restart). Without it the emulator quits at once
      with a missing-DLL error (exit code -1073741515).

  Then install the app on it with:  .\tools\build-app.ps1 -SkipTests -Install -Device emulator

.EXAMPLE
  .\tools\run-tablet-emulator.ps1                     # create if needed, then start
  .\tools\run-tablet-emulator.ps1 -Recreate           # rebuild the AVD config (e.g. new image)
  .\tools\run-tablet-emulator.ps1 -Width 2560 -Height 1600 -Density 320 -Name moto11_tablet_big
#>
param(
    [string]$Name = 'moto11_tablet',
    [int]$Width = 1920,
    [int]$Height = 1200,
    [int]$Density = 240,
    [switch]$Recreate,
    [switch]$ColdBoot,
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)

$ErrorActionPreference = 'Stop'

$emulator = Join-Path $Sdk 'emulator\emulator.exe'
if (-not (Test-Path $emulator)) {
    Write-Host "Emulator not found at $emulator. Android Studio > SDK Manager > SDK Tools > 'Android Emulator'." -ForegroundColor Yellow
    exit 1
}
# Windows N without the Media Feature Pack: the emulator can't load Media Foundation.
if (-not (Test-Path "$env:WINDIR\System32\mfplat.dll")) {
    Write-Host 'mfplat.dll is missing: this looks like Windows "N" without the Media Feature Pack.' -ForegroundColor Yellow
    Write-Host 'Install it: Settings > Apps > Optional features > Add a feature > Media Feature Pack, then restart.'
    Write-Host '(admin PowerShell: DISM /Online /Add-Capability /CapabilityName:Media.MediaFeaturePack~~~~0.0.1.0)'
    exit 1
}

# Newest Google Play x86_64 image, as "system-images\android-NN\google_apis_playstore\x86_64\".
$image = Get-ChildItem (Join-Path $Sdk 'system-images') -Directory -ErrorAction SilentlyContinue |
    ForEach-Object { Join-Path $_.FullName 'google_apis_playstore\x86_64' } |
    Where-Object { Test-Path (Join-Path $_ 'system.img') } |
    Sort-Object { [double](((Split-Path (Split-Path (Split-Path $_)) -Leaf) -replace '^.*android-', '') -replace '[^0-9.]', '') } |
    Select-Object -Last 1
if (-not $image) {
    Write-Host 'No Google Play x86_64 system image found. SDK Manager > SDK Platforms > show package details > tick one.' -ForegroundColor Yellow
    exit 1
}
$apiDir = Split-Path (Split-Path $image) -Parent | Split-Path -Leaf      # android-37.0
$target = $apiDir
$sysdir = "system-images\$apiDir\google_apis_playstore\x86_64\"

$avdRoot = Join-Path $env:USERPROFILE '.android\avd'
$avdDir = Join-Path $avdRoot "$Name.avd"
$avdIni = Join-Path $avdRoot "$Name.ini"

if ($Recreate -or -not (Test-Path (Join-Path $avdDir 'config.ini'))) {
    Write-Host "[avd] creating $Name ($Width x $Height, density $Density, $apiDir)"
    New-Item -ItemType Directory -Force $avdDir | Out-Null
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    [IO.File]::WriteAllText($avdIni, (@(
        'avd.ini.encoding=UTF-8'
        "path=$avdDir"
        "path.rel=avd\$Name.avd"
        "target=$target"
    ) -join "`r`n") + "`r`n", $utf8)
    $cfg = @(
        "AvdId=$Name"
        'PlayStore.enabled=true'
        'abi.type=x86_64'
        "avd.ini.displayname=moto-11 tablet ($Width x $Height)"
        'avd.ini.encoding=UTF-8'
        'disk.dataPartition.size=6G'
        'fastboot.forceColdBoot=no'
        'fastboot.forceFastBoot=yes'
        'hw.accelerometer=yes'
        'hw.audioInput=yes'
        'hw.battery=yes'
        'hw.camera.back=virtualscene'
        'hw.camera.front=emulated'
        'hw.cpu.arch=x86_64'
        'hw.cpu.ncore=4'
        'hw.dPad=no'
        'hw.device.manufacturer=Generic'
        'hw.device.name=moto11_tablet'
        'hw.gps=yes'
        'hw.gpu.enabled=yes'
        'hw.gpu.mode=auto'
        'hw.gyroscope=yes'
        'hw.initialOrientation=landscape'
        'hw.keyboard=yes'
        "hw.lcd.density=$Density"
        "hw.lcd.height=$Height"
        "hw.lcd.width=$Width"
        'hw.mainKeys=no'
        'hw.ramSize=3072'
        'hw.sdCard=no'
        'hw.sensors.light=yes'
        'hw.sensors.magnetic_field=yes'
        'hw.sensors.orientation=yes'
        'hw.sensors.proximity=yes'
        'hw.trackBall=no'
        "image.sysdir.1=$sysdir"
        'runtime.network.latency=none'
        'runtime.network.speed=full'
        'showDeviceFrame=no'
        'skin.dynamic=yes'
        "skin.name=${Width}x${Height}"
        "skin.path=${Width}x${Height}"
        'tag.display=Google Play'
        'tag.id=google_apis_playstore'
        "target=$target"
        'vm.heapSize=384'
    )
    [IO.File]::WriteAllText((Join-Path $avdDir 'config.ini'), ($cfg -join "`r`n") + "`r`n", $utf8)
}

$emuArgs = @('-avd', $Name, '-no-boot-anim')
if ($ColdBoot) { $emuArgs += '-no-snapshot-load' }
Write-Host "[emulator] starting $Name (own window; first boot takes a minute or two)"
Start-Process -FilePath $emulator -ArgumentList $emuArgs -WindowStyle Normal

$adb = Join-Path $Sdk 'platform-tools\adb.exe'
if (Test-Path $adb) {
    Write-Host '[emulator] waiting for Android to finish booting...'
    $ErrorActionPreference = 'Continue'
    $deadline = (Get-Date).AddMinutes(4)
    $booted = $false
    while ((Get-Date) -lt $deadline) {
        $serial = (& $adb devices) | Select-String -Pattern '^(emulator-\d+)\tdevice$' |
            ForEach-Object { $_.Matches[0].Groups[1].Value } | Select-Object -First 1
        if ($serial -and ((& $adb -s $serial shell getprop sys.boot_completed 2>$null) -match '1')) { $booted = $true; break }
        Start-Sleep -Seconds 3
    }
    if ($booted) {
        Write-Host "[emulator] ready as $serial. Install the app: .\tools\build-app.ps1 -SkipTests -Install -Device emulator" -ForegroundColor Green
    } else {
        Write-Host '[emulator] not booted after 4 min; check its window (or run again with -ColdBoot).' -ForegroundColor Yellow
    }
}
