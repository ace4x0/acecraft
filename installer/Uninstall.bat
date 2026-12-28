@echo off
title Uninstall Ace's Minecraft Server
set "ACEUNINST=%~f0"
rem Reads itself first and runs from the Temp folder, so it can delete the folder it lives in.
cd /d "%TEMP%"
rem Lets Windows PowerShell find its own modules when this is started from PowerShell 7.
set "PSModulePath="
powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:ACEUNINST); $i=$s.IndexOf('#'+'PSBEGIN'); & ([scriptblock]::Create($s.Substring($i)))" & exit
#PSBEGIN
$ErrorActionPreference = 'Stop'
trap { Write-Host "Could not finish: $($_.Exception.Message)" -ForegroundColor Yellow; Read-Host 'Press Enter to close'; exit 1 }
$dir     = Join-Path $env:LOCALAPPDATA 'Aces Minecraft Server'
$menu    = Join-Path ([Environment]::GetFolderPath('Programs')) 'Ace''s Minecraft Server'
$desktop = Join-Path ([Environment]::GetFolderPath('Desktop')) 'Ace''s Minecraft Server.lnk'
$regKey  = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\AcesMinecraftServer'

Write-Host 'This removes Ace''s Minecraft Server from this PC, including its settings,'
Write-Host 'screenshots and any single-player worlds made in it. The server world is not affected.'
if ((Read-Host 'Type YES to remove it') -ne 'YES') { exit 0 }
while (Get-Process prismlauncher, java, javaw -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$dir\*" }) {
    Read-Host 'Close Minecraft and the launcher, then press Enter'
}
foreach ($p in $dir, $menu, $desktop, $regKey) {
    if (Test-Path $p) { Remove-Item $p -Recurse -Force }
}
Write-Host 'Removed.' -ForegroundColor Green
Start-Sleep 3
exit 0
