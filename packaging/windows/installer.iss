; The Windows installer, made with Inno Setup by package.ps1:  iscc /DVersion=1.2.3 /DTree=<folder> /DOut=<folder> installer.iss
; Installs for this person only, without administrator rights. Running a newer one updates.
#define App "FluidCamera"
#define Id "io.github.lin8x.fluidcamera"

[Setup]
; Never change AppId: it is how a newer installer finds the older copy.
AppId={{1237FE18-2675-403E-9F41-037E4DAFE162}
AppName={#App}
AppVersion={#Version}
AppVerName={#App} {#Version}
AppPublisher=Lin8x
AppPublisherURL=https://github.com/Lin8x/FluidCamera
AppSupportURL=https://github.com/Lin8x/FluidCamera/issues
VersionInfoVersion={#NumericVersion}
DefaultDirName={autopf}\{#App}
PrivilegesRequired=lowest
DisableProgramGroupPage=yes
DisableReadyPage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
SetupIconFile=fluidcamera.ico
UninstallDisplayIcon={app}\FluidCamera.exe
UninstallDisplayName={#App}
WizardStyle=modern
Compression=lzma2/ultra64
SolidCompression=yes
LZMAUseSeparateProcess=yes
CloseApplications=yes
RestartApplications=no
OutputDir={#Out}
OutputBaseFilename=FluidCamera-Windows-x64

[Tasks]
Name: desktopicon; Description: "{cm:CreateDesktopIcon}"; Flags: unchecked

[Files]
Source: "{#Tree}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs

[Icons]
Name: "{autoprograms}\{#App}"; Filename: "{app}\FluidCamera.exe"; AppUserModelID: "{#Id}"
Name: "{autodesktop}\{#App}"; Filename: "{app}\FluidCamera.exe"; AppUserModelID: "{#Id}"; Tasks: desktopicon

[Run]
Filename: "{app}\FluidCamera.exe"; Description: "{cm:LaunchProgram,{#App}}"; Flags: nowait postinstall skipifsilent

[Registry]
; The app writes its name for notifications here.
Root: HKCU; Subkey: "Software\Classes\AppUserModelId\{#Id}"; Flags: dontcreatekey uninsdeletekey

[UninstallDelete]
; Settings and captures stay.
Type: filesandordirs; Name: "{localappdata}\fluidcamera\cache"

[Code]
{ The app starts this installer as it closes, to update itself: wait until it has. }
function Closed(): Boolean;
var
  N: Integer;
begin
  N := 0;
  while CheckForMutexes('Local\{#Id}') and (N < 300) do begin
    Sleep(100);
    N := N + 1;
  end;
  Result := N < 300;
end;

function InitializeSetup(): Boolean;
begin
  Result := (not WizardSilent) or Closed();
end;

function InitializeUninstall(): Boolean;
begin
  Result := not CheckForMutexes('Local\{#Id}');
  if not Result then
    SuppressibleMsgBox('FluidCamera is open. Close it first, then remove it.', mbInformation, MB_OK, IDOK);
end;
