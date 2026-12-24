# Builds, tests and packages FluidCamera on Windows. The other scripts in this folder are for Linux.
#   scripts\windows.ps1 setup      the GStreamer files the build needs (into target\windows\gst)
#   scripts\windows.ps1 lint       clippy
#   scripts\windows.ps1 test       the core's tests and the window's tests; screenshots go to build\shapes
#   scripts\windows.ps1 build      dist\FluidCamera-Windows-x64.exe and .zip   [-Signature <file>]
#   scripts\windows.ps1 check      installs, tries and removes what is in dist; screenshots go to build\shapes
#   scripts\windows.ps1 exe        only the program, target\release\fluidcamera.exe
# Needs Rust, Qt 6 for MSVC with qtshadertools (its bin folder on the PATH), Python 3, Inno Setup, and a
# "x64 Native Tools" prompt from Visual Studio's Build Tools.
param([Parameter(Mandatory)][ValidateSet('setup', 'lint', 'test', 'build', 'check', 'exe')][string]$What, [string]$Signature)
$ErrorActionPreference = 'Stop'; $PSNativeCommandUseErrorActionPreference = $true
Set-Location "$PSScriptRoot\.."
$gst = "$PWD\target\windows\gst"
if (-not (Test-Path "$gst\link\env") -or $What -eq 'setup') { python packaging\windows\gstreamer.py $gst }
Get-Content "$gst\link\env" | ForEach-Object { $n, $v = $_ -split '=', 2; Set-Item "env:$n" $v }
# For running it from the build folder; packages have everything next to the program.
$env:PATH = "$gst\bin;$env:PATH"; $env:GST_PLUGIN_SYSTEM_PATH_1_0 = "$gst\lib\gstreamer-1.0"; $env:GST_REGISTRY_FORK = 'no'

switch ($What) {
  'lint' { cargo clippy --locked --workspace --all-targets --features testing -- -D warnings }
  'test' {
    $PSNativeCommandUseErrorActionPreference = $false  # everything runs, then it fails
    cargo test --locked -p fluidcamera-core --no-fail-fast; $core = $LASTEXITCODE
    cargo build --locked -p fluidcamera --features testing; if ($LASTEXITCODE) { exit 1 }
    python -W ignore linux\tests\window.py target\debug\fluidcamera.exe build\shapes
    if ($core -or $LASTEXITCODE) { exit 1 }
  }
  'check' { packaging\windows\check.ps1 -Dir dist -Shots build\shapes }
  'exe' { cargo build --locked --release -p fluidcamera }
  'build' {
    if (-not $Signature) { cargo build --locked --release -p fluidcamera }
    $more = if ($Signature) { @{ Signature = $Signature } } else { @{} }
    packaging\windows\package.ps1 -Exe target\release\fluidcamera.exe -Gst $gst -Out dist @more
  }
}
