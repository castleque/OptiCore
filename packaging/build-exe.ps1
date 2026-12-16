<#
  Builds dist\OptiCore\OptiCore.exe: a standalone app folder with its own trimmed Java runtime,
  so the computer running it does not need Java installed (SRS stage 7, NFR-06).

  Usage (from the project root):
    powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1            # build
    powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1 -Shortcut  # build + desktop shortcut
    powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1 -Zip       # build + dist\OptiCore-<version>-windows-x64.zip
    powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1 -Installer # build + dist\OptiCore-<version>-windows-x64-setup.exe

  The installer is setup\SetupStub.cs, built with the C# compiler that comes with Windows, with the zip
  inside it. It unpacks the program into a temporary folder and starts its wizard ("OptiCore.exe --setup"),
  which asks for the language, theme and folder and installs for the current user, without administrator
  rights (by default into %LOCALAPPDATA%\Programs\OptiCore).

  The zip is what people download from GitHub Releases: unpack, run OptiCore.exe, no Java needed.
#>
param([switch]$Shortcut, [switch]$Zip, [switch]$Installer)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

# jpackage ships with the JDK; prefer JAVA_HOME, else the java on PATH.
$jdkBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else {
    Split-Path -Parent (& java -XshowSettings:properties -version 2>&1 |
        Select-String 'java.home' | ForEach-Object { ($_ -split '=')[1].Trim() + '\bin\java.exe' })
}
$jpackage = Join-Path $jdkBin 'jpackage.exe'
if (-not (Test-Path $jpackage)) { throw "jpackage not found in $jdkBin. Install a full JDK 25." }

# The program version is the newest entry of the changelog ("## 3.3 | date | title").
$newsFile = Join-Path $root 'src\main\resources\com\winx\news.txt'
$version = (Select-String -Path $newsFile -Encoding UTF8 -Pattern '^## (\d+\.\d+) \|' | Select-Object -First 1).Matches[0].Groups[1].Value
if (-not $version) { throw "No version found in $newsFile" }
Write-Host "> version $version" -ForegroundColor Gray

Write-Host '> mvn package' -ForegroundColor Gray
# Libraries the program no longer uses stay here from older builds.
if (Test-Path (Join-Path $root 'target\app')) { Remove-Item -Recurse -Force (Join-Path $root 'target\app') }
& mvn -q -DskipTests package
if ($LASTEXITCODE -ne 0) { throw 'Maven build failed' }

$dist = Join-Path $root 'dist'
if (Test-Path (Join-Path $dist 'OptiCore')) { Remove-Item -Recurse -Force (Join-Path $dist 'OptiCore') }

# Modules found with jdeps, plus java.net.http and jdk.crypto.ec for the internet test (stage 4),
# jdk.httpserver for web pages in the quick look, java.scripting for FXML (the screens of «Сейф»).
$modules = 'java.base,java.compiler,java.desktop,java.logging,java.management,java.net.http,java.scripting,java.sql,jdk.crypto.ec,jdk.httpserver,jdk.jfr,jdk.unsupported'

Write-Host '> jpackage' -ForegroundColor Gray
& $jpackage `
    --type app-image `
    --name OptiCore `
    --app-version $version `
    --vendor 'OptiCore' `
    --description 'Windows maintenance toolkit' `
    --icon (Join-Path $PSScriptRoot 'winx.ico') `
    --input (Join-Path $root 'target\app') `
    --main-jar winx.jar `
    --main-class com.winx.Launcher `
    --add-modules $modules `
    --jlink-options '--strip-debug --no-header-files --no-man-pages --compress=zip-6' `
    --java-options '--enable-native-access=ALL-UNNAMED -Xms32m -XX:MaxRAMPercentage=60 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:+UseSerialGC -XX:ReservedCodeCacheSize=48m -Xss512k -Dfile.encoding=UTF-8' `
    --dest $dist
if ($LASTEXITCODE -ne 0) { throw 'jpackage failed' }

$exe = Join-Path $dist 'OptiCore\OptiCore.exe'
$sizeMb = [math]::Round(((Get-ChildItem -Recurse (Join-Path $dist 'OptiCore') | Measure-Object Length -Sum).Sum / 1MB), 1)
Write-Host "[ OK ] $exe  ($sizeMb MB)" -ForegroundColor White

if ($Zip) {
    $zipFile = Join-Path $dist "OptiCore-$version-windows-x64.zip"
    if (Test-Path $zipFile) { Remove-Item -Force $zipFile }
    Compress-Archive -Path (Join-Path $dist 'OptiCore') -DestinationPath $zipFile -CompressionLevel Optimal
    $zipMb = [math]::Round((Get-Item $zipFile).Length / 1MB, 1)
    Write-Host "[ OK ] $zipFile  ($zipMb MB)" -ForegroundColor White
}

if ($Installer) {
    Write-Host '> setup.exe' -ForegroundColor Gray
    $payload = Join-Path $dist "OptiCore-$version-windows-x64.zip"
    if (-not (Test-Path $payload)) {
        Compress-Archive -Path (Join-Path $dist 'OptiCore') -DestinationPath $payload -CompressionLevel Optimal
    }
    $csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
    if (-not (Test-Path $csc)) { throw "No C# compiler at $csc (it comes with Windows: .NET Framework 4)" }
    $setup = Join-Path $dist "OptiCore-$version-windows-x64-setup.exe"
    if (Test-Path $setup) { Remove-Item -Force $setup }
    $tmp = Join-Path $dist 'setup-build'
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    New-Item -ItemType Directory $tmp | Out-Null
    Copy-Item $payload (Join-Path $tmp 'payload.zip')
    & $csc /nologo /target:winexe /optimize+ /platform:x64 `
        "/out:$setup" `
        "/win32icon:$(Join-Path $PSScriptRoot 'winx.ico')" `
        "/resource:$(Join-Path $tmp 'payload.zip'),payload.zip" `
        "/resource:$(Join-Path $root 'docs\logo-dark.png'),logo.png" `
        /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll `
        /reference:System.Windows.Forms.dll /reference:System.Drawing.dll `
        (Join-Path $PSScriptRoot 'setup\SetupStub.cs')
    if ($LASTEXITCODE -ne 0) { throw 'csc failed' }
    Remove-Item -Recurse -Force $tmp
    if (-not $Zip) { Remove-Item -Force $payload }
    $setupMb = [math]::Round((Get-Item $setup).Length / 1MB, 1)
    Write-Host "[ OK ] $setup  ($setupMb MB)" -ForegroundColor White
}

if ($Shortcut) {
    $lnk = Join-Path ([Environment]::GetFolderPath('Desktop')) 'OptiCore.lnk'
    $shell = New-Object -ComObject WScript.Shell
    $s = $shell.CreateShortcut($lnk)
    $s.TargetPath = $exe
    $s.WorkingDirectory = Split-Path -Parent $exe
    $s.IconLocation = "$exe,0"
    $s.Description = 'OptiCore - Windows maintenance toolkit'
    $s.Save()
    Write-Host "[ OK ] Shortcut: $lnk" -ForegroundColor White
}
