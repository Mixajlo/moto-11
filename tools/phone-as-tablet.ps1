<#
.SYNOPSIS
  Makes the USB-connected phone pretend to be a tablet (screen size + density override), so the
  moto-11 app's TABLET-mode layout can be tried without a tablet or an emulator. -Reset undoes it.

.DESCRIPTION
  Uses `adb shell wm size` / `wm density`. Apps then see a screen about 800 dp wide (the target
  Galaxy Tab Active5 class) and pick their tablet layouts. Nothing is changed for good: -Reset, or a
  phone reboot on most phones, brings the normal screen back. Everything looks small while it's on.

  -Screenshot saves what the phone shows to tools\logs\phone-<time>.png.

.EXAMPLE
  .\tools\phone-as-tablet.ps1                  # 1200 x 1920 at 240 dpi, then rotate to landscape
  .\tools\phone-as-tablet.ps1 -Screenshot      # just take a screenshot
  .\tools\phone-as-tablet.ps1 -Reset           # back to the phone's own size and density
#>
param(
    [int]$Width = 1200,
    [int]$Height = 1920,
    [int]$Density = 240,
    [switch]$Reset,
    [switch]$Screenshot,
    [string]$Device = '',
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)

$ErrorActionPreference = 'Continue'   # adb writes progress on stderr
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
if (-not (Test-Path $adb)) { Write-Host "adb not found at $adb" -ForegroundColor Yellow; exit 1 }

$serials = @((& $adb devices) | Select-String -Pattern "^(\S+)\tdevice$" | ForEach-Object { $_.Matches[0].Groups[1].Value } |
    Where-Object { $_ -notlike 'emulator-*' })
$target = if ($Device) { $Device } elseif ($serials.Count -ge 1) { $serials[0] } else { $null }
if (-not $target) { Write-Host 'No USB phone attached (USB debugging on?).' -ForegroundColor Red; exit 1 }

if ($Screenshot) {
    $logs = Join-Path $PSScriptRoot 'logs'
    New-Item -ItemType Directory -Force $logs | Out-Null
    $out = Join-Path $logs ("phone-{0}.png" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
    & $adb -s $target shell screencap -p /sdcard/moto11-shot.png | Out-Null
    & $adb -s $target pull /sdcard/moto11-shot.png $out 2>&1 | Out-Null
    & $adb -s $target shell rm /sdcard/moto11-shot.png | Out-Null
    Write-Host "[shot] $out"
    exit 0
}

if ($Reset) {
    & $adb -s $target shell wm size reset
    & $adb -s $target shell wm density reset
    Write-Host "[$target] back to the phone's own screen:" -ForegroundColor Green
} else {
    $res = @(& $adb -s $target shell wm size "${Width}x${Height}" 2>&1) + @(& $adb -s $target shell wm density $Density 2>&1)
    if (($res -join "`n") -match 'SecurityException|WRITE_SECURE_SETTINGS') {
        Write-Host "[$target] the phone refused the change (needs WRITE_SECURE_SETTINGS)." -ForegroundColor Red
        Write-Host 'Xiaomi/Redmi (MIUI/HyperOS): Developer options > turn on "USB debugging (Security settings)"'
        Write-Host '(needs a Mi account signed in, and usually a SIM), then run this again.'
        exit 1
    }
    $dp = [math]::Round([math]::Min($Width, $Height) * 160 / $Density)
    Write-Host "[$target] acting as a tablet: ${Width}x${Height} @ $Density dpi (smallest width $dp dp)." -ForegroundColor Green
    Write-Host 'Turn the phone sideways (auto-rotate on) for landscape. Undo with: .\tools\phone-as-tablet.ps1 -Reset'
}
& $adb -s $target shell wm size
& $adb -s $target shell wm density
