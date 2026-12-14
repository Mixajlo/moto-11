<#
.SYNOPSIS
  Shows the app's Android Auto screen on the PC with Google's Desktop Head Unit (DHU).

.DESCRIPTION
  Needs, on the phone: Android Auto with developer mode on (Android Auto settings -> tap
  "Version" 10x), "Start head unit server" from its overflow menu, and "Unknown sources" on
  (so the sideloaded moto-11 app shows in the launcher). Needs the DHU from the SDK Manager
  (SDK Tools -> Android Auto Desktop Head Unit Emulator).

  Without -Screenshot: forwards port 5277 and starts the DHU (if not running).
  With -Screenshot: saves a PNG of the DHU window to tools/logs/ and prints the path.

.EXAMPLE
  .\tools\run-android-auto.ps1 -Device HE8D5XFMJRD6CUUW
  .\tools\run-android-auto.ps1 -Screenshot
#>
param(
    [string]$Device = "",
    [switch]$Screenshot,
    # Click at x,y in DHU-window pixels (same coordinates as the -Screenshot PNG), e.g. -Tap 636,588
    [int[]]$Tap
)

$ErrorActionPreference = "Stop"
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$adb = "$sdk\platform-tools\adb.exe"
$dhuDir = "$sdk\extras\google\auto"
$logs = Join-Path $PSScriptRoot "logs"
if (-not (Test-Path $logs)) { New-Item -ItemType Directory -Force $logs | Out-Null }

function Get-DhuProcess {
    Get-Process -Name "desktop-head-unit" -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
}

if ($Screenshot -or $Tap) {
    $p = Get-DhuProcess
    if (-not $p) { throw "The DHU is not running. Start it first without -Screenshot / -Tap." }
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
        if ($Tap.Count -ne 2) { throw "-Tap needs x,y" }
        [DhuWin]::SetCursorPos($r.L + $Tap[0], $r.T + $Tap[1]) | Out-Null
        Start-Sleep -Milliseconds 100
        [DhuWin]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)   # left down
        Start-Sleep -Milliseconds 80
        [DhuWin]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)   # left up
        Write-Host "[tap] $($Tap[0]),$($Tap[1])"
        if (-not $Screenshot) { return }
        Start-Sleep -Seconds 2
    }
    $w = $r.R - $r.L; $h = $r.B - $r.T
    $bmp = New-Object System.Drawing.Bitmap $w, $h
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.L, $r.T, 0, 0, $bmp.Size)
    $out = Join-Path $logs ("android-auto-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".png")
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Host "[shot] $out"
    return
}

if (-not (Test-Path "$dhuDir\desktop-head-unit.exe")) {
    throw "DHU not found in $dhuDir. Install it from the SDK Manager (SDK Tools)."
}
$sel = @(); if ($Device) { $sel = @("-s", $Device) }
& $adb @sel forward tcp:5277 tcp:5277 | Out-Null
if (Get-DhuProcess) { Write-Host "[dhu] already running"; return }
Start-Process -FilePath "$dhuDir\desktop-head-unit.exe" -WorkingDirectory $dhuDir
Write-Host "[dhu] started. If it says it can't connect: on the phone, Android Auto ->"
Write-Host "      overflow menu -> Start head unit server, then run this again."
