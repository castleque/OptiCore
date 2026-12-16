<#
  Tries dist\OptiCore-<version>-windows-x64-setup.exe on this machine: installs it without questions,
  checks that OptiCore.exe and the Start menu and desktop shortcuts are there, starts OptiCore for a few
  seconds, then uninstalls it and checks it is gone. Meant for a throwaway CI runner.
#>
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$setup = Get-ChildItem (Join-Path $root 'dist') -Filter '*-setup.exe' | Select-Object -First 1
if (-not $setup) { throw 'No installer in dist' }
Write-Host "> install $($setup.Name)"
$p = Start-Process $setup.FullName -ArgumentList '/quiet' -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "installer exit code $($p.ExitCode)" }

$exe = Join-Path $env:LOCALAPPDATA 'OptiCore\OptiCore.exe'
if (-not (Test-Path $exe)) {
    $exe = Get-ChildItem $env:LOCALAPPDATA, $env:ProgramFiles -Filter OptiCore.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $exe) { throw 'OptiCore.exe is not installed' }
Write-Host "[ OK ] installed: $exe"
if (-not (Test-Path (Join-Path (Split-Path $exe) 'runtime'))) { throw 'no own Java runtime next to OptiCore.exe' }

$desktop = [Environment]::GetFolderPath('Desktop')
$menu = [Environment]::GetFolderPath('Programs')
$links = @(Get-ChildItem $desktop, $menu -Filter 'OptiCore*.lnk' -Recurse -ErrorAction SilentlyContinue)
$links | ForEach-Object { Write-Host "  shortcut: $($_.FullName)" }
if (-not ($links | Where-Object { $_.FullName.StartsWith($desktop) })) { throw 'no desktop shortcut' }
if (-not ($links | Where-Object { $_.FullName.StartsWith($menu) })) { throw 'no Start menu shortcut' }
Write-Host '[ OK ] shortcuts'

$run = Start-Process $exe -PassThru
Start-Sleep -Seconds 15
if ($run.HasExited) { throw "OptiCore closed by itself, exit code $($run.ExitCode)" }
Write-Host '[ OK ] OptiCore runs'
Stop-Process -Id $run.Id -Force
Start-Sleep -Seconds 2

$entry = Get-ChildItem 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall' |
    Get-ItemProperty | Where-Object { $_.DisplayName -eq 'OptiCore' } | Select-Object -First 1
if (-not $entry) { throw 'no entry in Installed apps' }
Write-Host "[ OK ] Installed apps: $($entry.DisplayName) $($entry.DisplayVersion)"
$code = $entry.PSChildName
$u = Start-Process msiexec.exe -ArgumentList "/x $code /quiet" -Wait -PassThru
if ($u.ExitCode -ne 0) { throw "uninstall exit code $($u.ExitCode)" }
if (Test-Path $exe) { throw 'OptiCore.exe is still there after removal' }
Write-Host '[ OK ] removed'
