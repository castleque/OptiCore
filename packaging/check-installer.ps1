<#
  Tries dist\OptiCore-<version>-windows-x64-setup.exe on a throwaway CI runner:
    1. installs 13.5 with the earlier installer (Windows Installer), as many users have it;
    2. installs the new version without questions into a folder with a space and Cyrillic letters;
    3. checks the files, shortcuts, "Installed apps" entry, settings, and that 13.5 was replaced;
    4. starts OptiCore, the wizard and the removal window, each for a few seconds;
    5. refuses a folder with other files;
    6. removes the program and checks it is gone while the data of the user stays.
#>
$ErrorActionPreference = 'Stop'
trap {
    $log = Join-Path $env:TEMP 'OptiCore-setup-error.txt'
    if (Test-Path $log) { Write-Host '--- OptiCore-setup-error.txt'; Get-Content $log -Encoding UTF8 | Write-Host }
    $app = Join-Path $env:APPDATA 'OptiCore\opticore0.log'
    if (Test-Path $app) { Write-Host '--- opticore0.log'; Get-Content $app -Encoding UTF8 -Tail 40 | Write-Host }
    break
}
$root = Split-Path -Parent $PSScriptRoot
$setup = Get-ChildItem (Join-Path $root 'dist') -Filter '*-setup.exe' | Select-Object -First 1
if (-not $setup) { throw 'No installer in dist' }
$key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\OptiCore'
$desktop = [Environment]::GetFolderPath('Desktop')
$menu = Join-Path ([Environment]::GetFolderPath('Programs')) 'OptiCore'
$data = Join-Path $env:APPDATA 'OptiCore'

function Get-OldProduct {
    $msi = New-Object -ComObject WindowsInstaller.Installer
    @($msi.ProductsEx('', '', 7)) | Where-Object { $_.InstallProperty('ProductName') -eq 'OptiCore' }
}

function Wait-Window($title, $seconds) {
    for ($i = 0; $i -lt $seconds; $i++) {
        Start-Sleep 1
        $w = Get-Process | Where-Object { $_.MainWindowTitle -like $title } | Select-Object -First 1
        if ($w) { return $w }
    }
    return $null
}

# 1. the earlier installer
Write-Host '> 13.5 with the earlier installer'
$old = Join-Path $env:RUNNER_TEMP 'old'
gh release download v13.5 -R castleque/OptiCore -p '*-setup.exe' -D $old --clobber
if ($LASTEXITCODE -ne 0) { throw 'cannot download 13.5' }
$p = Start-Process (Get-ChildItem $old -Filter '*-setup.exe' | Select-Object -First 1).FullName -ArgumentList '/quiet' -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "13.5 installer exit code $($p.ExitCode)" }
if (-not (Get-OldProduct)) { throw '13.5 is not installed' }
Write-Host '[ OK ] 13.5 installed'

# 2. the new one. A folder in letters outside the code page of Windows is refused: Java could not start from it.
$ansi = [Text.Encoding]::GetEncoding([Globalization.CultureInfo]::CurrentCulture.TextInfo.ANSICodePage)
$foreign = Join-Path $env:LOCALAPPDATA 'Өңүр программы\OptiCore'
if ($ansi.GetString($ansi.GetBytes($foreign)) -ne $foreign) {
    $p = Start-Process $setup.FullName -ArgumentList '--quiet', "`"--dir=$foreign`"" -Wait -PassThru
    if ($p.ExitCode -ne 4) { throw "a folder Java cannot start from: exit code $($p.ExitCode), 4 expected" }
    if (Test-Path $foreign) { throw 'the refused folder was made' }
    Write-Host "[ OK ] refused: $foreign (code page $($ansi.CodePage))"
}
$dir = Join-Path $env:LOCALAPPDATA 'My Apps\OptiCore'
Write-Host "> install $($setup.Name) into $dir"
$p = Start-Process $setup.FullName -ArgumentList '--quiet', "`"--dir=$dir`"", '--lang=ru', '--theme=white' -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "setup exit code $($p.ExitCode)" }

# 3. what is there
$exe = Join-Path $dir 'OptiCore.exe'
if (-not (Test-Path $exe)) { Write-Host "Installed apps says: $((Get-ItemProperty $key -ErrorAction SilentlyContinue).InstallLocation)"; throw "no $exe" }
if (-not (Test-Path (Join-Path $dir 'runtime'))) { throw 'no own Java runtime' }
Write-Host '[ OK ] files'
foreach ($lnk in (Join-Path $desktop 'OptiCore.lnk'), (Join-Path $menu 'OptiCore.lnk'), (Join-Path $menu 'Удалить OptiCore.lnk')) {
    if (-not (Test-Path $lnk)) { throw "no shortcut $lnk" }
}
# Shell.Application reads Unicode paths; WScript.Shell would show "?" for the Cyrillic folder
$target = (New-Object -ComObject Shell.Application).Namespace($desktop).ParseName('OptiCore.lnk').GetLink.Path
if ($target -ne $exe) { throw "the shortcut points to $target" }
Write-Host '[ OK ] shortcuts'
$entry = Get-ItemProperty $key
if ($entry.InstallLocation -ne $dir) { throw "InstallLocation is $($entry.InstallLocation)" }
if ($entry.UninstallString -notlike "*OptiCore.exe`" --uninstall") { throw "UninstallString is $($entry.UninstallString)" }
Write-Host "[ OK ] Installed apps: $($entry.DisplayName) $($entry.DisplayVersion), $([math]::Round($entry.EstimatedSize / 1024)) MB"
$settings = Get-Content (Join-Path $data 'settings.json') -Raw -Encoding UTF8 | ConvertFrom-Json
if ($settings.ui.language -ne 'ru' -or -not $settings.ui.lightTheme) { throw "settings: $($settings.ui | ConvertTo-Json -Compress)" }
Write-Host '[ OK ] language and theme saved'
if (Get-OldProduct) { throw '13.5 from the earlier installer is still there' }
if (Test-Path (Join-Path $env:LOCALAPPDATA 'OptiCore\OptiCore.exe')) { throw 'files of 13.5 are still there' }
Write-Host '[ OK ] 13.5 replaced'

# 4. the windows
$run = Start-Process $exe -PassThru
Start-Sleep 15
if ($run.HasExited) { throw "OptiCore closed by itself, exit code $($run.ExitCode)" }
Write-Host '[ OK ] OptiCore runs'
$p = Start-Process $setup.FullName -ArgumentList '--quiet', "`"--dir=$dir`"" -Wait -PassThru
if ($p.ExitCode -ne 3) { throw "setup over a running OptiCore: exit code $($p.ExitCode), 3 expected" }
Write-Host '[ OK ] setup waits for OptiCore to close'
Stop-Process -Id $run.Id -Force
Start-Sleep 2

$wizard = Start-Process $setup.FullName -PassThru
$w = Wait-Window '*установка*' 60 # the settings say Russian; the splash is only "OptiCore"
if (-not $w) { throw 'the wizard did not open' }
Write-Host "[ OK ] wizard window: $($w.MainWindowTitle)"
$w | Stop-Process -Force
Start-Sleep 3
if (-not $wizard.HasExited) { $wizard | Stop-Process -Force }

$remover = Start-Process $exe -ArgumentList '--uninstall' -PassThru
$w = Wait-Window '*удаление*' 40
if (-not $w) { throw 'the removal window did not open' }
Write-Host "[ OK ] removal window: $($w.MainWindowTitle)"
$remover | Stop-Process -Force
Start-Sleep 2
if (-not (Test-Path $exe)) { throw 'closing the removal window removed the program' }

# 5. a folder with someone's files
$docs = Join-Path $env:RUNNER_TEMP 'docs'
New-Item -ItemType Directory -Force $docs | Out-Null
Set-Content (Join-Path $docs 'thesis.txt') 'years of work'
$p = Start-Process $setup.FullName -ArgumentList '--quiet', "`"--dir=$docs`"" -Wait -PassThru
if ($p.ExitCode -ne 4) { throw "a folder with other files: exit code $($p.ExitCode), 4 expected" }
if (-not (Test-Path (Join-Path $docs 'thesis.txt'))) { throw 'the files in the folder were touched' }
Write-Host '[ OK ] a folder with other files is refused'

# 6. removal
$quiet = (Get-ItemProperty $key).QuietUninstallString
Write-Host "> $quiet"
$p = Start-Process $exe -ArgumentList '--uninstall', '--quiet' -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "uninstall exit code $($p.ExitCode)" }
for ($i = 0; $i -lt 40 -and (Test-Path $dir); $i++) { Start-Sleep 1 }
if (Test-Path $dir) { Get-ChildItem -Recurse $dir | Select-Object -First 10 | ForEach-Object { Write-Host "  left: $($_.FullName)" }; throw 'the program folder is still there' }
if (Test-Path $key) { throw 'the Installed apps entry is still there' }
if ((Test-Path (Join-Path $desktop 'OptiCore.lnk')) -or (Test-Path $menu)) { throw 'shortcuts are still there' }
if (-not (Test-Path (Join-Path $data 'settings.json'))) { throw 'the settings of the user went too' }
Write-Host '[ OK ] removed, the data of the user stays'
