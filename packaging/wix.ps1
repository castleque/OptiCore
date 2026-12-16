<#
  Puts the WiX Toolset 3 on PATH for jpackage --type exe: the one already on the machine, or a fresh
  copy from its GitHub release. Used by the release workflows; on your own computer install WiX 3 once.
#>
$ErrorActionPreference = 'Stop'
$have = Get-Command candle.exe -ErrorAction SilentlyContinue
if (-not $have) {
    $found = Get-ChildItem 'C:\Program Files (x86)' -Filter candle.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($found) { $bin = $found.DirectoryName }
}
if (-not $have -and -not $bin) {
    $zip = Join-Path $env:RUNNER_TEMP 'wix314.zip'
    $bin = Join-Path $env:RUNNER_TEMP 'wix314'
    Invoke-WebRequest 'https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip' -OutFile $zip
    Expand-Archive $zip -DestinationPath $bin -Force
}
if ($bin) {
    if ($env:GITHUB_PATH) { $bin >> $env:GITHUB_PATH }
    $env:PATH = "$bin;$env:PATH"
}
& candle.exe -? | Select-Object -First 1
