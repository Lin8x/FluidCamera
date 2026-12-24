# Installs or updates FluidCamera for this user only, without administrator rights:
#   irm https://raw.githubusercontent.com/Lin8x/FluidCamera/main/install.ps1 | iex
# To remove it: Windows Settings, Apps, FluidCamera (captures and settings stay).
# It downloads the newest release's installer, checks it against the release's list of checksums, and runs it. If gpg is
# here (Git for Windows brings one), it also checks that the list is signed with the FluidCamera release key.
& {
  $ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'
  [Net.ServicePointManager]::SecurityProtocol = 'Tls12'
  $key = 'D461FE370E5985DAD833167992088D353DEC9656'
  $base = if ($env:FLUIDCAMERA_BASE) { $env:FLUIDCAMERA_BASE } else { 'https://github.com/Lin8x/FluidCamera/releases/latest/download' }
  $file = 'FluidCamera-Windows-x64.exe'
  $tmp = Join-Path ([IO.Path]::GetTempPath()) ([IO.Path]::GetRandomFileName()); New-Item -ItemType Directory $tmp | Out-Null
  try {
    'Downloading FluidCamera...'
    foreach ($f in 'SHA256SUMS', 'SHA256SUMS.asc', $file) { Invoke-WebRequest -UseBasicParsing "$base/$f" -OutFile "$tmp\$f" }
    $gpg = (Get-Command gpg -ErrorAction SilentlyContinue).Source
    if (-not $gpg) { $gpg = "$env:ProgramFiles\Git\usr\bin\gpg.exe" }
    if (Test-Path $gpg) {
      Invoke-WebRequest -UseBasicParsing 'https://raw.githubusercontent.com/Lin8x/FluidCamera/main/docs/release-key.asc' -OutFile "$tmp\key.asc"
      New-Item -ItemType Directory "$tmp\gpg" | Out-Null
      # Git's gpg wants its folder written the Unix way.
      $env:GNUPGHOME = if ($gpg -like '*\Git\*') { '/' + ("$tmp\gpg" -replace ':', '' -replace '\\', '/') } else { "$tmp\gpg" }
      $ErrorActionPreference = 'Continue'
      & $gpg --batch --quiet --import "$tmp\key.asc" 2>$null | Out-Null
      $said = & $gpg --batch --status-fd 1 --verify "$tmp\SHA256SUMS.asc" "$tmp\SHA256SUMS" 2>$null
      $ErrorActionPreference = 'Stop'; Remove-Item env:GNUPGHOME
      if (-not ($said | Where-Object { $_ -match "VALIDSIG .*$key$" })) { throw "The signature isn't from the FluidCamera release key. Nothing was installed." }
      'The signature is from the FluidCamera release key.'
    } else { 'gpg is not here, so only the checksum is checked, not the signature.' }
    $want = (Get-Content "$tmp\SHA256SUMS" | Where-Object { $_ -match "  $([regex]::Escape($file))$" }) -split ' ' | Select-Object -First 1
    if (-not $want -or (Get-FileHash "$tmp\$file" -Algorithm SHA256).Hash -ne $want) { throw "The download doesn't match its checksum. Nothing was installed." }
    $p = Start-Process "$tmp\$file" -ArgumentList '/SILENT', '/SUPPRESSMSGBOXES', '/NORESTART' -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "The installer stopped with code $($p.ExitCode). Close FluidCamera if it is open, then try again." }
    'Done: FluidCamera is in your Start menu.'
  } finally { Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue }
}
