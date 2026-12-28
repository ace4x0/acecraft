@echo off
title Acecraft setup
rem Ace fills this in on the copy sent to friends. Left empty, setup asks for the address.
set "ACEADDRESS="
set "ACESETUP=%~f0"
rem Lets Windows PowerShell find its own modules when this is started from PowerShell 7.
set "PSModulePath="
powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:ACESETUP); $i=$s.IndexOf('#'+'PSBEGIN'); & ([scriptblock]::Create($s.Substring($i)))"
exit /b
#PSBEGIN
# Installs Prism Launcher (portable) with the Acecraft pack. Everything lives in one folder.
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

$raw      = 'https://raw.githubusercontent.com/ace4x0/acecraft/main/installer'
$prismUrl = 'https://github.com/PrismLauncher/PrismLauncher/releases/download/12.0.0/PrismLauncher-Windows-MSVC-Portable-12.0.0.zip'
$prismSha = '459D5165552873AD2A1CB07525B88A230FE317902FBCD0C8DC4B67E5321296EB'
$dir      = Join-Path $env:LOCALAPPDATA 'Acecraft'
$exe      = Join-Path $dir 'prismlauncher.exe'
$menu     = Join-Path ([Environment]::GetFolderPath('Programs')) 'Acecraft'
$desktop  = Join-Path ([Environment]::GetFolderPath('Desktop')) 'Acecraft.lnk'
$regKey   = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\Acecraft'

function New-Shortcut($path, $target, $arguments = '') {
    $s = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
    $s.TargetPath = $target
    $s.Arguments = $arguments
    $s.WorkingDirectory = $dir
    $s.IconLocation = "$exe,0"
    $s.Save()
}

# The address is asked for, not stored here, because this file is public.
function Read-Address {
    if ($env:ACEADDRESS) { return $env:ACEADDRESS }
    Write-Host 'Paste the server address from Ace''s message, then press Enter.'
    while ($true) {
        $a = ([string](Read-Host 'Server address')).Trim(" `t`'`"``".ToCharArray())
        if ($a -eq '' -or $a -match '^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?(:\d{1,5})?$') { return $a }
        Write-Host 'That does not look like a server address. Try again, or just press Enter to skip.' -ForegroundColor Yellow
    }
}
# "Acecraft" starts the game and joins the server. "Acecraft Launcher" opens the launcher for settings and accounts.
function Add-PlayShortcuts($address) {
    $play = '--launch Acecraft'
    if ($address) { $play += " --server $address" }
    New-Item -ItemType Directory -Force $menu | Out-Null
    New-Shortcut $desktop $exe $play
    New-Shortcut (Join-Path $menu 'Acecraft.lnk') $exe $play
    New-Shortcut (Join-Path $menu 'Acecraft Launcher.lnk') $exe
}

# Puts Acecraft first in the game's own server list, so people can rejoin after a disconnect without restarting the game.
# (Joining from the shortcut only adds a hidden entry.) Other servers in the list stay. The file is uncompressed NBT.
function Add-ServerToList($mcDir, $address) {
    if (-not $address) { return }
    $file = Join-Path $mcDir 'servers.dat'
    $latin = [Text.Encoding]::GetEncoding(28591)
    $str = { param($s) [string][char]($s.Length -shr 8) + [char]($s.Length -band 255) + $s }
    $name = [char]8 + (& $str 'name') + (& $str 'Acecraft')
    $ip = [char]8 + (& $str 'ip') + (& $str $address)
    $head = [char]10 + (& $str '') + [char]9 + (& $str 'servers') + [char]10
    $count = 0; $rest = [string][char]0
    if (Test-Path $file) {
        $old = $latin.GetString([IO.File]::ReadAllBytes($file))
        if ($old.Contains($name) -and $old.Contains($ip)) { return }
        if ($old.StartsWith($head, [StringComparison]::Ordinal)) {
            foreach ($c in $old.Substring($head.Length, 4).ToCharArray()) { $count = $count * 256 + [int]$c }
            $rest = $old.Substring($head.Length + 4)
        } elseif ($old.Length -gt 25) { return }   # not a layout we know: leave it alone
        Copy-Item $file "$file.before-acecraft" -Force
    }
    $count++
    $n = -join (24, 16, 8, 0 | ForEach-Object { [char](($count -shr $_) -band 255) })
    [IO.File]::WriteAllBytes($file, $latin.GetBytes($head + $n + $name + $ip + [char]0 + $rest))
}

if (Test-Path $exe) {
    Write-Host 'Acecraft is already installed. This updates its shortcuts and the server list in the game.'
    while (Get-Process javaw -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$dir\*" }) { Read-Host 'Close the game first, then press Enter' | Out-Null }
    $address = Read-Address
    Add-PlayShortcuts $address
    Add-ServerToList "$dir\instances\Acecraft\.minecraft" $address
    Write-Host 'Done. Double-click Acecraft on your desktop to play.' -ForegroundColor Green
    Start-Sleep 6
    exit 0
}

Write-Host 'Welcome to Acecraft setup.'
$address = Read-Address
Write-Host 'Setting up Acecraft. This takes about a minute.'
$tmp = Join-Path $env:TEMP ('acecraft-' + [guid]::NewGuid())
New-Item -ItemType Directory -Force $tmp | Out-Null
try {
    Write-Host '  1 of 3  Downloading the launcher...'
    $zip = Join-Path $tmp 'prism.zip'
    Invoke-WebRequest $prismUrl -OutFile $zip -UseBasicParsing
    if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne $prismSha) { throw 'the launcher download was damaged.' }
    $stage = Join-Path $tmp 'app'
    Expand-Archive $zip $stage

    Write-Host '  2 of 3  Adding the mod pack...'
    $inst = Join-Path $stage 'instances\Acecraft'
    New-Item -ItemType Directory -Force "$inst\.minecraft" | Out-Null
    $files = @{
        'instance/prismlauncher.cfg' = "$stage\prismlauncher.cfg"
        'instance/instance.cfg'      = "$inst\instance.cfg"
        'instance/mmc-pack.json'     = "$inst\mmc-pack.json"
        'instance/packwiz-installer-bootstrap.jar' = "$inst\.minecraft\packwiz-installer-bootstrap.jar"
        'Uninstall.bat'              = "$stage\Uninstall.bat"
    }
    foreach ($f in $files.Keys) { Invoke-WebRequest "$raw/$f" -OutFile $files[$f] -UseBasicParsing }

    # Makes the Launch button join the server too, so the very first launch already does.
    if ($address) { Add-Content "$inst\instance.cfg" "JoinServerOnLaunch=true`r`nJoinServerOnLaunchAddress=$address" -Encoding ASCII }
    Add-ServerToList "$inst\.minecraft" $address

    Write-Host '  3 of 3  Making shortcuts...'
    # prismlauncher.exe is copied last, so a half-finished install is never taken for a finished one.
    New-Item -ItemType Directory -Force $dir | Out-Null
    Get-ChildItem $stage -Force | Where-Object Name -ne 'prismlauncher.exe' | Copy-Item -Destination $dir -Recurse -Force
    Copy-Item "$stage\prismlauncher.exe" $dir -Force
    Add-PlayShortcuts $address
    New-Shortcut (Join-Path $menu 'Uninstall Acecraft.lnk') "$dir\Uninstall.bat"
    New-Item $regKey -Force | Out-Null
    Set-ItemProperty $regKey DisplayName 'Acecraft'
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
Write-Host 'After that, just double-click Acecraft on your desktop.' -ForegroundColor Green
Start-Process $exe -WorkingDirectory $dir
Start-Sleep 6
exit 0
