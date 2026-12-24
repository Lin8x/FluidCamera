//! Runs everything the window shows. The window sends commands with [`Engine::call`] and gets events back;
//! both are JSON, so any user interface can sit on top.
//!
//! Opening and closing cameras takes time, so that happens on one worker thread, in order. Commands return
//! at once. Camera frames arrive on the camera's own thread and are only ever shared, never waited for.
use crate::camera::{Capture, Trouble};
use crate::controls;
use crate::desktop::{self, Desktop, Said};
use crate::devices::{Camera, Devices, Quality, Source, Watch};
use crate::frame::{Adjust, Composer, Dual, Frame, Look, Rgb, SHAPES, Stamp, overlay, shaped};
use crate::library;
use crate::lock::{self, Lock, Try};
use crate::photo::{self, Details};
use crate::play::{Player, shutter_sound};
use crate::record::{ENCODERS, Mic, Pace, Plan, Recorder, extension};
use crate::scan::{self, Page, Quad, Style};
use crate::settings::{Settings, cache_dir, config_dir, data_dir};
use crate::updates::{self, GitHub, Install, Release};
use crate::{camera, qr};
use anyhow::{Context, Result, bail};
use gst_video::prelude::*;
use serde_json::{Map, Value, json};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering::SeqCst};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, RwLock, mpsc};
use std::time::{Duration, Instant};

pub type Emit = Box<dyn Fn(&str, Value) + Send + Sync>;
/// Draws a photo frame as a see-through picture: (frame id, width, height) to RGBA bytes.
pub type Art = Box<dyn Fn(&str, u32, u32) -> Option<Vec<u8>> + Send + Sync>;

/// Where pictures go to be shown. The window draws whichever is newest when it next paints.
#[derive(Default)]
pub struct View {
    now: Mutex<(Option<Arc<Frame>>, u64)>,
    wake: OnceLock<Box<dyn Fn() + Send + Sync>>,
}
impl View {
    pub fn on_change(&self, f: impl Fn() + Send + Sync + 'static) {
        let _ = self.wake.set(Box::new(f));
    }
    pub fn latest(&self) -> (Option<Arc<Frame>>, u64) {
        self.now.lock().unwrap().clone()
    }
    pub fn set(&self, f: Option<Arc<Frame>>) {
        {
            let mut n = self.now.lock().unwrap();
            if f.is_none() && n.0.is_none() {
                return;
            }
            *n = (f, n.1 + 1);
        }
        if let Some(w) = self.wake.get() {
            w();
        }
    }
}
pub const MAIN: usize = 0;
pub const SECOND: usize = 1;
pub const PLAYER: usize = 2;

const WARN_SPACE: u64 = 1_000_000_000;
const STOP_SPACE: u64 = 100_000_000;
/// Loop recording keeps the last half hour, in files of five minutes.
const RING: (u32, u32) = (300, 6);
const DAY: i64 = 24 * 3600;

/// What the camera thread needs for every frame.
#[derive(Clone, Default)]
struct Live {
    look: Look,
    adjust: Adjust,
}

struct St {
    set: Settings,
    dev: Devices,
    /// The window shows the camera right now.
    showing: bool,
    /// Something without a window needs the camera (a quick photo, a recording that is starting).
    needed: u32,
    trouble: Option<Trouble>,
    live: bool,
    frame: String,
    controls: Vec<(controls::Control, u8)>,
    unlocked: bool,
    keys: Vec<(String, String)>,
    pages: Vec<(Page, PathBuf)>,
    next_page: u32,
    update: Value,
    found: Option<Release>,
}

#[derive(Default)]
struct Cams {
    main: Option<(Camera, Quality, Capture)>,
    second: Option<(Camera, Capture)>,
}

struct Rec {
    background: bool,
    recorder: Option<Recorder>,
    composer: Composer,
    stamp: Option<Stamp>,
    /// Kept open while recording; dropping it closes the microphone.
    mic: Option<Mic>,
    count: u32,
    /// Next photo or timelapse frame.
    next: Option<gst::ClockTime>,
    paused: bool,
    busy: Vec<PathBuf>,
}

/// Someone waiting for the next few frames.
struct Shots {
    need: usize,
    skip: u32,
    gap: gst::ClockTime,
    got: Vec<Arc<Frame>>,
    done: mpsc::Sender<Vec<Arc<Frame>>>,
}

/// Locks are always taken in this order, never the other way round: `cams`, `rec`, `live`, `st`. The others
/// are held for one statement only.
struct Inner {
    emit: Emit,
    art: Art,
    views: [View; 3],
    st: Mutex<St>,
    live: RwLock<Live>,
    cams: Mutex<Cams>,
    /// Counts camera starts, so that news from a camera that was already closed is ignored.
    turn: AtomicU64,
    rec: Mutex<Option<Rec>>,
    shots: Mutex<Vec<Shots>>,
    look_at: Mutex<Option<mpsc::SyncSender<Arc<Frame>>>>,
    work: Mutex<mpsc::Sender<Work>>,
    watch: Mutex<Option<Watch>>,
    desktop: OnceLock<Option<Desktop>>,
    meter: Mutex<Option<Mic>>,
    player: Mutex<Option<Player>>,
    sent: Mutex<Map<String, Value>>,
    lock: Lock,
    how: Install,
    file: PathBuf,
    pages_dir: PathBuf,
    updating: AtomicBool,
    /// Photos and scans being taken or written right now. Quitting waits for them.
    saving: Arc<()>,
    version: String,
    official: OnceLock<bool>,
}
type Work = Box<dyn FnOnce(&Arc<Inner>) + Send>;

#[derive(Clone)]
pub struct Engine(Arc<Inner>);

fn text<'a>(a: &'a Value, k: &str) -> Result<&'a str> {
    a[k].as_str().with_context(|| format!("{k} is missing"))
}

impl Engine {
    /// Starts the core. Returns None when another copy is already running (it was told `command`).
    pub fn start(version: &str, command: Option<&str>, emit: Emit, art: Art) -> Option<Self> {
        let _ = gst::init();
        let slot: Arc<OnceLock<std::sync::Weak<Inner>>> = Default::default();
        let s2 = slot.clone();
        // One running copy is a matter for the desktop; tests run many.
        let alone = std::env::var_os("FLUIDCAMERA_NO_DESKTOP").is_some();
        let desk = if alone {
            None
        } else {
            Some(Desktop::start(
                command,
                Arc::new(move |s| {
                    if let Some(i) = s2.get().and_then(|w| w.upgrade()) {
                        i.said(s);
                    }
                }),
            )?)
        };
        let file = config_dir().join("settings.json");
        let mut set = Settings::load(&file);
        if set.open_with != "last" {
            (set.category, set.mode) = ("photo".into(), "photo".into());
        }
        let (tx, rx) = mpsc::channel::<Work>();
        let runtime = std::env::var_os("XDG_RUNTIME_DIR").map(PathBuf::from).unwrap_or_else(cache_dir);
        let st = St {
            set,
            dev: Devices::default(),
            showing: false,
            needed: 0,
            trouble: None,
            live: false,
            frame: String::new(),
            controls: vec![],
            unlocked: false,
            keys: vec![],
            pages: vec![],
            next_page: 0,
            update: Value::Null,
            found: None,
        };
        let i = Arc::new(Inner {
            emit,
            art,
            views: Default::default(),
            live: RwLock::new(Live { look: Look { shape: st.set.shape, zoom: 1.0, dual: Dual::Off }, adjust: Adjust::default() }),
            st: Mutex::new(st),
            cams: Default::default(),
            turn: AtomicU64::new(0),
            rec: Mutex::new(None),
            shots: Mutex::new(vec![]),
            look_at: Mutex::new(None),
            work: Mutex::new(tx),
            watch: Mutex::new(None),
            desktop: OnceLock::from(desk),
            meter: Mutex::new(None),
            player: Mutex::new(None),
            sent: Default::default(),
            lock: Lock::new(config_dir().join("lock.json")),
            how: Install::detect(),
            file,
            pages_dir: runtime.join(format!("fluidcamera-{}", std::process::id())),
            updating: AtomicBool::new(false),
            saving: Arc::new(()),
            version: version.into(),
            official: OnceLock::new(),
        });
        let _ = slot.set(Arc::downgrade(&i));
        let weak = Arc::downgrade(&i);
        std::thread::Builder::new()
            .name("cameras".into())
            .spawn(move || {
                while let Ok(w) = rx.recv() {
                    let Some(i) = weak.upgrade() else { break };
                    w(&i);
                }
            })
            .ok()?;
        // Looking for cameras takes a moment; the window doesn't wait for it.
        i.work(|i| i.look_for_cameras());
        // Windows forgets the shortcuts when the program ends.
        if cfg!(windows)
            && i.st().set.shortcuts
            && let Some(d) = i.desk()
        {
            d.bind_shortcuts();
        }
        let i2 = i.clone();
        std::thread::spawn(move || {
            #[cfg(windows)]
            updates::tidy();
            i2.push();
            i2.latest();
            i2.auto_check();
        });
        Some(Self(i))
    }

    pub fn view(&self, n: usize) -> &View {
        &self.0.views[n]
    }

    /// Runs a command. Anything slow answers later with an event.
    pub fn call(&self, cmd: &str, a: &Value) -> Value {
        match self.0.command(cmd, a) {
            Ok(v) => v,
            Err(e) => {
                eprintln!("{cmd}: {e:#}");
                json!({ "error": format!("{e:#}") })
            }
        }
    }

    /// Saves whatever is being recorded and lets go of the cameras. Waits until that is done.
    pub fn shutdown(&self) {
        let end = Instant::now() + Duration::from_secs(15);
        while Arc::strong_count(&self.0.saving) > 1 && Instant::now() < end {
            std::thread::sleep(Duration::from_millis(10));
        }
        self.0.stop_and_wait("quit");
        *self.0.player.lock().unwrap() = None;
        *self.0.meter.lock().unwrap() = None;
        self.0.st().showing = false;
        let (tx, rx) = mpsc::channel();
        self.0.work(move |i| {
            *i.cams.lock().unwrap() = Cams::default();
            *i.watch.lock().unwrap() = None;
            let _ = tx.send(());
        });
        let _ = rx.recv_timeout(Duration::from_secs(5));
        let _ = std::fs::remove_dir_all(&self.0.pages_dir);
    }
}

impl Inner {
    fn st(&self) -> MutexGuard<'_, St> {
        self.st.lock().unwrap()
    }
    fn work(&self, f: impl FnOnce(&Arc<Inner>) + Send + 'static) {
        let _ = self.work.lock().unwrap().send(Box::new(f));
    }
    fn desk(&self) -> Option<&Desktop> {
        self.desktop.get().and_then(|d| d.as_ref())
    }

    // ---- telling the window ----

    /// Sends the parts of the state that changed since last time.
    fn push(&self) {
        let now = self.state();
        let mut sent = self.sent.lock().unwrap();
        let mut diff = Map::new();
        for (k, v) in now {
            if sent.get(&k) != Some(&v) {
                sent.insert(k.clone(), v.clone());
                diff.insert(k, v);
            }
        }
        if !diff.is_empty() {
            // Sent while holding the lock, so that two changes can't arrive in the wrong order.
            (self.emit)("state", Value::Object(diff));
        }
    }

    fn state(&self) -> Map<String, Value> {
        let rec = self
            .rec
            .lock()
            .unwrap()
            .as_ref()
            .map(|r| json!({ "kind": if r.recorder.is_some() { "video" } else { "photo" }, "background": r.background, "paused": r.paused }));
        let l = self.live.read().unwrap().clone();
        let s = self.st();
        let cam = s.camera();
        let kind = self.lock.kind();
        let v = json!({
            "version": self.version,
            "install": self.how,
            "official": self.official.get(),
            "cameras": s.dev.cameras,
            "mics": s.dev.mics,
            "camera": cam.map(|c| &c.id),
            "quality": cam.map(|c| s.quality(c).label),
            "mic": s.set.mic,
            "category": s.set.category,
            "mode": s.set.mode,
            "zoom": l.look.zoom,
            "shape": l.look.shape,
            "dual": l.look.dual as u8,
            "canDual": s.dev.cameras.len() > 1,
            "frame": s.frame,
            "adjust": { "brightness": l.adjust.brightness, "contrast": l.adjust.contrast, "warmth": l.adjust.warmth },
            "controls": s.controls.iter().map(|(c, v)| (serde_json::to_value(c).ok().and_then(|c| c.as_str().map(str::to_owned)).unwrap_or_default(), json!(v))).collect::<Map<_, _>>(),
            "trouble": s.trouble,
            "live": s.live,
            "rec": rec,
            "settings": s.set,
            "lock": kind,
            "locked": kind.is_some() && !s.unlocked,
            "pages": s.pages.iter().map(|(p, f)| json!({ "file": f, "style": p.style, "quad": p.quad })).collect::<Vec<_>>(),
            "keys": s.keys.iter().map(|(k, v)| (k.clone(), json!(v))).collect::<Map<_, _>>(),
            "update": s.update,
        });
        match v {
            Value::Object(m) => m,
            _ => unreachable!("json! made an object"),
        }
    }

    fn event(&self, name: &str, v: Value) {
        (self.emit)(name, v);
    }
    fn problem(&self, code: &str, e: &anyhow::Error) {
        eprintln!("{code}: {e:#}");
        self.event("problem", json!({ "code": code, "text": format!("{e:#}") }));
    }

    /// The newest few captures, for the shutter's neighbour and the dock.
    fn latest(&self) {
        let s = self.st();
        let hidden = self.lock.kind().is_some() && !s.unlocked;
        let set = s.set.clone();
        drop(s);
        let l = if hidden { vec![] } else { library::list(&set, &self.busy()) };
        self.event("latest", json!(l.iter().take(6).collect::<Vec<_>>()));
    }
    fn busy(&self) -> Vec<PathBuf> {
        let r = self.rec.lock().unwrap();
        r.as_ref().map(|r| r.busy.clone()).unwrap_or_default()
    }

    // ---- cameras ----

    fn look_for_cameras(self: &Arc<Self>) {
        let w = Arc::downgrade(self);
        let old = self.watch.lock().unwrap().take();
        drop(old);
        match Watch::start(move |d| {
            if let Some(i) = w.upgrade() {
                i.devices(d);
            }
        }) {
            Ok(w) => *self.watch.lock().unwrap() = Some(w),
            Err(e) => eprintln!("cameras: {e:#}"),
        }
    }

    fn devices(self: &Arc<Self>, d: Devices) {
        {
            let mut s = self.st();
            s.dev = d;
            if s.trouble == Some(Trouble::None) && !s.dev.cameras.is_empty() {
                s.trouble = None;
            }
        }
        self.push();
        self.work(|i| i.settle());
    }

    /// Makes the running cameras match what is wanted. Only the worker thread calls this.
    fn settle(self: &Arc<Self>) {
        let recording = self.rec.lock().unwrap().is_some();
        let dual = self.live.read().unwrap().look.dual;
        let (want, second) = {
            let mut s = self.st();
            let on = s.showing || s.needed > 0 || recording;
            if on && s.dev.cameras.is_empty() && self.watch.lock().unwrap().is_some() {
                s.trouble = Some(Trouble::None);
            }
            let main = s.camera().filter(|_| on).map(|c| (c.clone(), s.quality(c)));
            let second = main.as_ref().filter(|_| dual != Dual::Off && s.set.mode != "doc").and_then(|(m, _)| s.dev.cameras.iter().find(|c| c.id != m.id).cloned());
            (main, second)
        };
        let mut cams = self.cams.lock().unwrap();
        let same = |c: &Option<(Camera, Quality, Capture)>| match (c, &want) {
            (Some((c, q, _)), Some((wc, wq))) => c.source == wc.source && q == wq,
            (None, None) => true,
            _ => false,
        };
        if !same(&cams.main) {
            cams.main = None;
            let turn = self.turn.fetch_add(1, SeqCst) + 1;
            {
                let mut s = self.st();
                s.live = false;
                s.controls.clear();
                if want.is_some() {
                    s.trouble = None;
                }
            }
            if let Some((c, q)) = want {
                match self.open(&c, &q, MAIN, turn) {
                    Ok(cap) => cams.main = Some((c, q, cap)),
                    Err(e) => {
                        eprintln!("camera: {e:#}");
                        self.st().trouble = Some(Trouble::Failed);
                    }
                }
            } else {
                self.views[MAIN].set(None);
            }
        }
        if cams.second.as_ref().map(|(c, _)| &c.source) != second.as_ref().map(|c| &c.source) {
            cams.second = None;
            self.views[SECOND].set(None);
            if let Some(c) = second {
                // The small picture needs no more than 720p.
                let q = c.qualities.iter().find(|q| q.h <= 720 && q.fps <= 31).or(c.qualities.last()).cloned();
                match q.context("no sizes").and_then(|q| self.open(&c, &q, SECOND, 0)) {
                    Ok(cap) => cams.second = Some((c, cap)),
                    Err(e) => self.problem("second-camera", &e),
                }
            }
        }
        drop(cams);
        self.push();
    }

    /// Some cameras (PipeWire's, for one) just go quiet when they are unplugged. A picture that stands still for
    /// three seconds counts as lost, so that a recording is saved and the window doesn't show a frozen picture.
    fn watchdog(self: &Arc<Self>, turn: u64, last: Arc<Mutex<Instant>>) {
        let w = Arc::downgrade(self);
        std::thread::spawn(move || {
            loop {
                std::thread::sleep(Duration::from_secs(1));
                let Some(i) = w.upgrade().filter(|i| i.turn.load(SeqCst) == turn) else { break };
                if last.lock().unwrap().elapsed() > Duration::from_secs(3) {
                    eprintln!("camera: no pictures for three seconds");
                    i.work(move |i| i.lost(Trouble::Failed, turn));
                    break;
                }
            }
        });
    }

    fn open(self: &Arc<Self>, c: &Camera, q: &Quality, slot: usize, turn: u64) -> Result<Capture> {
        let last = Arc::new(Mutex::new(Instant::now()));
        let (a, b) = (Arc::downgrade(self), Arc::downgrade(self));
        let first = AtomicBool::new(true);
        Capture::start(
            c,
            q,
            Arc::new(move |f| {
                let Some(i) = a.upgrade() else { return };
                if slot == SECOND {
                    i.views[SECOND].set(Some(f));
                } else if i.turn.load(SeqCst) == turn {
                    *last.lock().unwrap() = Instant::now();
                    i.frame(f);
                    if first.swap(false, SeqCst) {
                        i.opened();
                        i.watchdog(turn, last.clone());
                    }
                }
            }),
            Arc::new(move |t| {
                let Some(i) = b.upgrade() else { return };
                if slot == SECOND {
                    i.work(|i| {
                        i.live.write().unwrap().look.dual = Dual::Off;
                        i.event("problem", json!({ "code": "second-camera", "text": "" }));
                        i.settle();
                    });
                } else {
                    i.work(move |i| i.lost(t, turn));
                }
            }),
        )
    }

    /// The first picture is here.
    fn opened(self: &Arc<Self>) {
        self.st().live = true;
        self.work(|i| {
            i.read_controls();
            i.push();
        });
        self.push();
    }

    fn read_controls(&self) {
        let pro = self.st().set.mode == "pro";
        let l = match (&self.cams.lock().unwrap().main, pro) {
            (Some((Camera { source: Source::V4l2(p), .. }, ..)), true) => controls::Device::open(p).map(|d| d.list()).unwrap_or_default(),
            _ => vec![],
        };
        self.st().controls = l;
    }
    fn control_device(&self) -> Option<controls::Device> {
        match &self.cams.lock().unwrap().main {
            Some((Camera { source: Source::V4l2(p), .. }, ..)) => controls::Device::open(p),
            _ => None,
        }
    }

    /// The camera stopped by itself.
    fn lost(self: &Arc<Self>, t: Trouble, turn: u64) {
        if self.turn.load(SeqCst) != turn {
            return;
        }
        self.turn.fetch_add(1, SeqCst);
        self.cams.lock().unwrap().main = None;
        self.views[MAIN].set(None);
        self.shots.lock().unwrap().clear();
        {
            let mut s = self.st();
            s.trouble = Some(t);
            s.live = false;
        }
        self.push();
        if self.rec.lock().unwrap().is_some() {
            self.finish("camera");
        }
        // The list may not know yet that the camera is gone: make a new one.
        if matches!(t, Trouble::None | Trouble::Failed) {
            self.look_for_cameras();
        }
        // Another app may let go of it any time and nothing announces that, so look again while the
        // window is waiting for it.
        if matches!(t, Trouble::Busy | Trouble::Failed) {
            let w = Arc::downgrade(self);
            let next = turn + 1;
            std::thread::spawn(move || {
                std::thread::sleep(Duration::from_secs(3));
                if let Some(i) = w.upgrade()
                    && i.turn.load(SeqCst) == next
                    && i.st().showing
                {
                    i.work(|i| i.settle());
                }
            });
        }
    }

    /// Every picture from the main camera passes through here, on the camera's thread.
    fn frame(self: &Arc<Self>, raw: Arc<Frame>) {
        let live = self.live.read().unwrap().clone();
        let Ok(f) = raw.adjusted(live.adjust) else { return };
        self.views[MAIN].set(Some(f.clone()));
        self.shots.lock().unwrap().retain_mut(|s| {
            if s.skip > 0 {
                s.skip -= 1;
                return true;
            }
            if s.got.last().is_none_or(|l| f.t >= l.t + s.gap) {
                s.got.push(f.clone());
            }
            let more = s.got.len() < s.need;
            if !more {
                let _ = s.done.send(std::mem::take(&mut s.got));
            }
            more
        });
        if let Some(l) = self.look_at.lock().unwrap().as_ref() {
            // Skipped while the last one is still being looked at.
            let _ = l.try_send(f.clone());
        }
        let mut rec = self.rec.lock().unwrap();
        let Some(r) = rec.as_mut() else { return };
        if r.paused {
            return;
        }
        if let Some(n) = r.next {
            if f.t < n {
                return;
            }
            let every = gst::ClockTime::from_seconds(self.st().set.every.max(1) as u64);
            // Keeps the rhythm, but never tries to catch up after a gap.
            r.next = Some(if n + every > f.t { n + every } else { f.t + every });
        }
        if let Some(v) = &r.recorder {
            let second = self.views[SECOND].latest().0;
            let put = r.composer.compose(&f, second.as_ref(), live.look, v.plan.size).and_then(|p| match &r.stamp {
                Some(s) => s.put_on(&p),
                None => Ok(p),
            });
            match put {
                Ok(p) => v.video(&p),
                Err(e) => eprintln!("recording: {e:#}"),
            }
        } else {
            r.count += 1;
            let n = r.count;
            drop(rec);
            self.event("tick", json!({ "count": n }));
            let (i, busy) = (self.clone(), self.saving.clone());
            std::thread::spawn(move || {
                i.save_photo(vec![f], true, false);
                drop(busy);
            });
        }
    }

    // ---- taking photos ----

    /// Asks for the next `need` frames and calls `then` with them on its own thread.
    fn shoot(self: &Arc<Self>, need: usize, skip: u32, gap_ms: u64, then: impl FnOnce(&Arc<Inner>, Vec<Arc<Frame>>) + Send + 'static) {
        let (done, rx) = mpsc::channel();
        let gap = gst::ClockTime::from_mseconds(gap_ms);
        let mut got = vec![];
        // The picture on screen is the one the person wanted, so it is the first shot: no shutter lag.
        if skip == 0
            && let (Some(f), true) = (self.views[MAIN].latest().0, self.st().live)
            && camera::now().is_some_and(|n| n.saturating_sub(f.t) < gst::ClockTime::from_mseconds(250))
        {
            got.push(f);
        }
        if got.len() == need {
            let _ = done.send(got);
        } else {
            self.shots.lock().unwrap().push(Shots { need, skip, gap, got, done });
        }
        let (i, busy) = (self.clone(), self.saving.clone());
        std::thread::spawn(move || {
            match rx.recv_timeout(Duration::from_secs(8)) {
                Ok(f) => then(&i, f),
                Err(_) => i.event("problem", json!({ "code": "no-picture", "text": "" })),
            }
            drop(busy);
        });
    }

    fn photo(self: &Arc<Self>, once: bool) {
        let (mode, enhance, sound) = {
            let s = self.st();
            (s.set.mode.clone(), s.set.enhance, s.set.sound)
        };
        let recording = self.rec.lock().unwrap().is_some();
        if sound && !recording {
            shutter_sound();
        }
        if once && !recording && !self.st().live {
            // From the taskbar with the window away: open the camera, let it get used to the light, close it.
            self.st().needed += 1;
            self.work(|i| i.settle());
            self.shoot(if enhance { 4 } else { 1 }, 15, 0, move |i, f| {
                i.save_photo(f, false, false);
                i.done_with_camera();
            });
            return;
        }
        self.event("flash", Value::Null);
        match &*mode {
            "night" if !recording => self.shoot(8, 0, 0, |i, f| i.save_photo(f, false, true)),
            "burst" if !recording => self.shoot(5, 0, 90, |i, f| {
                let n = f.len();
                for s in f {
                    i.save_photo(vec![s], false, false);
                }
                i.event("burst", json!({ "count": n }));
            }),
            _ => self.shoot(if enhance && !recording { 4 } else { 1 }, 0, 0, |i, f| i.save_photo(f, false, false)),
        }
    }
    fn done_with_camera(self: &Arc<Self>) {
        {
            let mut s = self.st();
            s.needed = s.needed.saturating_sub(1);
        }
        self.work(|i| i.settle());
    }

    fn save_photo(self: &Arc<Self>, shots: Vec<Arc<Frame>>, background: bool, night: bool) {
        let go = || -> Result<PathBuf> {
            let (set, frame, cam) = {
                let s = self.st();
                (s.set.clone(), s.frame.clone(), s.camera().map(|c| c.name.clone()))
            };
            let dir = if background { &set.background } else { &set.photos };
            if library::free_space(dir) < STOP_SPACE / 5 {
                bail!("the disk is full");
            }
            let look = self.live.read().unwrap().look;
            let one = photo::merge(&shots, if night { 28 } else { 14 })?;
            let out = shaped(one.width(), one.height(), SHAPES[look.shape]);
            let second = self.views[SECOND].latest().0;
            let mut c = Composer::default();
            let mut pic = c.compose(&one, second.as_ref(), look, out)?.to_rgb()?;
            let better = night || (set.enhance && !background && set.mode != "pro" && set.mode != "burst");
            let mut details = Details::now();
            details.enhanced = better;
            if !set.strip {
                details.camera = cam;
                details.computer =
                    if cfg!(windows) { std::env::var("COMPUTERNAME").ok() } else { std::fs::read_to_string("/etc/hostname").ok().map(|h| h.trim().to_string()) };
            }
            let path = photo::new_path(dir, if background { "BG" } else { "IMG" }, "jpg");
            let art = if background || frame.is_empty() { None } else { (self.art)(&frame, pic.w, pic.h) };
            if better && set.keep_original {
                let mut o = c.compose(&shots[0], second.as_ref(), look, out)?.to_rgb()?;
                if let Some(a) = &art {
                    overlay(&mut o, a);
                }
                let p = path.with_file_name(format!("{}_original.jpg", path.file_stem().unwrap_or_default().to_string_lossy()));
                photo::write_whole(&p, &photo::jpeg(&o, 93, Some(&Details { enhanced: false, ..details.clone() }))?)?;
            }
            if better {
                photo::enhance(&mut pic, night);
            }
            if let Some(a) = &art {
                overlay(&mut pic, a);
            }
            photo::write_whole(&path, &photo::jpeg(&pic, 93, Some(&details))?)?;
            Ok(path)
        };
        match go() {
            Ok(p) => {
                self.event("saved", json!({ "path": p, "kind": "photo", "background": background }));
                if !background {
                    self.latest();
                }
            }
            Err(e) => self.problem("photo-failed", &e),
        }
    }

    // ---- recording ----

    fn record(self: &Arc<Self>, background: bool) {
        if self.rec.lock().unwrap().is_some() {
            return;
        }
        self.st().needed += 1;
        self.work(move |i| {
            let r = i.begin(background);
            {
                let mut s = i.st();
                s.needed = s.needed.saturating_sub(1);
            }
            match r {
                Ok(()) => {
                    if let Some(d) = i.desk() {
                        d.stay_awake(true);
                    }
                    // The window has to know that it records before it hears that it started.
                    i.push();
                    i.event("started", json!({ "background": background }));
                    i.clone().ticker();
                }
                Err(e) => {
                    i.problem(if format!("{e}").contains("full") { "no-space" } else { "record-failed" }, &e);
                    i.settle();
                }
            }
            i.push();
        });
    }

    /// Runs on the worker thread: gets the camera going if it isn't, then the file.
    fn begin(self: &Arc<Self>, background: bool) -> Result<()> {
        self.settle();
        let (set, frame, fps) = {
            let s = self.st();
            (s.set.clone(), s.frame.clone(), s.camera().map_or(30, |c| s.quality(c).fps))
        };
        let photos = set.category == "photo";
        let dir = if background { &set.background } else { &set.videos };
        if library::free_space(dir) < STOP_SPACE * 2 {
            bail!("the disk is almost full");
        }
        let wait = Instant::now();
        let first = loop {
            if let (Some(f), true) = (self.views[MAIN].latest().0, self.st().live) {
                break f;
            }
            if self.st().trouble.is_some() || wait.elapsed() > Duration::from_secs(8) {
                bail!("the camera gives no picture");
            }
            std::thread::sleep(Duration::from_millis(20));
        };
        let mut rec = Rec { background, recorder: None, composer: Composer::default(), stamp: None, mic: None, count: 0, next: None, paused: false, busy: vec![] };
        if photos {
            // The first one right away.
            rec.next = Some(first.t);
            *self.rec.lock().unwrap() = Some(rec);
            return Ok(());
        }
        let look = self.live.read().unwrap().look;
        let size = shaped(first.width(), first.height(), SHAPES[look.shape]);
        let pace = match &*set.mode {
            "lapse" => Pace::Count,
            "slow" => Pace::Slow((fps / 30).max(2) as u32),
            _ => Pace::Real,
        };
        let sound = pace == Pace::Real && set.mic != "off" && !self.st().dev.mics.is_empty();
        let out_fps = if pace == Pace::Real { fps } else { 30 };
        let path = photo::new_path(dir, if background { "BG" } else { "VID" }, extension(size, out_fps));
        if !background && !frame.is_empty() {
            rec.stamp = (self.art)(&frame, size.0, size.1).map(|a| Stamp::new(a, size.0, size.1, first.vf.info())).transpose()?;
        }
        let mut plan = Plan { path, size, fps, sound, pace, ring: (background && set.looped).then_some(RING) };
        if plan.sound {
            // Opened first: if the microphone is gone, the video is recorded without it rather than not at all.
            match self.open_mic(&set.mic) {
                Ok(m) => rec.mic = Some(m),
                Err(e) => {
                    plan.sound = false;
                    self.problem("no-microphone", &e);
                }
            }
        }
        rec.busy = vec![plan.path.clone()];
        let w = Arc::downgrade(self);
        rec.recorder = Some(Recorder::start(plan, &first, move |_| {
            if let Some(i) = w.upgrade() {
                i.work(|i| i.finish("failed"));
            }
        })?);
        if pace == Pace::Count {
            rec.next = Some(first.t);
        }
        *self.rec.lock().unwrap() = Some(rec);
        Ok(())
    }

    fn open_mic(self: &Arc<Self>, id: &str) -> Result<Mic> {
        let (a, b, c) = (Arc::downgrade(self), Arc::downgrade(self), Arc::downgrade(self));
        Mic::start(
            id,
            Arc::new(move |s, t| {
                if let Some(i) = a.upgrade()
                    && let Some(Rec { recorder: Some(r), .. }) = i.rec.lock().unwrap().as_ref()
                {
                    r.sound(s, t);
                }
            }),
            move |l| {
                if let Some(i) = b.upgrade() {
                    i.event("level", json!(l));
                }
            },
            move || {
                if let Some(i) = c.upgrade() {
                    i.work(|i| {
                        if let Some(Rec { recorder: Some(r), .. }) = i.rec.lock().unwrap().as_ref() {
                            r.end_sound();
                        }
                        i.event("problem", json!({ "code": "no-microphone", "text": "" }));
                    });
                }
            },
        )
    }

    /// Once a second while recording: the time on screen, the free space, and the chosen end.
    fn ticker(self: Arc<Self>) {
        std::thread::spawn(move || {
            let mut warned = false;
            let start = Instant::now();
            loop {
                let (secs, photos, dir) = {
                    let r = self.rec.lock().unwrap();
                    let Some(r) = r.as_ref() else { break };
                    let set = self.st().set.clone();
                    (r.recorder.as_ref().map(|v| v.elapsed().as_secs_f64()), r.count, if r.background { set.background } else { set.videos })
                };
                if let Some(s) = secs {
                    self.event("tick", json!({ "seconds": s as u64 }));
                } else {
                    self.event("tick", json!({ "count": photos }));
                }
                let free = library::free_space(&dir);
                let limit = self.st().set.stop_after as u64 * 60;
                let background = self.rec.lock().unwrap().as_ref().is_some_and(|r| r.background);
                let why = if free < STOP_SPACE {
                    Some("space")
                } else if background && limit > 0 && secs.map_or(start.elapsed().as_secs(), |s| s as u64) >= limit {
                    Some("time")
                } else {
                    None
                };
                if let Some(w) = why {
                    self.work(move |i| i.finish(w));
                    break;
                }
                if free < WARN_SPACE && !warned {
                    warned = true;
                    self.event("low-space", json!({ "free": free }));
                }
                // On the second of the recording, so that no number is skipped or shown twice.
                let part = secs.map_or(0.0, |s| s.fract());
                std::thread::sleep(Duration::from_secs_f64(1.005 - part));
            }
        });
    }

    /// Ends the recording and saves it. Only the worker thread calls this.
    fn finish(self: &Arc<Self>, why: &str) {
        let Some(mut r) = self.rec.lock().unwrap().take() else { return };
        r.mic = None;
        if let Some(d) = self.desk() {
            d.stay_awake(false);
        }
        let background = r.background;
        let mut paths = vec![];
        let mut failed = None;
        if let Some(v) = r.recorder.take() {
            match v.stop() {
                Ok(p) => paths = p,
                Err(e) => failed = Some(e),
            }
        }
        self.push();
        match failed {
            Some(e) => self.problem("record-failed", &e),
            None => self.event("stopped", json!({ "why": why, "background": background, "paths": paths, "photos": r.count })),
        }
        for p in &paths {
            self.thumb(p);
        }
        self.latest();
        self.settle();
    }
    fn stop_and_wait(self: &Arc<Self>, why: &'static str) {
        let (tx, rx) = mpsc::channel();
        self.work(move |i| {
            i.finish(why);
            let _ = tx.send(());
        });
        let _ = rx.recv_timeout(Duration::from_secs(25));
    }

    fn thumb(&self, p: &Path) {
        match library::make_thumb(p) {
            Ok((t, l)) => self.event("thumb", json!({ "path": p, "thumb": t, "length": l })),
            Err(e) => eprintln!("{}: {e:#}", p.display()),
        }
    }

    // ---- reading what the camera sees ----

    /// Starts or stops looking for QR codes or pages. It looks a few times a second, on its own thread.
    fn watch_for(self: &Arc<Self>) {
        let (mode, cat, showing) = {
            let s = self.st();
            (s.set.mode.clone(), s.set.category.clone(), s.showing)
        };
        let pages = mode == "doc";
        let codes = mode == "photo" && cat == "photo";
        *self.look_at.lock().unwrap() = None;
        self.event("seen", json!({ "page": null, "code": null }));
        if !showing || !(pages || codes) {
            return;
        }
        let (tx, rx) = mpsc::sync_channel::<Arc<Frame>>(0);
        *self.look_at.lock().unwrap() = Some(tx);
        let i = Arc::downgrade(self);
        std::thread::spawn(move || {
            let mut page: Option<Quad> = None;
            let mut code: Option<String> = None;
            let mut misses = 0;
            while let Ok(f) = rx.recv() {
                let Some(i) = i.upgrade() else { break };
                if pages {
                    let new = scan::find(&f);
                    misses = if new.is_some() { 0 } else { misses + 1 };
                    let next = match (page, new) {
                        // Smoothed, so the outline doesn't jitter.
                        (Some(o), Some(n)) => Some(std::array::from_fn(|k| (o[k].0 + (n[k].0 - o[k].0) * 0.45, o[k].1 + (n[k].1 - o[k].1) * 0.45))),
                        (None, n) => n,
                        (o, None) if misses < 5 => o,
                        _ => None,
                    };
                    if next != page {
                        page = next;
                        i.event("seen", json!({ "page": page, "code": null }));
                    }
                    std::thread::sleep(Duration::from_millis(70));
                } else {
                    let new = qr::read(&f);
                    misses = if new.is_some() { 0 } else { misses + 1 };
                    if (new.is_some() && new != code) || (code.is_some() && misses > 6) {
                        code = new;
                        i.event("seen", json!({ "page": null, "code": code, "link": code.as_deref().and_then(qr::link) }));
                    }
                    std::thread::sleep(Duration::from_millis(250));
                }
            }
        });
    }

    // ---- scanned pages ----

    fn add_page(self: &Arc<Self>, p: &Rgb, whole_if_none: bool) -> Result<bool> {
        let q = scan::find_in(p);
        if q.is_none() && !whole_if_none {
            return Ok(false);
        }
        let page = Page::new(p, q)?;
        let file = self.draw_page(&page)?;
        self.st().pages.push((page, file));
        self.push();
        Ok(true)
    }
    /// Writes a page as it looks now, for the window to show. Lies in memory-backed storage only this user can read.
    fn draw_page(&self, p: &Page) -> Result<PathBuf> {
        let n = {
            let mut s = self.st();
            s.next_page += 1;
            s.next_page
        };
        let f = self.pages_dir.join(format!("page-{n}.jpg"));
        crate::settings::write_private(&f, &photo::jpeg(&p.render()?.shrunk(2000), 90, None)?)?;
        Ok(f)
    }
    fn change_page(self: &Arc<Self>, at: usize, f: impl FnOnce(&mut Page) + Send + 'static) {
        let i = self.clone();
        std::thread::spawn(move || {
            let Some((mut p, _)) = i.st().pages.get(at).cloned() else { return };
            f(&mut p);
            match i.draw_page(&p) {
                Ok(file) => {
                    let mut s = i.st();
                    if let Some(o) = s.pages.get_mut(at) {
                        let _ = std::fs::remove_file(&o.1);
                        *o = (p, file);
                    }
                }
                Err(e) => i.problem("page", &e),
            }
            i.push();
        });
    }
    fn save_scan(self: &Arc<Self>, name: &str, format: &str, password: Option<&str>) -> Result<()> {
        let (pages, dir) = {
            let s = self.st();
            (s.pages.iter().map(|p| p.0.clone()).collect::<Vec<_>>(), s.set.photos.clone())
        };
        if pages.is_empty() {
            bail!("no pages");
        }
        let clean: String = name.trim().chars().map(|c| if c == '/' || c.is_control() || (cfg!(windows) && "\\:*?\"<>|".contains(c)) { '-' } else { c }).collect();
        let clean = clean.trim_start_matches('.').trim();
        let clean = if clean.is_empty() { "Scan" } else { clean };
        let free = |end: &str| {
            let mut p = dir.join(format!("{clean}{end}"));
            let mut n = 2;
            while p.exists() {
                p = dir.join(format!("{clean} ({n}){end}"));
                n += 1;
            }
            p
        };
        let pics = pages.iter().map(Page::render).collect::<Result<Vec<_>>>()?;
        let mut paths = vec![];
        if format != "images" {
            let p = free(".pdf");
            photo::write_whole(&p, &scan::pdf(&pics, clean, password.filter(|p| !p.is_empty()))?)?;
            library::remember_scan(&p)?;
            // A page protected by a password must not lie around as an open picture.
            if password.is_none_or(str::is_empty) {
                library::save_thumb(&p, &pics[0], None)?;
            }
            paths.push(p);
        }
        if format != "pdf" {
            for (n, pic) in pics.iter().enumerate() {
                let p = free(&if pics.len() > 1 { format!(" {}.jpg", n + 1) } else { ".jpg".into() });
                photo::write_whole(&p, &photo::jpeg(pic, 92, Some(&Details::now()))?)?;
                library::remember_scan(&p)?;
                paths.push(p);
            }
        }
        self.drop_pages();
        self.event("scan-saved", json!({ "paths": paths }));
        self.latest();
        Ok(())
    }
    fn drop_pages(&self) {
        self.st().pages.clear();
        let _ = std::fs::remove_dir_all(&self.pages_dir);
        self.push();
    }

    // ---- updates ----

    fn auto_check(self: &Arc<Self>) {
        let _ = self.official.set(updates::official());
        self.push();
        let (on, last) = {
            let s = self.st();
            (s.set.check, s.set.last_check)
        };
        // Up to three hours of difference, so that not everyone asks at the same time of day.
        let jitter = rand::random_range(0..3 * 3600);
        if on && self.how.asset().is_some() && chrono::Utc::now().timestamp() - last > DAY + jitter {
            self.check_updates(false);
        }
    }
    fn set_update(&self, v: Value) {
        self.st().update = v;
        self.push();
    }
    fn check_updates(self: &Arc<Self>, asked: bool) {
        if self.updating.swap(true, SeqCst) {
            return;
        }
        if asked {
            self.set_update(json!({ "status": "checking" }));
        }
        let beta = self.st().set.beta;
        let r = updates::check(&GitHub::default(), &self.version, beta, self.how);
        self.updating.store(false, SeqCst);
        if r.is_ok() {
            self.change(|s| s.last_check = chrono::Utc::now().timestamp());
        }
        match r {
            Ok(Some(r)) => {
                self.st().found = Some(r.clone());
                self.set_update(json!({ "status": "found", "version": r.version, "notes": r.notes }));
            }
            Ok(None) => self.set_update(json!({ "status": "newest" })),
            Err(e) => {
                eprintln!("updates: {e:#}");
                self.set_update(if asked { json!({ "status": "offline" }) } else { Value::Null });
            }
        }
    }
    fn get_update(self: &Arc<Self>) -> Result<()> {
        let r = self.st().found.clone().context("no update")?;
        if self.updating.swap(true, SeqCst) {
            return Ok(());
        }
        let i = self.clone();
        std::thread::spawn(move || {
            let dir = cache_dir().join("updates");
            let _ = std::fs::remove_dir_all(&dir);
            i.set_update(json!({ "status": "getting", "version": r.version, "part": 0.0 }));
            let mut shown = Mutex::new(0.0);
            let progress = |n: u64, all: u64| {
                let p = n as f64 / all.max(1) as f64;
                let mut s = shown.lock().unwrap();
                if p - *s > 0.01 {
                    *s = p;
                    i.set_update(json!({ "status": "getting", "version": r.version, "part": p }));
                }
            };
            let done = updates::download(&GitHub::default(), &r, &dir, &progress).and_then(|f| {
                i.set_update(json!({ "status": "installing", "version": r.version }));
                updates::install(i.how, &f)
            });
            let _ = shown.get_mut();
            let _ = std::fs::remove_dir_all(&dir);
            i.updating.store(false, SeqCst);
            i.set_update(match done {
                Ok(()) => json!({ "status": "done", "version": r.version }),
                Err(e) => {
                    eprintln!("update: {e:#}");
                    json!({ "status": "failed", "version": r.version, "notes": r.notes, "text": format!("{e:#}") })
                }
            });
        });
        Ok(())
    }

    // ---- the desktop ----

    fn said(self: &Arc<Self>, s: Said) {
        match s {
            Said::Do(what) => self.event("do", json!(what)),
            Said::Sleep => {
                if self.rec.lock().unwrap().is_some() {
                    self.stop_and_wait("sleep");
                }
            }
            Said::Keys(k) => {
                self.st().keys = k;
                self.push();
            }
        }
    }

    // ---- commands ----

    /// Changes settings and saves them.
    fn change(&self, f: impl FnOnce(&mut Settings)) {
        let s = {
            let mut s = self.st();
            f(&mut s.set);
            s.set.clone()
        };
        if let Err(e) = s.save(&self.file) {
            self.problem("settings", &e);
        }
        self.push();
    }

    fn command(self: &Arc<Self>, cmd: &str, a: &Value) -> Result<Value> {
        let ok = Ok(Value::Null);
        match cmd {
            "state" => {
                self.sent.lock().unwrap().clear();
                self.push();
                self.latest();
            }
            // The window shows the camera, or doesn't (another screen, minimised, hidden).
            "show" => {
                let on = a.as_bool().unwrap_or(false);
                self.st().showing = on;
                self.watch_for();
                self.work(|i| i.settle());
            }
            "set" => self.set_live(a.as_object().context("nothing to set")?)?,
            "settings" => {
                let m = a.as_object().context("nothing to set")?.clone();
                let mut all = serde_json::to_value(&self.st().set)?;
                for (k, v) in m {
                    if all.get(&k).is_none() {
                        bail!("no setting called {k}");
                    }
                    all[k] = v;
                }
                let new: Settings = serde_json::from_value(all)?;
                let moved = {
                    let o = self.st();
                    (&o.set.photos, &o.set.videos, &o.set.background) != (&new.photos, &new.videos, &new.background)
                };
                self.change(|s| *s = new);
                if moved {
                    self.latest();
                }
            }
            // The window's size: asked for at the start, told at the end.
            "window" => {
                if let (Some(w @ 200..), Some(h @ 200..)) = (a["width"].as_u64(), a["height"].as_u64()) {
                    self.change(|s| (s.width, s.height) = (w.min(20_000) as u32, h.min(20_000) as u32));
                }
                let s = self.st();
                return Ok(json!({ "width": s.set.width, "height": s.set.height }));
            }
            "photo" => self.photo(a["once"].as_bool().unwrap_or(false)),
            "record" => {
                if self.rec.lock().unwrap().is_some() {
                    self.work(|i| i.finish("user"));
                } else {
                    self.record(a["background"].as_bool().unwrap_or(false));
                }
            }
            "stop" => self.work(|i| i.finish("user")),
            "pause" => {
                if let Some(r) = self.rec.lock().unwrap().as_mut() {
                    r.paused = !r.paused;
                    if let Some(v) = &r.recorder {
                        v.pause(r.paused);
                    }
                }
                self.push();
            }
            "meter" => {
                let on = a.as_bool().unwrap_or(false);
                let mic = self.st().set.mic.clone();
                let i = self.clone();
                self.work(move |_| {
                    *i.meter.lock().unwrap() = None;
                    // A recording has the microphone open and reports the level already.
                    if on && mic != "off" && i.rec.lock().unwrap().is_none() {
                        *i.meter.lock().unwrap() = i.open_mic(&mic).ok();
                    }
                });
            }
            "control" => {
                let c: controls::Control = match text(a, "name")? {
                    "exposure" => controls::Control::Exposure,
                    "gain" => controls::Control::Gain,
                    "focus" => controls::Control::Focus,
                    n => bail!("no control called {n}"),
                };
                let v = a["value"].as_u64().context("value is missing")?.min(100) as u8;
                if self.control_device().is_some_and(|d| d.set(c, v)) {
                    if let Some(s) = self.st().controls.iter_mut().find(|s| s.0 == c) {
                        s.1 = v;
                    }
                    self.push();
                }
            }
            "automatic" => {
                self.live.write().unwrap().adjust = Adjust::default();
                if let Some(d) = self.control_device() {
                    d.automatic();
                }
                self.read_controls();
                self.push();
            }

            // Captures
            "captures" => {
                let s = self.st();
                if self.lock.kind().is_some() && !s.unlocked {
                    return Ok(json!([]));
                }
                let set = s.set.clone();
                drop(s);
                let l = library::list(&set, &self.busy());
                let missing: Vec<PathBuf> = l.iter().filter(|i| i.video && i.thumb.is_none()).map(|i| i.path.clone()).collect();
                if !missing.is_empty() {
                    let i = self.clone();
                    std::thread::spawn(move || missing.iter().for_each(|p| i.thumb(p)));
                }
                return Ok(serde_json::to_value(l)?);
            }
            "trash" | "move" => {
                self.open_only()?;
                let set = self.st().set.clone();
                let mut n = 0;
                for p in a.as_array().context("no files")?.iter().filter_map(Value::as_str) {
                    if cmd == "trash" {
                        library::to_trash(&set, Path::new(p))?;
                    } else {
                        library::publish(&set, Path::new(p))?;
                    }
                    n += 1;
                }
                self.latest();
                return Ok(json!(n));
            }
            "folder" => {
                let p = PathBuf::from(a.as_str().context("no file")?);
                let i = self.clone();
                std::thread::spawn(move || desktop::show_in_folder(&p).unwrap_or_else(|e| i.problem("open", &e)));
            }
            "open" => {
                let u = a.as_str().context("nothing to open")?;
                let uri = if let Some(l) = qr::link(u) { l.to_string() } else { gst::glib::filename_to_uri(u, None)?.to_string() };
                desktop::open(&uri)?;
            }
            "editors" => return Ok(serde_json::to_value(desktop::editors(a.as_bool().unwrap_or(false)))?),
            "edit" => {
                desktop::edit(Path::new(text(a, "path")?), text(a, "app")?)?;
            }

            // Playing a video
            "play" => {
                let p = PathBuf::from(a.as_str().context("no file")?);
                *self.player.lock().unwrap() = None;
                self.views[PLAYER].set(None);
                let (x, y) = (Arc::downgrade(self), Arc::downgrade(self));
                let pl = Player::open(
                    &p,
                    move |f| {
                        if let Some(i) = x.upgrade() {
                            i.views[PLAYER].set(Some(f));
                        }
                    },
                    move || {
                        if let Some(i) = y.upgrade() {
                            i.event("played", Value::Null);
                        }
                    },
                )?;
                pl.play(true);
                *self.player.lock().unwrap() = Some(pl);
            }
            "playing" => {
                if let Some(p) = self.player.lock().unwrap().as_ref() {
                    p.play(a.as_bool().unwrap_or(false));
                }
            }
            "seek" => {
                if let Some(p) = self.player.lock().unwrap().as_ref() {
                    p.seek(a.as_f64().unwrap_or(0.0));
                }
            }
            "position" => {
                let p = self.player.lock().unwrap().as_ref().and_then(|p| p.position());
                return Ok(p.map_or(Value::Null, |(at, len)| json!({ "at": at, "length": len })));
            }
            "unplay" => {
                *self.player.lock().unwrap() = None;
                self.views[PLAYER].set(None);
            }

            // Scanning
            "scan" => {
                self.event("flash", Value::Null);
                self.shoot(1, 0, 0, |i, f| {
                    let go = || -> Result<bool> {
                        let look = Look { shape: 0, dual: Dual::Off, ..i.live.read().unwrap().look };
                        let f = &f[0];
                        i.add_page(&Composer::default().compose(f, None, look, (f.width() & !1, f.height() & !1))?.to_rgb()?, false)
                    };
                    match go() {
                        Ok(true) => i.event("page-added", Value::Null),
                        Ok(false) => i.event("problem", json!({ "code": "no-page", "text": "" })),
                        Err(e) => i.problem("page", &e),
                    }
                });
            }
            "import" => {
                let files: Vec<PathBuf> = a.as_array().context("no files")?.iter().filter_map(Value::as_str).map(PathBuf::from).collect();
                let i = self.clone();
                std::thread::spawn(move || {
                    for f in files {
                        if let Err(e) = Rgb::from_file(&f).and_then(|p| i.add_page(&p, true)) {
                            i.problem("import", &e);
                        }
                    }
                    if !i.st().pages.is_empty() {
                        i.event("page-added", Value::Null);
                    }
                });
            }
            "page" => {
                let at = a["at"].as_u64().context("which page?")? as usize;
                if let Some(s) = a.get("style") {
                    let s: Style = serde_json::from_value(s.clone())?;
                    self.change_page(at, move |p| p.style = s);
                } else if let Some(q) = a.get("quad") {
                    let q: Quad = serde_json::from_value(q.clone())?;
                    let q = q.map(|(x, y)| (x.clamp(0.0, 1.0), y.clamp(0.0, 1.0)));
                    if !scan::valid(&q) {
                        bail!("these corners cross");
                    }
                    self.change_page(at, move |p| p.quad = q);
                } else if a["turn"].as_bool() == Some(true) {
                    self.change_page(at, |p| p.turns = (p.turns + 1) % 4);
                } else if a["delete"].as_bool() == Some(true) {
                    let mut s = self.st();
                    if at < s.pages.len() {
                        let (_, f) = s.pages.remove(at);
                        let _ = std::fs::remove_file(f);
                    }
                    drop(s);
                    self.push();
                } else if a["shot"].as_bool() == Some(true) {
                    // The picture as taken, for dragging the corners.
                    let p = self.st().pages.get(at).context("no such page")?.0.clone();
                    let f = self.pages_dir.join("shot.jpg");
                    crate::settings::write_private(&f, &photo::jpeg(&p.shot()?.shrunk(1600), 88, None)?)?;
                    return Ok(json!({ "file": f, "quad": p.quad }));
                } else if a["text"].as_bool() == Some(true) {
                    let f = self.st().pages.get(at).context("no such page")?.1.clone();
                    let i = self.clone();
                    std::thread::spawn(move || match desktop::read_text(&f) {
                        Ok(t) => i.event("page-text", json!(t)),
                        Err(e) => i.problem("page-text", &e),
                    });
                }
            }
            "drop-pages" => self.drop_pages(),
            "save-scan" => {
                let (n, f, p) = (text(a, "name")?.to_owned(), text(a, "format")?.to_owned(), a["password"].as_str().map(str::to_owned));
                let (i, busy) = (self.clone(), self.saving.clone());
                std::thread::spawn(move || {
                    i.save_scan(&n, &f, p.as_deref()).unwrap_or_else(|e| i.problem("scan-failed", &e));
                    drop(busy);
                });
            }

            // The captures lock. Checking takes a moment on purpose, so the answers are events.
            "lock-problem" => return Ok(serde_json::to_value(lock::problem(lock_kind(a)?, text(a, "secret")?))?),
            "lock-set" => {
                self.open_only()?;
                let (k, s) = (lock_kind(a)?, text(a, "secret")?.to_owned());
                let i = self.clone();
                std::thread::spawn(move || {
                    match i.lock.set(k, &s) {
                        // Whoever just typed it twice has it; captures stay open until they leave the screen.
                        Ok(()) => i.st().unlocked = false,
                        Err(e) => i.problem("lock", &e),
                    }
                    i.push();
                    i.latest();
                    i.event("lock", json!({ "set": true }));
                });
            }
            "unlock" => {
                let (s, off) = (text(a, "secret")?.to_owned(), a["off"].as_bool().unwrap_or(false));
                let i = self.clone();
                std::thread::spawn(move || {
                    let v = match i.lock.check(&s) {
                        Ok(Try::Right) => {
                            let removed = if off { i.lock.off() } else { Ok(()) };
                            i.st().unlocked = !off;
                            json!({ "right": true, "off": off && removed.is_ok() })
                        }
                        Ok(Try::Wrong(left)) => json!({ "left": left }),
                        Ok(Try::Wait(s)) => json!({ "wait": s }),
                        Err(e) => {
                            i.problem("lock", &e);
                            json!({ "left": 0 })
                        }
                    };
                    i.push();
                    i.latest();
                    i.event("lock", v);
                });
            }
            "relock" => {
                self.st().unlocked = false;
                self.push();
                if self.lock.kind().is_some() {
                    self.latest();
                }
            }

            // Updates
            "check-updates" => {
                let i = self.clone();
                std::thread::spawn(move || i.check_updates(true));
            }
            "get-update" => self.get_update()?,

            // The desktop
            "notify" => {
                if let Some(d) = self.desk() {
                    let b = a["buttons"].as_array().into_iter().flatten().filter_map(|b| Some((b[0].as_str()?.to_owned(), b[1].as_str()?.to_owned()))).collect();
                    d.notify(text(a, "title")?, a["body"].as_str().unwrap_or(""), b, a["stay"].as_bool().unwrap_or(false));
                }
            }
            "clear-note" => {
                if let Some(d) = self.desk() {
                    d.clear_note();
                }
            }
            "shortcuts" => {
                if let Some(d) = self.desk() {
                    d.bind_shortcuts();
                }
                if cfg!(windows) {
                    self.change(|s| s.shortcuts = !s.shortcuts);
                }
            }
            "can" => {
                return Ok(
                    json!({ "shortcuts": self.desk().is_some() && desktop::has_shortcuts(), "text": desktop::can_read_text(), "update": self.how.asset().is_some() }),
                );
            }
            "diagnostics" => {
                let s = self.st();
                let cams: Vec<String> =
                    s.dev.cameras.iter().map(|c| format!("Camera: {} ({})", c.detail, c.qualities.iter().map(|q| &*q.label).collect::<Vec<_>>().join(", "))).collect();
                let enc = ENCODERS.into_iter().filter(|e| gst::ElementFactory::find(e).is_some()).collect::<Vec<_>>().join(", ");
                return Ok(json!(format!(
                    "FluidCamera {} for {}\n{}\nEncoders: {enc}\n{}\nMicrophones: {}",
                    self.version,
                    if cfg!(windows) { "Windows" } else { "Linux" },
                    desktop::about_system(self.how),
                    cams.join("\n"),
                    s.dev.mics.len()
                )));
            }
            _ => bail!("unknown command"),
        }
        ok
    }

    fn open_only(&self) -> Result<()> {
        if self.lock.kind().is_some() && !self.st().unlocked {
            bail!("captures are locked");
        }
        Ok(())
    }

    /// Changes how the camera is used right now, and remembers what should survive a restart.
    fn set_live(self: &Arc<Self>, m: &Map<String, Value>) -> Result<()> {
        let recording = self.rec.lock().unwrap().is_some();
        let (mut camera, mut saved, mut mode) = (false, false, false);
        for (k, v) in m {
            let n = v.as_f64().unwrap_or(0.0);
            let mut l = self.live.write().unwrap();
            match &**k {
                "zoom" => l.look.zoom = if n.is_finite() { n.clamp(1.0, 200.0) } else { 1.0 },
                "dual" => {
                    l.look.dual = [Dual::Off, Dual::Inset, Dual::Side][(n as usize).min(2)];
                    camera = true;
                }
                "brightness" => l.adjust.brightness = n.clamp(0.0, 100.0) as u8,
                "contrast" => l.adjust.contrast = n.clamp(0.0, 100.0) as u8,
                "warmth" => l.adjust.warmth = n.clamp(0.0, 100.0) as u8,
                // These would change the size or source of a running file.
                "shape" | "camera" | "quality" | "category" | "mode" | "frame" if recording => bail!("not while recording"),
                "shape" => {
                    l.look.shape = (n as usize).min(SHAPES.len() - 1);
                    self.st().set.shape = l.look.shape;
                    saved = true;
                }
                "frame" => self.st().frame = v.as_str().unwrap_or("").into(),
                "camera" => {
                    l.look.zoom = 1.0;
                    self.st().set.camera = v.as_str().unwrap_or("").into();
                    (camera, saved, mode) = (true, true, true);
                }
                "quality" => {
                    let mut s = self.st();
                    if let Some(id) = s.camera().map(|c| c.id.clone()) {
                        s.set.quality.insert(id, v.as_str().unwrap_or("").into());
                    }
                    (camera, saved) = (true, true);
                }
                "category" => {
                    self.st().set.category = if v == "video" { "video" } else { "photo" }.into();
                    (camera, saved, mode) = (true, true, true);
                }
                "mode" => {
                    self.st().set.mode = v.as_str().unwrap_or("photo").into();
                    (camera, saved, mode) = (true, true, true);
                }
                _ => bail!("nothing called {k}"),
            }
        }
        if mode {
            let left_pro = {
                let mut s = self.st();
                let fast = s.camera().is_some_and(|c| c.fast);
                let video = s.set.category == "video";
                let fits = match &*s.set.mode {
                    "photo" | "night" | "doc" | "pro" | "burst" => !video,
                    "slow" => video && fast,
                    "video" | "lapse" => video,
                    "bg" => true,
                    _ => false,
                };
                if !fits {
                    s.set.mode = if video { "video" } else { "photo" }.into();
                }
                !s.controls.is_empty() && s.set.mode != "pro"
            };
            self.watch_for();
            self.work(move |i| {
                if left_pro && let Some(d) = i.control_device() {
                    d.automatic();
                }
                i.read_controls();
                i.push();
            });
        }
        if camera {
            self.work(|i| i.settle());
        }
        if saved {
            self.change(|_| ())
        } else {
            self.push()
        }
        Ok(())
    }
}

fn lock_kind(a: &Value) -> Result<lock::Kind> {
    Ok(if text(a, "kind")? == "password" { lock::Kind::Password } else { lock::Kind::Pin })
}

impl St {
    /// The chosen camera, or the first one when it isn't plugged in.
    fn camera(&self) -> Option<&Camera> {
        self.dev.cameras.iter().find(|c| c.id == self.set.camera).or(self.dev.cameras.first())
    }
    fn quality(&self, c: &Camera) -> Quality {
        if self.set.mode == "slow"
            && let Some(q) = c.qualities.iter().find(|q| q.fps >= 120)
        {
            return q.clone();
        }
        let want = self.set.quality.get(&c.id);
        // Without a choice: the sharpest that is smooth, but not 4K, which few webcams do well.
        let good = c.qualities.iter().find(|q| q.h <= 1080 && (24..=60).contains(&q.fps));
        c.qualities.iter().find(|q| Some(&q.label) == want).or(good).or(c.qualities.first()).cloned().expect("cameras without a size are never listed")
    }
}

/// Own photo frames: PNGs with a see-through middle that were added by the person.
pub fn frames_dir() -> PathBuf {
    data_dir().join("frames")
}
