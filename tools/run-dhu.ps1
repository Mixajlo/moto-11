<#
.SYNOPSIS
  Starts Google's Android Auto Desktop Head Unit (DHU) on the PC, so the moto-11 app can be
  tested on a "car screen" in a window before it goes on the Venbas.

.DESCRIPTION
  Needs, once:
    - Android Studio with the SDK; in SDK Manager > SDK Tools tick
      "Android Auto Desktop Head Unit Emulator".
    - On the phone: USB debugging on; Android Auto developer settings (Android Auto settings,
      tap "Version" 10 times), then the three-dot menu > "Start head unit server".
  Then plug the phone in by USB and run this. The phone's Android Auto appears in a PC window.

.EXAMPLE
  .\tools\run-dhu.ps1
  .\tools\run-dhu.ps1 -Sdk D:\Android\Sdk
#>
param(
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)

$ErrorActionPreference = 'Stop'

$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$dhu = Join-Path $Sdk 'extras\google\auto\desktop-head-unit.exe'

if (-not (Test-Path $adb)) {
    Write-Host "adb not found at $adb. Install Android Studio (SDK Platform-Tools) or pass -Sdk <path>." -ForegroundColor Yellow
    exit 1
}
if (-not (Test-Path $dhu)) {
    Write-Host "DHU not found at $dhu." -ForegroundColor Yellow
    Write-Host "Android Studio > Tools > SDK Manager > SDK Tools > tick 'Android Auto Desktop Head Unit Emulator'."
    exit 1
}

Write-Host '[1/3] Phones seen by adb:'
& $adb devices
$devices = (& $adb devices) | Select-String -Pattern "`tdevice$"
if (-not $devices) {
    Write-Host 'No phone in "device" state. Check the USB cable, USB debugging, and accept the RSA prompt on the phone.' -ForegroundColor Yellow
    exit 1
}

Write-Host '[2/3] Forwarding tcp:5277 to the phone head unit server'
& $adb forward tcp:5277 tcp:5277

Write-Host '[3/3] Starting the Desktop Head Unit in its own window (close it to stop)'
Write-Host 'If it cannot connect: on the phone, Android Auto > three-dot menu > "Start head unit server".'
# Own console window: the DHU has an interactive '>' prompt and quits when its input closes.
try {
    Start-Process -FilePath $dhu -WorkingDirectory (Split-Path $dhu) -Wait
}
finally {
    # The forward may already be gone (phone unplugged / adb restarted): ignore that.
    $ErrorActionPreference = 'Continue'
    & $adb forward --remove tcp:5277 2>&1 | Out-Null
}
exit 0   # the DHU window was closed normally; a failed forward cleanup is not an error
