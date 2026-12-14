<#
.SYNOPSIS
  Starts Google's Android Auto Desktop Head Unit (DHU) on the PC, so the moto-11 app can be
  tested on a "car screen" in a window before it goes on the Venbas. Can also screenshot the
  DHU window and click in it.

.DESCRIPTION
  Needs, once:
    - Android Studio with the SDK; in SDK Manager > SDK Tools tick
      "Android Auto Desktop Head Unit Emulator".
    - On the phone: USB debugging on; Android Auto developer settings (Android Auto settings,
      tap "Version" 10 times), then the three-dot menu > "Start head unit server", and in
      Developer settings "Unknown sources" on (so the sideloaded moto-11 app is listed).
  Use a real phone: the emulator images only carry an Android Auto stub.
  Then plug the phone in by USB and run this. The phone's Android Auto appears in a PC window.

  -Device    adb serial, needed when more than one device/emulator is attached.
  -NoWait    start the DHU and return (keeps the port forward), instead of waiting for the
             window to close. Use this when you want -Screenshot / -Tap afterwards.
  -Screenshot  save the DHU window to tools\logs\android-auto-<time>.png.
  -Tap x,y   click at x,y in DHU-window pixels (the same coordinates as the screenshot PNG).
             With -Screenshot too: click, wait 2 s, then screenshot.

.EXAMPLE
  .\tools\run-dhu.ps1
  .\tools\run-dhu.ps1 -Sdk D:\Android\Sdk
  .\tools\run-dhu.ps1 -Device HE8D5XFMJRD6CUUW -NoWait
  .\tools\run-dhu.ps1 -Screenshot
  .\tools\run-dhu.ps1 -Tap 636,588 -Screenshot
#>
param(
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$Device = "",
    [switch]$NoWait,
    [switch]$Screenshot,
    [int[]]$Tap
)

$ErrorActionPreference = 'Stop'

$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$dhu = Join-Path $Sdk 'extras\google\auto\desktop-head-unit.exe'
$logs = Join-Path $PSScriptRoot 'logs'

function Get-DhuProcess {
    Get-Process -Name 'desktop-head-unit' -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
}

# --- Screenshot / tap an already running DHU --------------------------------------------
if ($Screenshot -or $Tap) {
    $p = Get-DhuProcess
    if (-not $p) { Write-Host 'The DHU is not running. Start it first (e.g. -NoWait).' -ForegroundColor Yellow; exit 1 }
    if ($Tap -and $Tap.Count -ne 2) { Write-Host '-Tap needs x,y' -ForegroundColor Yellow; exit 1 }
    Add-Type -AssemblyName System.Drawing
    Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class DhuWin {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L, T, R, B; }
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint x, uint y, uint d, UIntPtr e);
}
"@
    [DhuWin]::SetProcessDPIAware() | Out-Null
    [DhuWin]::SetForegroundWindow($p.MainWindowHandle) | Out-Null
    Start-Sleep -Milliseconds 500
    $r = New-Object DhuWin+RECT
    [DhuWin]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
    if ($Tap) {
        [DhuWin]::SetCursorPos($r.L + $Tap[0], $r.T + $Tap[1]) | Out-Null
        Start-Sleep -Milliseconds 100
        [DhuWin]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)   # left down
        Start-Sleep -Milliseconds 80
        [DhuWin]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)   # left up
        Write-Host "[tap] $($Tap[0]),$($Tap[1])"
        if (-not $Screenshot) { exit 0 }
        Start-Sleep -Seconds 2
    }
    if (-not (Test-Path $logs)) { New-Item -ItemType Directory -Force $logs | Out-Null }
    $w = $r.R - $r.L; $h = $r.B - $r.T
    $bmp = New-Object System.Drawing.Bitmap $w, $h
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.L, $r.T, 0, 0, $bmp.Size)
    $out = Join-Path $logs ('android-auto-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.png')
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Host "[shot] $out"
    exit 0
}

# --- Start the DHU -----------------------------------------------------------------------
if (-not (Test-Path $adb)) {
    Write-Host "adb not found at $adb. Install Android Studio (SDK Platform-Tools) or pass -Sdk <path>." -ForegroundColor Yellow
    exit 1
}
if (-not (Test-Path $dhu)) {
    Write-Host "DHU not found at $dhu." -ForegroundColor Yellow
    Write-Host "Android Studio > Tools > SDK Manager > SDK Tools > tick 'Android Auto Desktop Head Unit Emulator'."
    exit 1
}
if (Get-DhuProcess) { Write-Host 'The DHU is already running.'; exit 0 }

Write-Host '[1/3] Phones seen by adb:'
& $adb devices
$devices = (& $adb devices) | Select-String -Pattern "`tdevice$"
if (-not $devices) {
    Write-Host 'No phone in "device" state. Check the USB cable, USB debugging, and accept the RSA prompt on the phone.' -ForegroundColor Yellow
    exit 1
}
$sel = @()
if ($Device) { $sel = @('-s', $Device) }
elseif (@($devices).Count -gt 1) {
    Write-Host 'More than one device attached: pass -Device <serial> (the phone, not an emulator).' -ForegroundColor Yellow
    exit 1
}

Write-Host '[2/3] Forwarding tcp:5277 to the phone head unit server'
& $adb @sel forward tcp:5277 tcp:5277

Write-Host '[3/3] Starting the Desktop Head Unit in its own window (close it to stop)'
Write-Host 'If it cannot connect: on the phone, Android Auto > three-dot menu > "Start head unit server".'
# Own console window: the DHU has an interactive '>' prompt and quits when its input closes.
if ($NoWait) {
    Start-Process -FilePath $dhu -WorkingDirectory (Split-Path $dhu)
    exit 0
}
try {
    Start-Process -FilePath $dhu -WorkingDirectory (Split-Path $dhu) -Wait
}
finally {
    # The forward may already be gone (phone unplugged / adb restarted): ignore that.
    $ErrorActionPreference = 'Continue'
    & $adb @sel forward --remove tcp:5277 2>&1 | Out-Null
}
exit 0   # the DHU window was closed normally; a failed forward cleanup is not an error
