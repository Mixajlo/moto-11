<#
.SYNOPSIS
  Saves a PNG screenshot of one program's window (default: the Android Auto Desktop Head Unit),
  so a screen can be checked or attached without the Snipping Tool.

.DESCRIPTION
  Finds the process's main window, brings it to the front, and copies its rectangle from the
  screen. The window must be visible (not minimised). Prints the path of the PNG.

.EXAMPLE
  .\tools\screenshot-window.ps1                              # DHU -> tools\logs\dhu-<time>.png
  .\tools\screenshot-window.ps1 -Process notepad -Out C:\temp\n.png
#>
param(
    [string]$Process = 'desktop-head-unit',
    [string]$Out
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class Win {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
}
"@

[void][Win]::SetProcessDPIAware()   # real pixels on scaled (125 %/150 %) displays

$p = Get-Process -Name $Process -ErrorAction SilentlyContinue |
    Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
if (-not $p) { Write-Host "No visible window for process '$Process'." -ForegroundColor Yellow; exit 1 }

$h = $p.MainWindowHandle
[void][Win]::ShowWindow($h, 9)        # SW_RESTORE, in case it is minimised
[void][Win]::SetForegroundWindow($h)
Start-Sleep -Milliseconds 400         # let it repaint in front

$r = New-Object Win+RECT
[void][Win]::GetWindowRect($h, [ref]$r)
$w = $r.Right - $r.Left; $hgt = $r.Bottom - $r.Top
if ($w -le 0 -or $hgt -le 0) { Write-Host 'Window has no size (minimised?).' -ForegroundColor Yellow; exit 1 }

if (-not $Out) {
    $dir = Join-Path $PSScriptRoot 'logs'
    New-Item -ItemType Directory -Force $dir | Out-Null
    $Out = Join-Path $dir ("{0}-{1}.png" -f ($Process -replace 'desktop-head-unit', 'dhu'), (Get-Date -Format 'yyyyMMdd-HHmmss'))
}

$bmp = New-Object System.Drawing.Bitmap $w, $hgt
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
Write-Host $Out
