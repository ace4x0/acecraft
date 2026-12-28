@echo off
title Ace and Friends Minecraft setup
set "AAFSETUP=%~f0"
rem Lets Windows PowerShell find its own modules when this is started from PowerShell 7.
set "PSModulePath="
powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:AAFSETUP); $i=$s.IndexOf('#'+'PSBEGIN'); & ([scriptblock]::Create($s.Substring($i)))"
exit /b
#PSBEGIN
# Installs Prism Launcher (portable) with the Ace and Friends pack. Everything lives in one folder.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
trap {
    Write-Host ''
    Write-Host "Setup did not finish: $($_.Exception.Message)" -ForegroundColor Yellow
    Write-Host 'Check your internet connection and run this again. If it keeps failing, send Ace a picture of this window.'
    Read-Host 'Press Enter to close'
    exit 1
}
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$raw      = 'https://raw.githubusercontent.com/ace4x0/ace-and-friends-minecraft/main/installer'
$prismUrl = 'https://github.com/PrismLauncher/PrismLauncher/releases/download/12.0.0/PrismLauncher-Windows-MSVC-Portable-12.0.0.zip'
$prismSha = '459D5165552873AD2A1CB07525B88A230FE317902FBCD0C8DC4B67E5321296EB'
$dir      = Join-Path $env:LOCALAPPDATA 'Ace and Friends Minecraft'
$exe      = Join-Path $dir 'prismlauncher.exe'
$menu     = Join-Path ([Environment]::GetFolderPath('Programs')) 'Ace and Friends Minecraft'
$desktop  = Join-Path ([Environment]::GetFolderPath('Desktop')) 'Ace and Friends Minecraft.lnk'
$regKey   = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\AceAndFriendsMinecraft'

function New-Shortcut($path, $target) {
    $s = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
    $s.TargetPath = $target
    $s.WorkingDirectory = $dir
    $s.IconLocation = "$exe,0"
    $s.Save()
}

if (Test-Path $exe) {
    Write-Host 'Already installed. Opening it...'
    Start-Process $exe -WorkingDirectory $dir
    exit 0
}

Write-Host 'Setting up Ace and Friends Minecraft. This takes about a minute.'
$tmp = Join-Path $env:TEMP ('aaf-' + [guid]::NewGuid())
New-Item -ItemType Directory -Force $tmp | Out-Null
try {
    Write-Host '  1 of 3  Downloading the launcher...'
    $zip = Join-Path $tmp 'prism.zip'
    Invoke-WebRequest $prismUrl -OutFile $zip -UseBasicParsing
    if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne $prismSha) { throw 'the launcher download was damaged.' }
    $stage = Join-Path $tmp 'app'
    Expand-Archive $zip $stage

    Write-Host '  2 of 3  Adding the mod pack...'
    $inst = Join-Path $stage 'instances\AceAndFriends'
    New-Item -ItemType Directory -Force "$inst\.minecraft" | Out-Null
    $files = @{
        'instance/prismlauncher.cfg' = "$stage\prismlauncher.cfg"
        'instance/instance.cfg'      = "$inst\instance.cfg"
        'instance/mmc-pack.json'     = "$inst\mmc-pack.json"
        'instance/packwiz-installer-bootstrap.jar' = "$inst\.minecraft\packwiz-installer-bootstrap.jar"
        'Uninstall.bat'              = "$stage\Uninstall.bat"
    }
    foreach ($f in $files.Keys) { Invoke-WebRequest "$raw/$f" -OutFile $files[$f] -UseBasicParsing }

    Write-Host '  3 of 3  Making shortcuts...'
    # prismlauncher.exe is copied last, so a half-finished install is never taken for a finished one.
    New-Item -ItemType Directory -Force $dir | Out-Null
    Get-ChildItem $stage -Force | Where-Object Name -ne 'prismlauncher.exe' | Copy-Item -Destination $dir -Recurse -Force
    Copy-Item "$stage\prismlauncher.exe" $dir -Force
    New-Item -ItemType Directory -Force $menu | Out-Null
    New-Shortcut $desktop $exe
    New-Shortcut (Join-Path $menu 'Ace and Friends Minecraft.lnk') $exe
    New-Shortcut (Join-Path $menu 'Uninstall Ace and Friends Minecraft.lnk') "$dir\Uninstall.bat"
    New-Item $regKey -Force | Out-Null
    Set-ItemProperty $regKey DisplayName 'Ace and Friends Minecraft'
    Set-ItemProperty $regKey Publisher 'ace4x0'
    Set-ItemProperty $regKey DisplayIcon "$exe,0"
    Set-ItemProperty $regKey InstallLocation $dir
    Set-ItemProperty $regKey UninstallString "`"$dir\Uninstall.bat`""
    Set-ItemProperty $regKey NoModify 1 -Type DWord
    Set-ItemProperty $regKey NoRepair 1 -Type DWord
} finally {
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host ''
Write-Host 'Done. Sign in with Microsoft, then press Launch. The first launch downloads the mods.' -ForegroundColor Green
Start-Process $exe -WorkingDirectory $dir
Start-Sleep 6
exit 0
