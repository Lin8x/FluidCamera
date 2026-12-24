//! The Windows desktop around the app: one running copy, notifications with buttons, staying awake while
//! recording, global shortcuts, the taskbar's quick actions, and handing files to other apps.
//!
//! Everything lives on one thread with a window that is never shown, because that is what Windows sends its news to.
use crate::updates::Install;
use anyhow::{Context, Result, bail};
use serde::Serialize;
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, mpsc};
use std::time::Duration;
use windows::Data::Xml::Dom::XmlDocument;
use windows::Foundation::TypedEventHandler;
use windows::Graphics::Imaging::{BitmapPixelFormat, SoftwareBitmap};
use windows::Media::Ocr::OcrEngine;
use windows::Storage::Streams::DataWriter;
use windows::UI::Notifications::{ToastActivatedEventArgs, ToastNotification, ToastNotificationManager};
use windows::Win32::Foundation::{ERROR_ALREADY_EXISTS, GetLastError, HANDLE, HWND, LPARAM, LRESULT, WPARAM};
use windows::Win32::Storage::EnhancedStorage::PKEY_Title;
use windows::Win32::System::Com::StructuredStorage::PROPVARIANT;
use windows::Win32::System::Com::{CLSCTX_INPROC_SERVER, COINIT_APARTMENTTHREADED, CoCreateInstance, CoInitializeEx, CoTaskMemFree, IDataObject};
use windows::Win32::System::DataExchange::COPYDATASTRUCT;
use windows::Win32::System::LibraryLoader::GetModuleHandleW;
use windows::Win32::System::Power::{ES_CONTINUOUS, ES_DISPLAY_REQUIRED, ES_SYSTEM_REQUIRED, SetThreadExecutionState};
use windows::Win32::System::Registry::{HKEY, HKEY_CURRENT_USER, HKEY_LOCAL_MACHINE, REG_SZ, RRF_RT_REG_SZ, RegGetValueW, RegSetKeyValueW};
use windows::Win32::System::Threading::CreateMutexW;
use windows::Win32::UI::Input::KeyboardAndMouse::{MOD_ALT, MOD_CONTROL, MOD_NOREPEAT, MOD_SHIFT, RegisterHotKey, UnregisterHotKey};
use windows::Win32::UI::Shell::Common::{IObjectArray, IObjectCollection};
use windows::Win32::UI::Shell::PropertiesSystem::IPropertyStore;
use windows::Win32::UI::Shell::*;
use windows::Win32::UI::WindowsAndMessaging::*;
use windows::core::{HSTRING, Interface, PCWSTR, h, w};

pub const APP_ID: &str = "io.github.lin8x.fluidcamera";
const CLASS: PCWSTR = w!("io.github.lin8x.fluidcamera");
const WORK: u32 = WM_APP + 1;
/// Marks our own WM_COPYDATA, since any program can send one.
const COMMAND: usize = 0x4643;

/// Something the desktop tells the app.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Said {
    /// From the taskbar's quick actions, a second start, a notification button or a global shortcut.
    Do(String),
    /// The computer is about to sleep or shut down: save now.
    Sleep,
    /// The global shortcuts as they are now: action and key text.
    Keys(Vec<(String, String)>),
}

/// The global shortcuts: Ctrl+Alt+Shift and this letter. Windows keeps its own key's combinations for itself.
const ACTIONS: [(&str, char); 4] = [("photo", 'P'), ("bg-video", 'R'), ("bg-photos", 'B'), ("mini", 'M')];

type Say = Arc<dyn Fn(Said) + Send + Sync>;
type Job = Box<dyn FnOnce(&Here) + Send>;

/// The desktop connection. Lives on its own thread; every call here returns at once.
pub struct Desktop {
    window: isize,
    jobs: Mutex<mpsc::Sender<Job>>,
}

/// What only the desktop thread uses.
struct Here {
    window: HWND,
    say: Say,
    jobs: mpsc::Receiver<Job>,
    note: RefCell<Option<ToastNotification>>,
    keys: RefCell<Vec<(String, String)>>,
}
thread_local!(static HERE: RefCell<Option<std::rc::Rc<Here>>> = const { RefCell::new(None) });

fn wide(p: &Path) -> HSTRING {
    // The shell takes only backslashes, and Qt writes the other kind.
    HSTRING::from(p.to_string_lossy().replace('/', "\\"))
}

impl Desktop {
    /// Connects. Returns None if another copy is running; `command` was handed to it.
    pub fn start(command: Option<&str>, say: Say) -> Option<Self> {
        if !only_copy() {
            hand_over(command.unwrap_or("open"));
            return None;
        }
        let (tx, rx) = mpsc::channel();
        let (jobs, inbox) = mpsc::channel();
        std::thread::Builder::new()
            .name("desktop".into())
            .spawn(move || {
                // SAFETY: plain window code. The window belongs to this thread, which also runs its messages.
                unsafe {
                    let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
                    let window = match hidden_window() {
                        Ok(w) => w,
                        Err(e) => {
                            eprintln!("desktop: {e}");
                            return;
                        }
                    };
                    let here = Here { window, say, jobs: inbox, note: RefCell::new(None), keys: RefCell::new(vec![]) };
                    HERE.with(|h| *h.borrow_mut() = Some(std::rc::Rc::new(here)));
                    let _ = tx.send(window.0 as isize);
                    if let Err(e) = introduce() {
                        eprintln!("desktop: {e:#}");
                    }
                    let mut m = MSG::default();
                    while GetMessageW(&mut m, None, 0, 0).as_bool() {
                        DispatchMessageW(&m);
                    }
                }
            })
            .ok()?;
        // Without the hidden window everything else still works, only without news from the desktop.
        Some(Self { window: rx.recv().unwrap_or(0), jobs: Mutex::new(jobs) })
    }

    fn run(&self, j: impl FnOnce(&Here) + Send + 'static) {
        if self.window != 0 && self.jobs.lock().unwrap().send(Box::new(j)).is_ok() {
            // SAFETY: only posts a number to a window; harmless if it is gone.
            let _ = unsafe { PostMessageW(Some(HWND(self.window as _)), WORK, WPARAM(0), LPARAM(0)) };
        }
    }

    /// Shows a notification, replacing the last one. `buttons` are (action, text); "default" is the click itself.
    pub fn notify(&self, title: &str, body: &str, buttons: Vec<(String, String)>, stay: bool) {
        let xml = toast(title, body, &buttons, stay);
        self.run(move |h| {
            if let Err(e) = h.show(&xml) {
                eprintln!("notification: {e:#}");
            }
        });
    }
    pub fn clear_note(&self) {
        self.run(|h| {
            if h.note.take().is_some()
                && let Ok(all) = ToastNotificationManager::History()
            {
                let _ = all.RemoveGroupedTagWithId(h!("note"), h!("note"), &HSTRING::from(APP_ID));
            }
        });
    }

    /// Keeps the computer awake while recording.
    pub fn stay_awake(&self, on: bool) {
        // Windows counts this per thread, so it has to be one that stays. The screen counts too: many laptops
        // sleep a moment after it goes dark, whatever a program asks for.
        self.run(move |_| {
            let what = if on { ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED } else { ES_CONTINUOUS };
            // SAFETY: takes flags only.
            unsafe { SetThreadExecutionState(what) };
        });
    }

    /// Turns the global shortcuts on, or off if they are on.
    pub fn bind_shortcuts(&self) {
        self.run(Here::toggle_keys);
    }
}
impl Drop for Desktop {
    fn drop(&mut self) {
        // SAFETY: as in `run`.
        let _ = unsafe { PostMessageW(Some(HWND(self.window as _)), WM_CLOSE, WPARAM(0), LPARAM(0)) };
    }
}

/// True if this is now the one running copy. The mark goes away with the process.
fn only_copy() -> bool {
    // SAFETY: the handle is kept open on purpose, for as long as the program runs.
    unsafe {
        match CreateMutexW(None, false, w!("Local\\io.github.lin8x.fluidcamera")) {
            Ok(_) => GetLastError() != ERROR_ALREADY_EXISTS,
            // It exists, and belongs to a copy that was started as administrator.
            Err(_) => false,
        }
    }
}

fn hand_over(command: &str) {
    for _ in 0..50 {
        // SAFETY: `data` and `command` live until SendMessage returns, which is after the other copy has read them.
        unsafe {
            if let Ok(w) = FindWindowW(CLASS, None) {
                // The running copy may come to the front only if this one, which the person just started, allows it.
                let _ = AllowSetForegroundWindow(ASFW_ANY);
                let data = COPYDATASTRUCT { dwData: COMMAND, cbData: command.len() as u32, lpData: command.as_ptr() as _ };
                SendMessageW(w, WM_COPYDATA, None, Some(LPARAM(&data as *const _ as isize)));
                return;
            }
        }
        // It is still starting.
        std::thread::sleep(Duration::from_millis(100));
    }
}

unsafe fn hidden_window() -> windows::core::Result<HWND> {
    // SAFETY: the class name and procedure live as long as the program. A real window that is never shown,
    // because message-only windows aren't told about sleep and shutdown.
    unsafe {
        let me = GetModuleHandleW(None)?;
        let class = WNDCLASSW { lpfnWndProc: Some(on_message), hInstance: me.into(), lpszClassName: CLASS, ..Default::default() };
        RegisterClassW(&class);
        let w = CreateWindowExW(WS_EX_TOOLWINDOW, CLASS, w!("FluidCamera"), WS_POPUP, 0, 0, 0, 0, None, None, Some(me.into()), None)?;
        let _ = ChangeWindowMessageFilterEx(w, WM_COPYDATA, MSGFLT_ALLOW, None);
        Ok(w)
    }
}

unsafe extern "system" fn on_message(window: HWND, msg: u32, wp: WPARAM, lp: LPARAM) -> LRESULT {
    let here = HERE.with(|h| h.try_borrow().ok().and_then(|h| h.clone()));
    if let Some(h) = here {
        match msg {
            WORK => {
                while let Ok(j) = h.jobs.try_recv() {
                    j(&h);
                }
                return LRESULT(0);
            }
            WM_COPYDATA => {
                // SAFETY: Windows passes a valid struct and has copied its bytes into this process.
                let text = unsafe {
                    let d = &*(lp.0 as *const COPYDATASTRUCT);
                    (d.dwData == COMMAND && d.cbData < 100 && !d.lpData.is_null()).then(|| std::slice::from_raw_parts(d.lpData as *const u8, d.cbData as usize))
                };
                if let Some(t) = text.and_then(|t| std::str::from_utf8(t).ok()) {
                    (h.say)(Said::Do(t.into()));
                }
                return LRESULT(1);
            }
            WM_HOTKEY => {
                if let Some((id, _)) = ACTIONS.get(wp.0) {
                    (h.say)(Said::Do((*id).into()));
                }
                return LRESULT(0);
            }
            // Both return once the recording is saved; Windows waits a few seconds for that.
            WM_POWERBROADCAST if wp.0 as u32 == PBT_APMSUSPEND => (h.say)(Said::Sleep),
            WM_ENDSESSION if wp.0 != 0 => (h.say)(Said::Sleep),
            WM_DESTROY => {
                // SAFETY: ends this thread's message loop.
                unsafe { PostQuitMessage(0) };
                return LRESULT(0);
            }
            _ => {}
        }
    }
    // SAFETY: the same arguments Windows passed in.
    unsafe { DefWindowProcW(window, msg, wp, lp) }
}

impl Here {
    fn show(&self, xml: &str) -> Result<()> {
        let doc = XmlDocument::new()?;
        doc.LoadXml(&HSTRING::from(xml))?;
        let t = ToastNotification::CreateToastNotification(&doc)?;
        // The same tag replaces the last one.
        t.SetTag(h!("note"))?;
        t.SetGroup(h!("note"))?;
        let say = self.say.clone();
        t.Activated(&TypedEventHandler::<ToastNotification, windows::core::IInspectable>::new(move |_, a| {
            if let Some(a) = a.as_ref().and_then(|a| a.cast::<ToastActivatedEventArgs>().ok()) {
                say(Said::Do(a.Arguments()?.to_string()));
            }
            Ok(())
        }))?;
        ToastNotificationManager::CreateToastNotifierWithId(&HSTRING::from(APP_ID))?.Show(&t)?;
        // Kept, or its buttons would stop working.
        *self.note.borrow_mut() = Some(t);
        Ok(())
    }

    fn toggle_keys(&self) {
        let on = !self.keys.borrow().is_empty();
        let mut now = vec![];
        for (n, (id, key)) in ACTIONS.iter().enumerate() {
            // SAFETY: registers with this thread's own window.
            unsafe {
                if on {
                    let _ = UnregisterHotKey(Some(self.window), n as i32);
                } else if RegisterHotKey(Some(self.window), n as i32, MOD_CONTROL | MOD_ALT | MOD_SHIFT | MOD_NOREPEAT, *key as u32).is_ok() {
                    // One that another app has already stays "Not set".
                    now.push((id.to_string(), format!("Ctrl+Alt+Shift+{key}")));
                }
            }
        }
        *self.keys.borrow_mut() = now.clone();
        (self.say)(Said::Keys(now));
    }
}

fn toast(title: &str, body: &str, buttons: &[(String, String)], stay: bool) -> String {
    let acts: String = buttons.iter().filter(|(a, _)| a != "default").map(|(a, t)| format!("<action content=\"{}\" arguments=\"{}\"/>", escape(t), escape(a))).collect();
    // A running recording's note makes no sound.
    let audio = if stay { "<audio silent=\"true\"/>" } else { "" };
    format!(
        "<toast launch=\"open\"><visual><binding template=\"ToastGeneric\"><text>{}</text><text>{}</text></binding></visual><actions>{acts}</actions>{audio}</toast>",
        escape(title),
        escape(body)
    )
}
fn escape(t: &str) -> String {
    let plain: String = t.chars().filter(|c| !c.is_control()).collect();
    plain.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// Tells Windows the app's name and picture for notifications, and fills the taskbar's quick actions.
fn introduce() -> Result<()> {
    let exe = std::env::current_exe()?;
    let key = HSTRING::from(format!("Software\\Classes\\AppUserModelId\\{APP_ID}"));
    let icon = exe.with_file_name("fluidcamera.png");
    set_value(&key, w!("DisplayName"), "FluidCamera")?;
    if icon.is_file() {
        set_value(&key, w!("IconUri"), &icon.to_string_lossy())?;
    }
    // SAFETY: ordinary COM calls on a thread that is set up for them.
    unsafe {
        let list: ICustomDestinationList = CoCreateInstance(&DestinationList, None, CLSCTX_INPROC_SERVER)?;
        list.SetAppID(&HSTRING::from(APP_ID))?;
        let mut room = 0;
        let _: IObjectArray = list.BeginList(&mut room)?;
        let tasks: IObjectCollection = CoCreateInstance(&EnumerableObjectCollection, None, CLSCTX_INPROC_SERVER)?;
        for (args, title) in [("--photo", "Take a photo"), ("--bg-video", "Start or stop background video"), ("--bg-photos", "Start or stop background photos")] {
            let link: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
            link.SetPath(&wide(&exe))?;
            link.SetArguments(&HSTRING::from(args))?;
            link.SetIconLocation(&wide(&exe), 0)?;
            let props: IPropertyStore = link.cast()?;
            props.SetValue(&PKEY_Title, &PROPVARIANT::from(title))?;
            props.Commit()?;
            tasks.AddObject(&link)?;
        }
        list.AddUserTasks(&tasks)?;
        list.CommitList()?;
    }
    Ok(())
}
fn set_value(key: &HSTRING, name: PCWSTR, v: &str) -> Result<()> {
    let v: Vec<u16> = v.encode_utf16().chain([0]).collect();
    // SAFETY: the pointer and length describe `v`.
    unsafe { RegSetKeyValueW(HKEY_CURRENT_USER, key, name, REG_SZ.0, Some(v.as_ptr() as _), (v.len() * 2) as u32).ok()? };
    Ok(())
}
fn value(root: HKEY, key: PCWSTR, name: PCWSTR) -> Option<String> {
    let mut b = [0u16; 256];
    let mut n = size_of_val(&b) as u32;
    // SAFETY: the pointer and length describe `b`.
    unsafe { RegGetValueW(root, key, name, RRF_RT_REG_SZ, None, Some(b.as_mut_ptr() as _), Some(&mut n)).ok().ok()? };
    Some(String::from_utf16_lossy(&b[..(n as usize / 2).saturating_sub(1)]))
}

/// Groups the window with its shortcut and quick actions on the taskbar. Before any window opens.
pub fn name_process() {
    // SAFETY: takes a text only.
    let _ = unsafe { SetCurrentProcessExplicitAppUserModelID(&HSTRING::from(APP_ID)) };
}

/// Whether this desktop can do global shortcuts at all.
pub fn has_shortcuts() -> bool {
    true
}

/// Runs shell calls on a thread of their own, since they need COM and may take a while.
fn shell<T: Send + 'static>(f: impl FnOnce() -> Result<T> + Send + 'static) -> Result<T> {
    std::thread::spawn(move || {
        // SAFETY: a fresh thread. It ends right after, so COM is left as it is.
        let _ = unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) };
        f()
    })
    .join()
    .map_err(|_| anyhow::anyhow!("Windows didn't answer"))?
}

/// Opens the file manager with this file selected.
pub fn show_in_folder(p: &Path) -> Result<()> {
    let p = wide(p);
    // SAFETY: the list is freed once, after use.
    shell(move || unsafe {
        let mut id = std::ptr::null_mut();
        SHParseDisplayName(&p, None, &mut id, 0, None)?;
        let r = SHOpenFolderAndSelectItems(id, None, 0);
        CoTaskMemFree(Some(id as _));
        Ok(r?)
    })
}
/// Opens a web address or file in whatever app the person uses for it.
pub fn open(uri: &str) -> Result<()> {
    let u = HSTRING::from(uri);
    // SAFETY: takes texts only.
    shell(move || {
        let r = unsafe { ShellExecuteW(None, w!("open"), &u, None, None, SW_SHOWNORMAL) };
        // Up to 32 is an error number, by long tradition.
        if r.0 as usize <= 32 { bail!("no app opens this") } else { Ok(()) }
    })
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Editor {
    pub id: String,
    pub name: String,
}
unsafe fn take(p: windows::core::PWSTR) -> String {
    // SAFETY: a text Windows made for the caller to free.
    unsafe {
        let s = p.to_string().unwrap_or_default();
        CoTaskMemFree(Some(p.0 as _));
        s
    }
}
fn handlers(ext: &str) -> Result<Vec<(Editor, IAssocHandler)>> {
    let mut out: Vec<(Editor, IAssocHandler)> = vec![];
    // SAFETY: called on a COM thread; every returned text is freed by `take`.
    unsafe {
        let all = SHAssocEnumHandlers(&HSTRING::from(ext), ASSOC_FILTER_RECOMMENDED)?;
        loop {
            let (mut one, mut n) = ([None], 0);
            if all.Next(&mut one, Some(&mut n)).is_err() || n == 0 {
                break;
            }
            let Some(h) = one[0].take() else { break };
            let (Ok(id), Ok(name)) = (h.GetName(), h.GetUIName()) else { continue };
            let e = Editor { id: take(id), name: take(name) };
            if !e.name.is_empty() && !e.id.to_lowercase().ends_with("fluidcamera.exe") && !out.iter().any(|o| o.0.id == e.id) {
                out.push((e, h));
            }
        }
    }
    Ok(out)
}
/// Installed apps that open photos (or videos), as Windows recommends them.
pub fn editors(video: bool) -> Vec<Editor> {
    shell(move || Ok(handlers(if video { ".mp4" } else { ".jpg" })?.into_iter().map(|h| h.0).collect())).unwrap_or_default()
}
/// Opens a copy in an editor, so the original stays as it is. The copy lies next to it, named "…_edit".
pub fn edit(p: &Path, app: &str) -> Result<PathBuf> {
    let ext = p.extension().unwrap_or_default().to_string_lossy().into_owned();
    let stem = p.file_stem().unwrap_or_default().to_string_lossy().into_owned();
    let mut to = p.with_file_name(format!("{stem}_edit.{ext}"));
    let mut n = 2;
    while to.exists() {
        to = p.with_file_name(format!("{stem}_edit{n}.{ext}"));
        n += 1;
    }
    let (from, copy, app) = (p.to_path_buf(), to.clone(), app.to_owned());
    // SAFETY: ordinary COM calls on a thread that is set up for them.
    shell(move || unsafe {
        let (_, h) = handlers(&format!(".{ext}"))?.into_iter().find(|h| h.0.id == app).context("that app isn't installed any more")?;
        std::fs::copy(&from, &copy)?;
        let item: IShellItem = SHCreateItemFromParsingName(&wide(&copy), None)?;
        let data: IDataObject = item.BindToHandler(None, &BHID_DataObject)?;
        Ok(h.Invoke(&data)?)
    })?;
    Ok(to)
}

/// Text on a page, read by Windows on this computer. It needs a language that Windows has text recognition for.
pub fn can_read_text() -> bool {
    OcrEngine::TryCreateFromUserProfileLanguages().is_ok()
}
pub fn read_text(jpeg: &Path) -> Result<String> {
    let max = OcrEngine::MaxImageDimension()?;
    let p = crate::frame::Rgb::from_file(jpeg)?.shrunk(max.min(4000));
    let px: Vec<u8> = p.px.chunks_exact(3).flat_map(|c| [c[2], c[1], c[0], 255]).collect();
    let w = DataWriter::new()?;
    w.WriteBytes(&px)?;
    let pic = SoftwareBitmap::CreateCopyFromBuffer(&w.DetachBuffer()?, BitmapPixelFormat::Bgra8, p.w as i32, p.h as i32)?;
    let r = OcrEngine::TryCreateFromUserProfileLanguages()?.RecognizeAsync(&pic)?.join()?;
    let lines: Vec<String> = r.Lines()?.into_iter().filter_map(|l| Some(l.Text().ok()?.to_string())).collect();
    Ok(lines.join("\n"))
}

/// Text about this computer for a bug report: versions and what is supported, nothing personal.
pub fn about_system(how: Install) -> String {
    let key = w!("SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion");
    let get = |n| value(HKEY_LOCAL_MACHINE, key, n).unwrap_or_default();
    let build = get(w!("CurrentBuildNumber"));
    // Windows 11 still calls itself 10 here; the build number tells.
    let name = if build.parse().unwrap_or(0) >= 22000 { "Windows 11" } else { "Windows 10" };
    format!("{name} {} (build {build})\nInstalled as: {how:?}\n{}", get(w!("DisplayVersion")), gst::version_string())
}

/// A short, soft click, at the volume Windows uses for its own sounds. Windows brings no shutter sound.
pub fn click() {
    use windows::Win32::Media::Audio::{PlaySoundW, SND_MEMORY, SND_NODEFAULT, SND_SYSTEM};
    std::thread::spawn(|| {
        let wav = click_wav();
        // SAFETY: `wav` is a whole WAV file and lives until the sound has ended, since this call waits for that.
        unsafe { PlaySoundW(PCWSTR(wav.as_ptr() as _), None, SND_MEMORY | SND_NODEFAULT | SND_SYSTEM) }.ok()
    });
}
fn click_wav() -> Vec<u8> {
    const RATE: usize = 44100;
    let (mut noise, mut low) = (0x2545_f491u32, 0.0);
    // Two bursts of soft noise, like a shutter that opens and closes.
    let sound: Vec<i16> = (0..RATE / 8)
        .map(|n| {
            noise ^= noise << 13;
            noise ^= noise >> 17;
            noise ^= noise << 5;
            low += ((noise as f64 / u32::MAX as f64 - 0.5) - low) * 0.45;
            let t = n as f64 / RATE as f64;
            let burst = |at: f64, long: f64| if t < at { 0.0 } else { (-(t - at) / long).exp() };
            (low * (burst(0.0, 0.006) + 0.7 * burst(0.055, 0.009)) * 26000.0) as i16
        })
        .collect();
    let size = sound.len() as u32 * 2;
    let mut w = b"RIFF".to_vec();
    w.extend((36 + size).to_le_bytes());
    w.extend(b"WAVEfmt ");
    w.extend(16u32.to_le_bytes());
    w.extend([1u16, 1].iter().flat_map(|v| v.to_le_bytes()));
    w.extend([RATE as u32, RATE as u32 * 2].iter().flat_map(|v| v.to_le_bytes()));
    w.extend([2u16, 16].iter().flat_map(|v| v.to_le_bytes()));
    w.extend(b"data");
    w.extend(size.to_le_bytes());
    w.extend(sound.iter().flat_map(|v| v.to_le_bytes()));
    w
}

/// Whether a camera is part of the computer, from what Windows says about the port it is on.
pub fn camera_place(path: &str) -> &'static str {
    use windows::Win32::Devices::DeviceAndDriverInstallation::*;
    use windows::Win32::Devices::Properties::{DEVPKEY_Device_InLocalMachineContainer, DEVPKEY_Device_InstanceId, DEVPROPTYPE};
    let p = path.to_lowercase();
    if p.contains("\\swd#") || p.contains("\\root#") {
        return "Virtual";
    }
    let inside = || -> Option<bool> {
        let (mut id, mut size, mut kind, mut node) = ([0u16; 512], 1024, DEVPROPTYPE::default(), 0);
        // SAFETY: every pointer is to a local of the size that is passed with it.
        unsafe {
            let r = CM_Get_Device_Interface_PropertyW(&HSTRING::from(path), &DEVPKEY_Device_InstanceId, &mut kind, Some(id.as_mut_ptr() as _), &mut size, 0);
            if r != CR_SUCCESS || CM_Locate_DevNodeW(&mut node, PCWSTR(id.as_ptr()), CM_LOCATE_DEVNODE_NORMAL) != CR_SUCCESS {
                return None;
            }
            let (mut yes, mut size) = (0u8, 1);
            let r = CM_Get_DevNode_PropertyW(node, &DEVPKEY_Device_InLocalMachineContainer, &mut kind, Some(&mut yes), &mut size, 0);
            (r == CR_SUCCESS).then_some(yes != 0)
        }
    };
    match inside() {
        Some(true) => "Built in",
        _ if p.contains("\\usb#") => "USB",
        _ => "Built in",
    }
}

/// The person's own Pictures or Videos folder, wherever they keep it.
pub fn known_folder(video: bool) -> Option<PathBuf> {
    let id = if video { FOLDERID_Videos } else { FOLDERID_Pictures };
    // SAFETY: the text is freed by `take`.
    let p = unsafe { take(SHGetKnownFolderPath(&id, KF_FLAG_DEFAULT, None::<HANDLE>).ok()?) };
    (!p.is_empty()).then(|| p.into())
}

/// Free space on the drive that `p` is on, in bytes.
pub fn free_space(p: &Path) -> u64 {
    let mut n = 0;
    // SAFETY: writes one number.
    match unsafe { windows::Win32::Storage::FileSystem::GetDiskFreeSpaceExW(&wide(p), Some(&mut n), None, None) } {
        Ok(()) => n,
        Err(_) => u64::MAX,
    }
}

/// Lets `fluidcamera --version` answer in the terminal it was typed in; a windowed program has none of its own.
pub fn use_terminal() {
    use windows::Win32::System::Console::{ATTACH_PARENT_PROCESS, AttachConsole};
    // SAFETY: takes a number only. Fails when there is no terminal, which is fine.
    let _ = unsafe { AttachConsole(ATTACH_PARENT_PROCESS) };
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn camera_names_stay_text() {
        let t = toast("A \"b\"", "<b>Cam</b> & co", &[("stop".into(), "Stop".into()), ("default".into(), "Open".into())], true);
        assert!(t.contains("&lt;b&gt;Cam&lt;/b&gt; &amp; co") && t.contains("A &quot;b&quot;"));
        assert!(t.contains("arguments=\"stop\"") && !t.contains("default"));
        XmlDocument::new().unwrap().LoadXml(&HSTRING::from(t)).unwrap();
    }

    #[test]
    fn the_click_is_a_wav_file() {
        let w = click_wav();
        assert_eq!(u32::from_le_bytes(w[4..8].try_into().unwrap()) as usize, w.len() - 8);
        assert!(w[44..].iter().any(|b| *b != 0));
    }

    #[test]
    fn a_second_copy_hands_its_command_over() {
        let (tx, rx) = mpsc::channel();
        let first = Desktop::start(
            None,
            Arc::new(move |s| {
                let _ = tx.send(s);
            }),
        );
        assert!(first.is_some());
        assert!(Desktop::start(Some("bg-video"), Arc::new(|_| panic!("the second copy must not run"))).is_none());
        assert_eq!(rx.recv_timeout(Duration::from_secs(3)).unwrap(), Said::Do("bg-video".into()));
        first.as_ref().unwrap().bind_shortcuts();
        assert!(matches!(rx.recv_timeout(Duration::from_secs(3)).unwrap(), Said::Keys(k) if k.len() == 4));
        first.as_ref().unwrap().bind_shortcuts();
        assert_eq!(rx.recv_timeout(Duration::from_secs(3)).unwrap(), Said::Keys(vec![]));
    }

    #[test]
    fn finds_the_persons_folders() {
        assert!(known_folder(false).is_some_and(|p| p.is_absolute()));
        assert!(known_folder(true).is_some_and(|p| p.is_absolute()));
        assert!(about_system(Install::Dev).starts_with("Windows 1"));
    }
}
