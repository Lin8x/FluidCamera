# Tries the finished packages the way a person would: install, open, take a photo, record in the background, update
# while it is open, remove; and the same from the .zip. No camera is needed, it uses a made-up one.
#   packaging\windows\check.ps1 -Dir <folder with the packages> -Shots <folder for screenshots>
param([Parameter(Mandatory)][string]$Dir, [Parameter(Mandatory)][string]$Shots)
$ErrorActionPreference = 'Stop'
$Dir = (Resolve-Path $Dir).Path; New-Item -ItemType Directory -Force $Shots | Out-Null; $Shots = (Resolve-Path $Shots).Path
$version = (Get-Content "$PSScriptRoot\..\..\VERSION" -Raw).Trim()
$setup = "$Dir\FluidCamera-Windows-x64.exe"; $app = "$env:LOCALAPPDATA\Programs\FluidCamera"
$tmp = Join-Path ([IO.Path]::GetTempPath()) ([IO.Path]::GetRandomFileName()); New-Item -ItemType Directory $tmp | Out-Null
# Nothing of the build tools may help: only what comes with Windows is on the PATH.
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot;$env:SystemRoot\System32\Wbem;$env:SystemRoot\System32\WindowsPowerShell\v1.0"
Get-ChildItem env: | Where-Object Name -Match '^(QT|QML|GST)' | ForEach-Object { Remove-Item "env:$($_.Name)" }
$env:QT_FORCE_STDERR_LOGGING = '1'
$env:FLUIDCAMERA_TEST_CAMERAS = 'Laptop webcam|Built in|smpte|1280x720@30'
Add-Type -AssemblyName System.Drawing, System.Windows.Forms

function Fail($why) {
  Get-Process FluidCamera -ErrorAction Ignore | Stop-Process -Force
  Get-WinEvent -FilterHashtable @{ LogName = 'Application'; StartTime = (Get-Date).AddMinutes(-3) } -ErrorAction Ignore |
    Where-Object Message -Match FluidCamera | Select-Object -First 3 | ForEach-Object { Write-Host $_.Message }
  Get-Content "$tmp\said.txt" -ErrorAction Ignore | Select-Object -Last 40 | Write-Host
  throw $why
}
function Wait-For($what, [scriptblock]$test, $seconds = 30) {
  for ($end = (Get-Date).AddSeconds($seconds); (Get-Date) -lt $end; Start-Sleep -Milliseconds 100) { $r = & $test; if ($r) { return $r } }
  Shoot "failed-$($what -replace '\W+', '-')"; Fail "no $what after $seconds s"
}
function Shoot($name) {
  $b = [Windows.Forms.Screen]::PrimaryScreen.Bounds; $i = [Drawing.Bitmap]::new($b.Width, $b.Height)
  $g = [Drawing.Graphics]::FromImage($i); $g.CopyFromScreen(0, 0, 0, 0, $i.Size); $g.Dispose(); $i.Save("$Shots\$name.png"); $i.Dispose()
}
function Open-App($exe) {
  $clock = [Diagnostics.Stopwatch]::StartNew(); $p = Start-Process $exe -PassThru -RedirectStandardError "$tmp\said.txt"
  Wait-For 'window' { $p.Refresh(); if ($p.HasExited) { Fail "$exe stopped with code $($p.ExitCode)" }; $p.MainWindowHandle -ne 0 } | Out-Null
  Write-Host ('  window after {0:n1} s' -f $clock.Elapsed.TotalSeconds); $p
}
function Close-App($p) {
  $p.CloseMainWindow() | Out-Null
  if (-not $p.WaitForExit(15000)) { Shoot 'still-open'; Fail 'closing the window does not quit' }
  if ($p.ExitCode -ne 0) { Fail "quit with code $($p.ExitCode)" }
}
function Try-App($exe, $name) {
  $env:FLUIDCAMERA_HOME = "$tmp\$name"; New-Item -ItemType Directory $env:FLUIDCAMERA_HOME | Out-Null
  $said = (& $exe --version | Out-String).Trim()
  if ($said -ne "FluidCamera $version") { Fail "--version said '$said'" }
  $parts = & $exe --check 2>$null | Out-String; Write-Host $parts.Trim(); if ($parts -notmatch 'ok    photos' -or $parts -match 'FAIL') { Fail 'some parts do not work' }
  $p = Open-App $exe
  Start-Sleep 4; Shoot $name
  # The made-up camera shows coloured bars, so a line across the window has many colours.
  $i = [Drawing.Bitmap]::new("$Shots\$name.png"); $y = [int]($i.Height * 0.4)
  $colours = (0..($i.Width / 10 - 1) | ForEach-Object { $i.GetPixel($_ * 10, $y).ToArgb() } | Group-Object | Where-Object Count -GE 4).Count; $i.Dispose()
  if ($colours -lt 6) { Fail "the picture has only $colours colours" }
  & $exe --photo; $photo = Wait-For 'photo' { Get-ChildItem "$env:FLUIDCAMERA_HOME\Pictures\FluidCamera\*.jpg" -ErrorAction Ignore }
  & $exe --bg-video; Start-Sleep 5; Shoot "$name-background"; $p.Refresh()
  Write-Host ('  {0:n0} MB while recording' -f ($p.PrivateMemorySize64 / 1MB))
  & $exe --bg-video; $video = Wait-For 'video' { Get-ChildItem "$env:FLUIDCAMERA_HOME\d\fluidcamera\background\*" -Include *.mp4, *.webm, *.mkv -ErrorAction Ignore }
  Start-Sleep 2; $video.Refresh()
  if ($photo.Length -lt 5000 -or $video.Length -lt 20000) { Fail "too small: $($photo.Length) and $($video.Length) bytes" }
  Write-Host "  photo $($photo.Name), $($photo.Length) bytes; video $($video.Name), $($video.Length) bytes"
  Copy-Item $photo, $video $Shots
  $p
}
function Install { $p = Start-Process $setup -ArgumentList '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', "/LOG=$Shots\setup.log" -PassThru; $p }

Write-Host 'Installer'
$p = Install; $p.WaitForExit(); if ($p.ExitCode -ne 0) { Fail "setup stopped with code $($p.ExitCode)" }
if (-not (Test-Path "$([Environment]::GetFolderPath('Programs'))\FluidCamera.lnk")) { Fail 'no Start menu entry' }
$p = Try-App "$app\FluidCamera.exe" 'installed'
Write-Host 'Update while it is open: the installer waits until it has closed'
$i = Install; Start-Sleep 4; if ($i.HasExited) { Fail "setup did not wait, code $($i.ExitCode)" }
Close-App $p; if (-not $i.WaitForExit(120000) -or $i.ExitCode -ne 0) { Fail "the update stopped with code $($i.ExitCode)" }
Close-App (Open-App "$app\FluidCamera.exe")
Write-Host 'Remove'
Start-Process "$app\unins000.exe" -ArgumentList '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART' -Wait
Wait-For 'clean removal' { -not (Test-Path $app) } | Out-Null
if (-not (Test-Path "$tmp\installed\Pictures\FluidCamera\*.jpg")) { Fail 'removing it deleted photos' }

Write-Host 'Zip'
Expand-Archive "$Dir\FluidCamera-Windows-x64.zip" "$tmp\zip folder"
Close-App (Try-App "$tmp\zip folder\FluidCamera\FluidCamera.exe" 'zip')
Remove-Item -Recurse -Force $tmp -ErrorAction Ignore
Write-Host 'Both packages work.'
