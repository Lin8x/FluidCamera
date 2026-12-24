# Turns a built FluidCamera into its Windows packages: an installer and a .zip that runs from any folder.
#   packaging\windows\package.ps1 -Exe <fluidcamera.exe> -Gst <folder from gstreamer.py> -Out <folder> [-Signature <file>]
# Makes FluidCamera-Windows-x64.exe and .zip. Needs Qt's windeployqt and Inno Setup's iscc.
param([Parameter(Mandatory)][string]$Exe, [Parameter(Mandatory)][string]$Gst, [Parameter(Mandatory)][string]$Out, [string]$Signature)
$ErrorActionPreference = 'Stop'; $PSNativeCommandUseErrorActionPreference = $true
$root = Resolve-Path "$PSScriptRoot\..\.."
$version = (Get-Content "$root\VERSION" -Raw).Trim()
New-Item -ItemType Directory -Force $Out | Out-Null; $Out = (Resolve-Path $Out).Path
$work = "$root\target\windows\package"; $tree = "$work\FluidCamera"
Remove-Item -Recurse -Force $work -ErrorAction Ignore; New-Item -ItemType Directory $tree | Out-Null

Copy-Item $Exe "$tree\FluidCamera.exe"
# Qt, with only what the window uses.
windeployqt --release --qmldir "$root\linux\qml" --qml-deploy-dir "$tree\qml" --plugindir "$tree\plugins" --no-translations --no-opengl-sw --no-system-d3d-compiler --no-system-dxc-compiler --no-compiler-runtime --skip-plugin-types qmltooling,generic,networkinformation,tls,sqldrivers "$tree\FluidCamera.exe" | Out-Null
Set-Content "$tree\qt.conf" "[Paths]`nPrefix=.`nPlugins=plugins`nQmlImports=qml"
# The plain style is all that is used; the file pickers are Windows' own.
foreach ($s in 'Material', 'Imagine', 'Universal', 'Fusion', 'FluentWinUI3', 'Windows', 'designer') {
  Remove-Item -Recurse -Force "$tree\qml\QtQuick\Controls\$s", "$tree\qml\QtQuick\Dialogs\quickimpl\qml\+$s" -ErrorAction Ignore
  Remove-Item "$tree\Qt6QuickControls2$s*.dll" -ErrorAction Ignore
}
Get-ChildItem $tree -Recurse -Include *.qmltypes, *.pdb | Remove-Item

Copy-Item "$Gst\bin\*.dll" $tree
New-Item -ItemType Directory "$tree\lib\gstreamer-1.0" | Out-Null; Copy-Item "$Gst\lib\gstreamer-1.0\*.dll" "$tree\lib\gstreamer-1.0"
# Microsoft's C++ libraries: the newest ones, which also run what was built with older ones.
$crt = Get-ChildItem "$env:VCToolsRedistDir\x64\Microsoft.VC*.CRT" -Directory | Select-Object -Last 1
Copy-Item "$crt\*.dll" $tree -Force

Copy-Item "$PSScriptRoot\fluidcamera.png", "$root\LICENSE", "$root\NOTICE" $tree
Copy-Item -Recurse "$PSScriptRoot\licenses" "$tree\licenses"
Set-Content "$tree\fluidcamera-bundle" $version
if ($Signature) { Copy-Item $Signature "$tree\fluidcamera.asc" }

Remove-Item "$Out\FluidCamera-Windows-x64.*" -ErrorAction Ignore
& "$env:SystemRoot\System32\tar.exe" -a -c -f "$Out\FluidCamera-Windows-x64.zip" -C $work FluidCamera
$iscc = (Get-Command iscc -ErrorAction Ignore).Source
if (-not $iscc) { $iscc = Get-ChildItem "${env:ProgramFiles(x86)}\Inno Setup *\ISCC.exe", "$env:ProgramFiles\Inno Setup *\ISCC.exe" -ErrorAction Ignore | Select-Object -Last 1 -ExpandProperty FullName }
if (-not $iscc) { throw 'Inno Setup is missing: winget install JRSoftware.InnoSetup' }
& $iscc /Qp "/DVersion=$version" "/DNumericVersion=$($version -replace '-.*')" "/DTree=$tree" "/DOut=$Out" "$PSScriptRoot\installer.iss"
Get-ChildItem $Out -Filter FluidCamera-Windows-* | ForEach-Object { '  {0,-36} {1,6:n1} MB' -f $_.Name, ($_.Length / 1MB) }
'  unpacked: {0:n0} MB' -f ((Get-ChildItem $tree -Recurse -File | Measure-Object Length -Sum).Sum / 1MB)
