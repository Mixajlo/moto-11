<#
.SYNOPSIS
  Renders the HTML design mockups in app\design\<folder>\*.html to PNG with Edge in headless mode,
  so layout ideas can be compared as pictures before any app code is written.

.DESCRIPTION
  Each mockup is drawn at -Width x -Height CSS pixels (default 1280 x 800 = a landscape tablet in
  dp) at -Scale device pixels per CSS pixel. PNGs go next to the HTML files (same name, .png).
  -Open shows them in the default image viewer afterwards.

.EXAMPLE
  .\tools\render-mockups.ps1                              # app\design\tablet-mockups, 1280 x 800
  .\tools\render-mockups.ps1 -Open
  .\tools\render-mockups.ps1 -Folder phone-mockups -Width 412 -Height 915
#>
param(
    [string]$Folder = 'tablet-mockups',
    [int]$Width = 1280,
    [int]$Height = 800,
    [double]$Scale = 1.5,
    [switch]$Open
)

$ErrorActionPreference = 'Stop'
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
          "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $edge) { Write-Host 'Microsoft Edge not found.' -ForegroundColor Yellow; exit 1 }

$dir = Join-Path $PSScriptRoot "..\app\design\$Folder" | Resolve-Path
$pngs = @()
foreach ($html in Get-ChildItem $dir -Filter *.html) {
    $png = [IO.Path]::ChangeExtension($html.FullName, '.png')
    $url = ([Uri]$html.FullName).AbsoluteUri
    $args = @('--headless=new', '--disable-gpu', '--hide-scrollbars', "--window-size=$Width,$Height",
              "--force-device-scale-factor=$Scale", '--virtual-time-budget=2000', "--screenshot=$png", $url)
    $p = Start-Process -FilePath $edge -ArgumentList $args -Wait -PassThru -WindowStyle Hidden
    if (Test-Path $png) { Write-Host "[ok] $png"; $pngs += $png } else { Write-Host "[fail] $($html.Name) (exit $($p.ExitCode))" -ForegroundColor Red }
}
if ($Open) { $pngs | ForEach-Object { Start-Process $_ } }
