# Builds the client add-on: .\build.ps1 -Out <folder>  (the version is in res\META-INF\neoforge.mods.toml). Needs the test client in tools\clienttest.
param([Parameter(Mandatory)][string]$Out)
$root = (Get-Item "$PSScriptRoot\..\..").FullName; $t = "$env:TEMP\acecraft-client-build"; $jb = "$root\tools\jdk25\bin"
$version = [regex]::Match([IO.File]::ReadAllText("$PSScriptRoot\res\META-INF\neoforge.mods.toml"), '(?m)^version="(.+?)"').Groups[1].Value
if (Test-Path $t) { Remove-Item $t -Recurse -Force }; New-Item -ItemType Directory "$t\o" | Out-Null
$libs = Get-ChildItem "$root\tools\gradle-home2\caches\modules-2\files-2.1" -Recurse -Filter *.jar | Where-Object { $_.Name -notmatch 'sources|javadoc|natives|26\.4\.1\.3|26\.4\.1\.7' } | ForEach-Object FullName
$cp = (@("$root\tools\clienttest\build\moddev\artifacts\minecraft-patched-26.4.1.7-beta.jar", (Get-ChildItem "$root\tools\gradle-home2" -Recurse -Filter 'neoforge-26.4.1.7-beta-universal.jar' | Select-Object -First 1).FullName) + $libs) -join ';'
[IO.File]::WriteAllText("$t\cp.txt", '-cp "' + $cp.Replace('\', '/') + '"')
[IO.File]::WriteAllLines("$t\src.txt", (Get-ChildItem $PSScriptRoot\src -Recurse -Filter *.java | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }))
& "$jb\javac.exe" "@$t\cp.txt" -nowarn -proc:none -implicit:none -sourcepath "$PSScriptRoot\stubs" -d "$t\o" "@$t\src.txt"; if ($LASTEXITCODE) { 'JAVAC FAILED'; exit 1 }
$jar = Join-Path (Resolve-Path $Out) "acecraft-client-tweaks-$version.jar"
& "$jb\jar.exe" --create --file $jar -C "$t\o" . -C "$PSScriptRoot\res" .; Remove-Item $t -Recurse -Force
"built $jar, $((Get-Item $jar).Length) bytes"
