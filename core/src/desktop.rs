//! The Linux desktop around the app, over D-Bus: one running copy, notifications with buttons, staying
//! awake while recording, global shortcuts, and handing files to other apps.
use crate::updates::Install;
use anyhow::{Context, Result};
use gio::glib;
use gio::prelude::*;
use glib::variant::{ObjectPath, ToVariant};
use glib::{Variant, VariantDict, VariantTy};
use serde::Serialize;
use std::cell::RefCell;
use std::collections::HashMap;
use std::os::fd::{FromRawFd, OwnedFd};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::{Arc, Mutex, mpsc};
use std::time::Duration;

pub const APP_ID: &str = "io.github.lin8x.fluidcamera";
const APP_PATH: &str = "/io/github/lin8x/fluidcamera";
const FACE: &str = "<node><interface name='io.github.lin8x.fluidcamera'><method name='Do'><arg type='s' direction='in'/></method></interface></node>";
const PORTAL: (&str, &str) = ("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop");
const SHORTCUTS: &str = "org.freedesktop.portal.GlobalShortcuts";

/// Something the desktop tells the app.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Said {
    /// From the taskbar's quick actions, a second start, a notification button or a global shortcut.
    Do(String),
    /// The computer is about to sleep: save now.
    Sleep,
    /// The global shortcuts as the desktop has them now: action and key text.
    Keys(Vec<(String, String)>),
}

/// The global shortcuts, with the keys suggested to the desktop. The person confirms or changes them there.
pub const ACTIONS: [(&str, &str, &str); 4] = [
    ("photo", "Take photo", "LOGO+SHIFT+p"),
    ("bg-video", "Start or stop background video", "LOGO+SHIFT+r"),
    ("bg-photos", "Start or stop background photos", ""),
    ("mini", "Show or hide the mini preview", ""),
];

/// The desktop connection. Lives on its own thread; every call here returns at once.
pub struct Desktop {
    context: glib::MainContext,
    quit: glib::MainLoop,
    awake: Mutex<Option<OwnedFd>>,
}

// The bus belongs to the desktop thread; work for it is sent there.
thread_local!(static BUS: RefCell<Option<Rc<Bus>>> = const { RefCell::new(None) });
struct Bus {
    session: Option<gio::DBusConnection>,
    say: Arc<dyn Fn(Said) + Send + Sync>,
    note: RefCell<u32>,
    session_path: RefCell<Option<String>>,
    keep: RefCell<Vec<gio::SignalSubscription>>,
}

impl Desktop {
    /// Connects. Returns None if another copy is running; `command` was handed to it.
    pub fn start(command: Option<&str>, say: Arc<dyn Fn(Said) + Send + Sync>) -> Option<Self> {
        let context = glib::MainContext::new();
        let quit = glib::MainLoop::new(Some(&context), false);
        let (tx, rx) = mpsc::channel();
        let (c, q, command) = (context.clone(), quit.clone(), command.map(str::to_owned));
        std::thread::Builder::new()
            .name("desktop".into())
            .spawn(move || {
                let _ = c.clone().with_thread_default(|| {
                    let session = gio::bus_get_sync(gio::BusType::Session, gio::Cancellable::NONE).ok();
                    if let Some(b) = &session
                        && !own_name(b)
                    {
                        let what = command.unwrap_or_else(|| "open".into());
                        let _ = call(b, (APP_ID, APP_PATH), APP_ID, "Do", Some(&(what,).to_variant()));
                        let _ = tx.send(None);
                        return;
                    }
                    let bus = Rc::new(Bus { session, say, note: RefCell::new(0), session_path: RefCell::new(None), keep: RefCell::new(vec![]) });
                    bus.listen();
                    BUS.with(|k| *k.borrow_mut() = Some(bus));
                    let _ = tx.send(Some(()));
                    q.run();
                });
            })
            .ok()?;
        rx.recv().ok()??;
        Some(Self { context, quit, awake: Mutex::new(None) })
    }

    fn run(&self, j: impl FnOnce(&Rc<Bus>) + Send + 'static) {
        self.context.invoke(move || {
            let bus = BUS.with(|b| b.borrow().clone());
            if let Some(b) = bus {
                j(&b);
            }
        });
    }

    /// Shows a notification, replacing the last one. `buttons` are (action, text); "open" is the click itself.
    pub fn notify(&self, title: &str, body: &str, buttons: Vec<(String, String)>, stay: bool) {
        let (title, body) = (title.to_owned(), escape(body));
        self.run(move |b| {
            let hints = VariantDict::new(None);
            hints.insert("desktop-entry", APP_ID);
            // A running recording's note stays until it ends and isn't repeated in the history.
            if stay {
                hints.insert("resident", true);
                hints.insert("urgency", 2u8);
                hints.insert("suppress-sound", true);
            }
            let acts: Vec<String> = buttons.into_iter().flat_map(|(a, t)| [a, t]).collect();
            let args = Variant::tuple_from_iter([
                "FluidCamera".to_variant(),
                b.note.borrow().to_variant(),
                APP_ID.to_variant(),
                title.to_variant(),
                body.to_variant(),
                acts.to_variant(),
                hints.end(),
                (if stay { 0i32 } else { 8000 }).to_variant(),
            ]);
            let Some(s) = &b.session else { return };
            let n = call(s, ("org.freedesktop.Notifications", "/org/freedesktop/Notifications"), "org.freedesktop.Notifications", "Notify", Some(&args));
            if let Err(e) = &n {
                eprintln!("notification: {e:#}");
            }
            let n = n.ok();
            if let Some((id,)) = n.and_then(|v| v.get::<(u32,)>()) {
                *b.note.borrow_mut() = id;
            }
        });
    }
    pub fn clear_note(&self) {
        self.run(|b| {
            let id = b.note.replace(0);
            if let (true, Some(s)) = (id != 0, &b.session) {
                let _ = call(
                    s,
                    ("org.freedesktop.Notifications", "/org/freedesktop/Notifications"),
                    "org.freedesktop.Notifications",
                    "CloseNotification",
                    Some(&(id,).to_variant()),
                );
            }
        });
    }

    /// Keeps the computer awake while recording. Closing a laptop's lid still puts it to sleep; the recording
    /// is told first ([`Said::Sleep`]) and gets a moment to save.
    pub fn stay_awake(&self, on: bool) {
        let mut a = self.awake.lock().unwrap();
        if !on {
            *a = None;
        } else if a.is_none() {
            *a = inhibit("sleep:idle", "block").ok();
        }
    }

    /// Asks the desktop to turn the global shortcuts on. It shows its own window the first time.
    pub fn bind_shortcuts(&self) {
        self.run(|b| {
            if let Err(e) = b.clone().shortcuts() {
                eprintln!("shortcuts: {e:#}");
                (b.say)(Said::Keys(vec![]));
            }
        });
    }
}
impl Drop for Desktop {
    fn drop(&mut self) {
        let q = self.quit.clone();
        self.context.invoke(move || q.quit());
    }
}

fn call(b: &gio::DBusConnection, at: (&str, &str), face: &str, method: &str, args: Option<&Variant>) -> Result<Variant> {
    Ok(b.call_sync(Some(at.0), at.1, face, method, args, None, gio::DBusCallFlags::NONE, 10_000, gio::Cancellable::NONE)?)
}

/// True if this is now the one running copy.
fn own_name(b: &gio::DBusConnection) -> bool {
    const DO_NOT_QUEUE: u32 = 4;
    let r = call(b, ("org.freedesktop.DBus", "/org/freedesktop/DBus"), "org.freedesktop.DBus", "RequestName", Some(&(APP_ID, DO_NOT_QUEUE).to_variant()));
    // 1: we own it. 3: someone else does. Anything odd: run anyway.
    r.ok().and_then(|v| v.get::<(u32,)>()).is_none_or(|(c,)| c != 3)
}

fn inhibit(what: &str, mode: &str) -> Result<OwnedFd> {
    let b = gio::bus_get_sync(gio::BusType::System, gio::Cancellable::NONE)?;
    let args = (what, "FluidCamera", "Recording", mode).to_variant();
    let (v, fds) = b.call_with_unix_fd_list_sync(
        Some("org.freedesktop.login1"),
        "/org/freedesktop/login1",
        "org.freedesktop.login1.Manager",
        "Inhibit",
        Some(&args),
        None,
        gio::DBusCallFlags::NONE,
        3000,
        gio::UnixFDList::NONE,
        gio::Cancellable::NONE,
    )?;
    let i = v.child_value(0).get::<glib::variant::Handle>().context("no handle")?.0;
    // SAFETY: steal_fds hands these over; nothing else closes them.
    let mut l: Vec<OwnedFd> = fds.context("no handle")?.steal_fds().into_iter().map(|f| unsafe { OwnedFd::from_raw_fd(f) }).collect();
    anyhow::ensure!((0..l.len() as i32).contains(&i), "no handle");
    Ok(l.swap_remove(i as usize))
}

impl Bus {
    fn listen(self: &Rc<Self>) {
        let mut keep = self.keep.borrow_mut();
        if let Some(s) = &self.session {
            if let Some(i) = gio::DBusNodeInfo::for_xml(FACE).ok().and_then(|n| n.lookup_interface(APP_ID)) {
                let say = self.say.clone();
                let _ = s
                    .register_object(APP_PATH, &i)
                    .method_call(move |_, _, _, _, _, args, reply| {
                        if let Some((what,)) = args.get::<(String,)>() {
                            say(Said::Do(what));
                        }
                        reply.return_value(None);
                    })
                    .build();
            }
            let me = Rc::downgrade(self);
            keep.push(s.subscribe_to_signal(None, Some("org.freedesktop.Notifications"), Some("ActionInvoked"), None, None, gio::DBusSignalFlags::NONE, move |m| {
                if let (Some(b), Some((id, a))) = (me.upgrade(), m.parameters.get::<(u32, String)>())
                    && id == *b.note.borrow()
                {
                    (b.say)(Said::Do(if a == "default" { "open".into() } else { a }));
                }
            }));
        }
        // logind: a short delay before sleep, long enough to finish a file.
        if let Ok(sys) = gio::bus_get_sync(gio::BusType::System, gio::Cancellable::NONE) {
            let say = self.say.clone();
            let delay = RefCell::new(inhibit("sleep", "delay").ok());
            keep.push(sys.subscribe_to_signal(
                Some("org.freedesktop.login1"),
                Some("org.freedesktop.login1.Manager"),
                Some("PrepareForSleep"),
                None,
                None,
                gio::DBusSignalFlags::NONE,
                move |m| {
                    if m.parameters.get::<(bool,)>() == Some((true,)) {
                        // Returns once the recording is saved; only then may the computer sleep.
                        say(Said::Sleep);
                        *delay.borrow_mut() = None;
                    } else {
                        *delay.borrow_mut() = inhibit("sleep", "delay").ok();
                    }
                },
            ));
        }
    }

    /// Calls a portal method and runs `then` with its answer, which comes later as a signal.
    fn portal(self: &Rc<Self>, method: &str, args: impl FnOnce(&str) -> Variant, then: impl FnOnce(&Rc<Self>, Option<VariantDict>) + 'static) -> Result<()> {
        let s = self.session.clone().context("no session bus")?;
        let token = format!("fc{}", rand::random::<u32>());
        let me = s.unique_name().context("no name")?.trim_start_matches(':').replace('.', "_");
        let path = format!("/org/freedesktop/portal/desktop/request/{me}/{token}");
        let (this, then) = (Rc::downgrade(self), RefCell::new(Some(then)));
        self.keep.borrow_mut().push(s.subscribe_to_signal(
            Some(PORTAL.0),
            Some("org.freedesktop.portal.Request"),
            Some("Response"),
            Some(&path),
            None,
            gio::DBusSignalFlags::NONE,
            move |m| {
                if let (Some(b), Some(t)) = (this.upgrade(), then.borrow_mut().take()) {
                    let ok = m.parameters.child_value(0).get::<u32>() == Some(0);
                    t(&b, ok.then(|| VariantDict::new(Some(&m.parameters.child_value(1)))));
                }
            },
        ));
        call(&s, PORTAL, SHORTCUTS, method, Some(&args(&token)))?;
        Ok(())
    }

    fn shortcuts(self: Rc<Self>) -> Result<()> {
        if let Some(p) = self.session_path.borrow().clone() {
            return self.clone().change(&p);
        }
        let s = self.session.clone().context("no session bus")?;
        // Tells newer portals which app this is; older ones don't have it.
        let reg = (APP_ID, HashMap::<String, Variant>::new()).to_variant();
        let _ = call(&s, PORTAL, "org.freedesktop.host.portal.Registry", "Register", Some(&reg));
        let me = Rc::downgrade(&self);
        self.keep.borrow_mut().push(s.subscribe_to_signal(Some(PORTAL.0), Some(SHORTCUTS), None, None, None, gio::DBusSignalFlags::NONE, move |m| {
            let Some(b) = me.upgrade() else { return };
            match m.signal_name {
                "Activated" => {
                    if let Some(id) = m.parameters.child_value(1).get::<String>() {
                        (b.say)(Said::Do(id));
                    }
                }
                "ShortcutsChanged" => (b.say)(Said::Keys(keys(&m.parameters.child_value(1)))),
                _ => {}
            }
        }));
        let args = |t: &str| {
            let o = VariantDict::new(None);
            o.insert("handle_token", t);
            o.insert("session_handle_token", "fluidcamera");
            Variant::tuple_from_iter([o.end()])
        };
        self.portal("CreateSession", args, |b, r| {
            let path = r.and_then(|r| r.lookup::<String>("session_handle").ok().flatten());
            let done = path.map(|p| {
                *b.session_path.borrow_mut() = Some(p.clone());
                b.bind(&p)
            });
            if !matches!(done, Some(Ok(()))) {
                (b.say)(Said::Keys(vec![]));
            }
        })
    }

    fn bind(self: &Rc<Self>, session: &str) -> Result<()> {
        let list: Vec<Variant> = ACTIONS
            .iter()
            .map(|(id, text, key)| {
                let d = VariantDict::new(None);
                d.insert("description", *text);
                if !key.is_empty() {
                    d.insert("preferred_trigger", *key);
                }
                Variant::tuple_from_iter([id.to_variant(), d.end()])
            })
            .collect();
        let session = ObjectPath::try_from(session.to_owned()).ok().context("bad session")?;
        let args = move |t: &str| {
            let o = VariantDict::new(None);
            o.insert("handle_token", t);
            let list = Variant::array_from_iter_with_type(VariantTy::new("(sa{sv})").expect("valid"), list);
            Variant::tuple_from_iter([session.to_variant(), list, "".to_variant(), o.end()])
        };
        self.portal("BindShortcuts", args, |b, r| {
            let l = r.and_then(|r| r.lookup_value("shortcuts", None)).map(|v| keys(&v)).unwrap_or_default();
            (b.say)(Said::Keys(l));
        })
    }

    /// Opens the desktop's own place for changing the keys.
    fn change(self: Rc<Self>, session: &str) -> Result<()> {
        let s = self.session.clone().context("no session bus")?;
        let session = ObjectPath::try_from(session.to_owned()).ok().context("bad session")?;
        let args = Variant::tuple_from_iter([session.to_variant(), "".to_variant(), VariantDict::new(None).end()]);
        if call(&s, PORTAL, SHORTCUTS, "ConfigureShortcuts", Some(&args)).is_err() {
            std::process::Command::new("systemsettings").arg("kcm_keys").spawn().context("no shortcut settings here")?;
        }
        Ok(())
    }
}

/// `a(sa{sv})` as (action, key text).
fn keys(v: &Variant) -> Vec<(String, String)> {
    v.iter()
        .filter_map(|e| {
            let d = VariantDict::new(Some(&e.child_value(1)));
            Some((e.child_value(0).get::<String>()?, d.lookup::<String>("trigger_description").ok().flatten().unwrap_or_default()))
        })
        .collect()
}

/// Whether this desktop can do global shortcuts at all.
pub fn has_shortcuts() -> bool {
    let Ok(b) = gio::bus_get_sync(gio::BusType::Session, gio::Cancellable::NONE) else { return false };
    call(&b, PORTAL, "org.freedesktop.DBus.Properties", "Get", Some(&(SHORTCUTS, "version").to_variant())).is_ok()
}

/// Notification text is a small markup language, so a camera called "<b>" has to stay text.
fn escape(t: &str) -> String {
    t.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}

/// Opens the file manager with this file selected.
pub fn show_in_folder(p: &Path) -> Result<()> {
    let uri = glib::filename_to_uri(p, None)?;
    let b = gio::bus_get_sync(gio::BusType::Session, gio::Cancellable::NONE)?;
    let args = (vec![uri.as_str()], "").to_variant();
    if call(&b, ("org.freedesktop.FileManager1", "/org/freedesktop/FileManager1"), "org.freedesktop.FileManager1", "ShowItems", Some(&args)).is_err() {
        open(&glib::filename_to_uri(p.parent().context("no folder")?, None)?)?;
    }
    Ok(())
}
/// Opens a web address or file in whatever app the person uses for it.
pub fn open(uri: &str) -> Result<()> {
    Ok(gio::AppInfo::launch_default_for_uri(uri, gio::AppLaunchContext::NONE)?)
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Editor {
    pub id: String,
    pub name: String,
}
/// Installed apps that open photos (or videos), the desktop's favourite first.
pub fn editors(video: bool) -> Vec<Editor> {
    let mime = if video { "video/mp4" } else { "image/jpeg" };
    let mut l: Vec<Editor> = vec![];
    for a in gio::AppInfo::recommended_for_type(mime).into_iter().chain(gio::AppInfo::all_for_type(mime)) {
        if let Some(id) = a.id().map(|i| i.to_string())
            && a.should_show()
            && !id.starts_with(APP_ID)
            && !l.iter().any(|e| e.id == id)
        {
            l.push(Editor { id, name: a.name().to_string() });
        }
    }
    l
}
/// Opens a copy in an editor, so the original stays as it is. The copy lies next to it, named "… (edit)".
pub fn edit(p: &Path, app: &str) -> Result<PathBuf> {
    let a = gio::AppInfo::all().into_iter().find(|a| a.id().is_some_and(|i| i == app)).context("that app isn't installed any more")?;
    let ext = p.extension().unwrap_or_default().to_string_lossy().into_owned();
    let stem = p.file_stem().unwrap_or_default().to_string_lossy().into_owned();
    let mut to = p.with_file_name(format!("{stem}_edit.{ext}"));
    let mut n = 2;
    while to.exists() {
        to = p.with_file_name(format!("{stem}_edit{n}.{ext}"));
        n += 1;
    }
    std::fs::copy(p, &to)?;
    a.launch(&[gio::File::for_path(&to)], gio::AppLaunchContext::NONE)?;
    Ok(to)
}

/// Text on a page, read by Tesseract on this computer. None if it isn't installed.
pub fn can_read_text() -> bool {
    glib::find_program_in_path("tesseract").is_some()
}
pub fn read_text(jpeg: &Path) -> Result<String> {
    let mut c = std::process::Command::new("tesseract")
        .arg(jpeg)
        .arg("stdout")
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::null())
        .stdin(std::process::Stdio::null())
        .spawn()?;
    let out = c.stdout.take().context("no output")?;
    let reader = std::thread::spawn(move || std::io::read_to_string(out));
    for _ in 0..600 {
        if c.try_wait()?.is_some() {
            return Ok(reader.join().ok().context("reading failed")??.trim().to_string());
        }
        std::thread::sleep(Duration::from_millis(100));
    }
    c.kill()?;
    anyhow::bail!("reading the text took too long")
}

/// Text about this computer for a bug report: versions and what is supported, nothing personal.
pub fn about_system(how: Install) -> String {
    let os = std::fs::read_to_string("/etc/os-release").unwrap_or_default();
    let name = os.lines().find_map(|l| l.strip_prefix("PRETTY_NAME=")).unwrap_or("Linux").trim_matches('"').to_string();
    let env = |k| std::env::var(k).unwrap_or_default();
    format!("{name}\nDesktop: {} ({})\nInstalled as: {how:?}\n{}", env("XDG_CURRENT_DESKTOP"), env("XDG_SESSION_TYPE"), gst::version_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn camera_names_stay_text() {
        assert_eq!(escape("<b>Cam</b> & co"), "&lt;b&gt;Cam&lt;/b&gt; &amp; co");
    }

    #[test]
    fn reads_the_portals_key_list() {
        let d = VariantDict::new(None);
        d.insert("trigger_description", "Meta+Shift+P");
        let e = Variant::tuple_from_iter(["photo".to_variant(), d.end()]);
        let v = Variant::array_from_iter_with_type(VariantTy::new("(sa{sv})").unwrap(), [e]);
        assert_eq!(keys(&v), [("photo".into(), "Meta+Shift+P".into())]);
    }

    /// Run under dbus-run-session by scripts/test.sh; without a bus there is nothing to test.
    #[test]
    fn a_second_copy_hands_its_command_over() {
        if std::env::var_os("DBUS_SESSION_BUS_ADDRESS").is_none() {
            return;
        }
        let (tx, rx) = mpsc::channel();
        let first = Desktop::start(
            None,
            Arc::new(move |s| {
                let _ = tx.send(s);
            }),
        );
        assert!(first.is_some());
        // GIO shares one connection per process, so the second copy is played by a direct call.
        let b = gio::DBusConnection::for_address_sync(
            &std::env::var("DBUS_SESSION_BUS_ADDRESS").unwrap(),
            gio::DBusConnectionFlags::AUTHENTICATION_CLIENT | gio::DBusConnectionFlags::MESSAGE_BUS_CONNECTION,
            None,
            gio::Cancellable::NONE,
        )
        .unwrap();
        assert!(!own_name(&b));
        call(&b, (APP_ID, APP_PATH), APP_ID, "Do", Some(&("bg-video",).to_variant())).unwrap();
        assert_eq!(rx.recv_timeout(Duration::from_secs(3)).unwrap(), Said::Do("bg-video".into()));
    }
}
