//! Which cameras and microphones there are, and telling the app when one is plugged in or out.
use anyhow::Result;
use gst::prelude::*;
use serde::Serialize;
use std::sync::{Arc, Mutex};

/// Where the pictures come from.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Source {
    /// A video device such as /dev/video0.
    V4l2(String),
    /// A camera that only PipeWire knows (virtual cameras, network cameras, the camera portal).
    PipeWire(String),
    /// A camera Windows knows, by its device path.
    Mf(String),
    /// Made-up pictures for tests and screenshots: a GStreamer pattern name or a PNG file.
    Test(String),
}

/// One size and speed a camera offers.
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Quality {
    pub label: String,
    pub w: i32,
    pub h: i32,
    pub fps: i32,
    #[serde(skip)]
    pub rate: (i32, i32),
    /// The camera sends JPEG pictures at this size (otherwise raw ones).
    #[serde(skip)]
    pub jpeg: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Camera {
    /// Stays the same between starts, so the last camera can be found again.
    pub id: String,
    pub name: String,
    pub detail: String,
    pub qualities: Vec<Quality>,
    /// 120 frames a second or more, which slow motion needs.
    pub fast: bool,
    /// Exposure, gain or focus can be set by hand, which Pro needs.
    pub manual: bool,
    #[serde(skip)]
    pub source: Source,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Mic {
    /// The PulseAudio/PipeWire source name.
    pub id: String,
    pub name: String,
}

type Raw = (i32, i32, (i32, i32), bool);

/// Every fixed size and its fastest speed in a camera's capabilities.
fn modes(caps: &gst::Caps) -> Vec<Raw> {
    let mut out = vec![];
    for s in caps.iter() {
        let jpeg = match s.name().as_str() {
            "image/jpeg" => true,
            "video/x-raw" => false,
            _ => continue,
        };
        let sizes: Vec<(i32, i32)> = match (s.get::<i32>("width"), s.get::<i32>("height")) {
            (Ok(w), Ok(h)) => vec![(w, h)],
            // A camera that takes any size (virtual ones do): offer the usual ones.
            _ => match (s.get::<gst::IntRange<i32>>("width"), s.get::<gst::IntRange<i32>>("height")) {
                (Ok(w), Ok(h)) => [(3840, 2160), (1920, 1080), (1280, 720), (640, 480)]
                    .into_iter()
                    .filter(|(a, b)| (w.min()..=w.max()).contains(a) && (h.min()..=h.max()).contains(b))
                    .collect(),
                _ => vec![],
            },
        };
        for rate in rates(s) {
            out.extend(sizes.iter().map(|&(w, h)| (w, h, rate, jpeg)));
        }
    }
    out
}

fn rates(s: &gst::StructureRef) -> Vec<(i32, i32)> {
    let pair = |f: gst::Fraction| (f.numer(), f.denom());
    if let Ok(f) = s.get::<gst::Fraction>("framerate") {
        return vec![if f.numer() == 0 { (30, 1) } else { pair(f) }];
    }
    if let Ok(l) = s.get::<gst::List>("framerate") {
        return l.iter().filter_map(|v| v.get::<gst::Fraction>().ok()).map(pair).collect();
    }
    if let Ok(r) = s.get::<gst::FractionRange>("framerate") {
        let max = pair(r.max());
        let fps = max.0 as f64 / max.1.max(1) as f64;
        return [30, 60, 120].into_iter().filter(|f| *f as f64 <= fps).map(|f| (f, 1)).chain((fps < 30.0).then_some(max)).collect();
    }
    vec![(30, 1)]
}

/// The short list a person picks from: sharpest first, and at each size the speeds that differ.
pub fn qualities(caps: &gst::Caps) -> Vec<Quality> {
    let mut all = modes(caps);
    all.retain(|m| m.0 >= 320 && m.1 >= 240 && m.2.1 > 0);
    let fps = |m: &Raw| (m.2.0 as f64 / m.2.1 as f64).round() as i32;
    // Raw pictures first at the same size and speed: nothing is lost and nothing has to be unpacked.
    all.sort_by_key(|m| (-(m.0 as i64 * m.1 as i64), -fps(m), m.3));
    let mut out: Vec<Quality> = vec![];
    let mut heights: Vec<(i32, i32)> = vec![];
    for m in &all {
        let f = fps(m);
        let size = (m.0, m.1);
        if !heights.contains(&size) {
            // The same height in another shape (640×480 next to 848×480) would look like a duplicate.
            if heights.iter().any(|s| s.1 == size.1) || heights.len() >= 4 {
                continue;
            }
            // Slower than 15 a second is only worth offering when there is nothing better.
            if f < 15 && !out.is_empty() {
                continue;
            }
            heights.push(size);
        }
        let near = |q: &Quality| (q.w, q.h) == size && (q.fps - f).abs() < 5;
        let speeds = out.iter().filter(|q| (q.w, q.h) == size).count();
        let useful = speeds == 0 || (matches!(f, 24..=31 | 50..=61 | 100..) && speeds < 3);
        if useful && !out.iter().any(near) {
            out.push(Quality { label: label(m.1, f), w: m.0, h: m.1, fps: f, rate: m.2, jpeg: m.3 });
        }
    }
    out
}

fn label(h: i32, fps: i32) -> String {
    let size = if h == 2160 { "4K".into() } else { format!("{h}p") };
    format!("{size} · {fps} fps")
}

/// "4K at 30, 1080p at 120": the sharpest and the fastest.
fn summary(q: &[Quality]) -> String {
    let short = |q: &Quality| q.label.replace(" · ", " at ").replace(" fps", "");
    let Some(first) = q.iter().find(|q| q.fps >= 24).or(q.first()) else { return String::new() };
    match q.iter().max_by_key(|q| q.fps) {
        Some(f) if f.fps > first.fps + 5 => format!("{}, {}", short(first), short(f)),
        _ => short(first),
    }
}

/// Built in, USB or virtual, from what the system says about the port it is on.
#[cfg(windows)]
fn place(path: Option<&str>) -> &'static str {
    path.map_or("Virtual", crate::desktop::camera_place)
}
#[cfg(not(windows))]
fn place(path: Option<&str>) -> &'static str {
    let Some(node) = path.and_then(|p| p.rsplit('/').next()) else { return "Virtual" };
    let Ok(dev) = std::fs::canonicalize(format!("/sys/class/video4linux/{node}/device")) else { return "Virtual" };
    let mut d = dev.as_path();
    while d.starts_with("/sys/devices") {
        if let Ok(r) = std::fs::read_to_string(d.join("removable")) {
            return if r.trim() == "fixed" { "Built in" } else { "USB" };
        }
        match d.parent() {
            Some(p) => d = p,
            None => break,
        }
    }
    if dev.to_string_lossy().contains("/usb") {
        "USB"
    } else if dev.starts_with("/sys/devices/platform") {
        "Virtual"
    } else {
        "Built in"
    }
}

#[cfg(target_os = "linux")]
fn manual(s: &Source) -> bool {
    matches!(s, Source::V4l2(p) if crate::controls::Device::open(p).is_some_and(|d| !d.list().is_empty()))
}
#[cfg(not(target_os = "linux"))]
fn manual(_: &Source) -> bool {
    false
}

fn camera(d: &gst::Device) -> Option<Camera> {
    let caps = d.caps()?;
    let qualities = qualities(&caps);
    if qualities.is_empty() {
        return None;
    }
    let props = d.properties();
    let get = |k: &str| props.as_ref().and_then(|p| p.get::<String>(k).ok());
    let path = get("api.v4l2.path").or_else(|| get("device.path")).filter(|p| cfg!(windows) || p.starts_with("/dev/video"));
    let source = match &path {
        Some(p) if cfg!(windows) => Source::Mf(p.clone()),
        Some(p) => Source::V4l2(p.clone()),
        None => Source::PipeWire(get("node.name").or_else(|| get("object.serial"))?),
    };
    let id = get("node.name").or_else(|| get("device.bus_path")).or_else(|| path.clone()).unwrap_or_default();
    // "HD Webcam: HD Webcam" is what many cameras call themselves.
    let full = d.display_name().to_string();
    let name = match full.split_once(": ") {
        Some((a, b)) if a.starts_with(b) || b.starts_with(a) => a.to_string(),
        _ => full.trim_end_matches(" (V4L2)").to_string(),
    };
    Some(Camera {
        id,
        name,
        detail: format!("{} · {}", place(path.as_deref()), summary(&qualities)),
        fast: qualities.iter().any(|q| q.fps >= 120),
        manual: manual(&source),
        qualities,
        source,
    })
}

fn mic(d: &gst::Device) -> Option<Mic> {
    let props = d.properties()?;
    let get = |k: &str| props.get::<String>(k).ok();
    // The same on Windows, and its entry for "whatever is the default", which the app offers itself.
    if props.get::<bool>("wasapi2.device.loopback") == Ok(true) || props.get::<bool>("device.default") == Ok(true) {
        return None;
    }
    // "Monitor of …" records what the speakers play, not a microphone.
    if get("device.class").as_deref() == Some("monitor") || get("media.class").is_some_and(|c| c.contains("Sink")) {
        return None;
    }
    let id = get("node.name").or_else(|| {
        let e = d.create_element(None).ok()?;
        e.has_property("device").then(|| e.property::<Option<String>>("device")).flatten()
    })?;
    (!id.ends_with(".monitor")).then(|| Mic { id, name: d.display_name().to_string() })
}

/// Made-up cameras for tests, demos and screenshots, from FLUIDCAMERA_TEST_CAMERAS:
/// `name|detail|pattern-or-png|WxH@fps,WxH@fps;next camera…`
pub fn test_cameras(spec: &str) -> Vec<Camera> {
    spec.split(';')
        .filter_map(|c| {
            let mut f = c.split('|');
            let (name, detail, src, modes) = (f.next()?.trim(), f.next()?.trim(), f.next()?.trim(), f.next()?);
            let qualities: Vec<_> = modes
                .split(',')
                .filter_map(|m| {
                    let (s, fps) = m.trim().split_once('@')?;
                    let (w, h) = s.split_once('x')?;
                    let (w, h, fps) = (w.parse().ok()?, h.parse().ok()?, fps.parse().ok()?);
                    Some(Quality { label: label(h, fps), w, h, fps, rate: (fps, 1), jpeg: false })
                })
                .collect();
            (!qualities.is_empty()).then(|| Camera {
                id: format!("test:{name}"),
                name: name.into(),
                detail: detail.into(),
                fast: qualities.iter().any(|q| q.fps >= 120),
                manual: false,
                qualities,
                source: Source::Test(src.into()),
            })
        })
        .collect()
}

#[derive(Clone, Default, PartialEq, Eq, Debug)]
pub struct Devices {
    pub cameras: Vec<Camera>,
    pub mics: Vec<Mic>,
}

/// Watches for cameras and microphones. Nothing is polled: the system says when something changes.
pub struct Watch {
    monitor: gst::DeviceMonitor,
    list: Arc<Mutex<Devices>>,
}

impl Watch {
    /// Starts watching. `changed` runs on another thread after every change to the list.
    pub fn start(changed: impl Fn(Devices) + Send + Sync + 'static) -> Result<Self> {
        let monitor = gst::DeviceMonitor::new();
        let test = std::env::var("FLUIDCAMERA_TEST_CAMERAS").ok();
        if test.is_none() {
            monitor.add_filter(Some("Video/Source"), None);
        }
        monitor.add_filter(Some("Audio/Source"), None);
        let list = Arc::new(Mutex::new(Devices::default()));
        let read = {
            let list = list.clone();
            move |m: &gst::DeviceMonitor| {
                let now = Self::read(m, test.as_deref());
                let mut l = list.lock().unwrap();
                let new = *l != now;
                *l = now.clone();
                new.then_some(now)
            }
        };
        let weak = monitor.downgrade();
        let r2 = read.clone();
        let changed = Arc::new(changed);
        let c2 = changed.clone();
        monitor.bus().set_sync_handler(move |_, msg| {
            use gst::MessageView::*;
            if matches!(msg.view(), DeviceAdded(_) | DeviceRemoved(_) | DeviceChanged(_))
                && let Some(m) = weak.upgrade()
            {
                let (r, c) = (r2.clone(), c2.clone());
                // Off the monitor's own thread: reading the list takes its lock.
                std::thread::spawn(move || {
                    if let Some(l) = r(&m) {
                        c(l);
                    }
                });
            }
            gst::BusSyncReply::Drop
        });
        // Without a sound server the audio part can't start; cameras still work.
        let _ = monitor.start();
        read(&monitor);
        changed(list.lock().unwrap().clone());
        Ok(Self { monitor, list })
    }

    pub fn now(&self) -> Devices {
        self.list.lock().unwrap().clone()
    }

    fn read(m: &gst::DeviceMonitor, test: Option<&str>) -> Devices {
        let mut out = Devices::default();
        if let Some(t) = test {
            out.cameras = test_cameras(t);
        }
        for d in m.devices() {
            if d.has_classes("Video/Source") {
                if let Some(c) = camera(&d)
                    && !out.cameras.iter().any(|o| o.source == c.source)
                {
                    out.cameras.push(c);
                }
            } else if d.has_classes("Audio/Source")
                && let Some(c) = mic(&d)
                && !out.mics.contains(&c)
            {
                out.mics.push(c);
            }
        }
        out
    }
}
impl Drop for Watch {
    fn drop(&mut self) {
        self.monitor.bus().unset_sync_handler();
        self.monitor.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::str::FromStr;

    fn labels(c: &str) -> Vec<String> {
        gst::init().unwrap();
        qualities(&gst::Caps::from_str(c).unwrap()).into_iter().map(|q| q.label).collect()
    }

    #[test]
    fn a_typical_webcam_gives_a_short_list() {
        let c = "image/jpeg,width=1920,height=1080,framerate={(fraction)30/1,(fraction)15/1,(fraction)5/1};\
            image/jpeg,width=1280,height=720,framerate={(fraction)60/1,(fraction)30/1};\
            image/jpeg,width=848,height=480,framerate=(fraction)30/1;image/jpeg,width=640,height=480,framerate=(fraction)30/1;\
            video/x-raw,format=YUY2,width=1920,height=1080,framerate=(fraction)5/1;\
            video/x-raw,format=YUY2,width=640,height=480,framerate=(fraction)30/1;video/x-raw,format=YUY2,width=160,height=120,framerate=(fraction)30/1";
        assert_eq!(labels(c), ["1080p · 30 fps", "720p · 60 fps", "720p · 30 fps", "480p · 30 fps"]);
    }

    #[test]
    fn a_fast_camera_keeps_its_fast_mode() {
        let c = "image/jpeg,width=3840,height=2160,framerate=(fraction)30/1;\
            image/jpeg,width=1920,height=1080,framerate={(fraction)120/1,(fraction)60/1,(fraction)30/1}";
        assert_eq!(labels(c), ["4K · 30 fps", "1080p · 120 fps", "1080p · 60 fps", "1080p · 30 fps"]);
    }

    #[test]
    fn raw_wins_over_jpeg_at_the_same_speed() {
        gst::init().unwrap();
        let c = "image/jpeg,width=1280,height=720,framerate=(fraction)30/1;video/x-raw,format=YUY2,width=1280,height=720,framerate=(fraction)30/1";
        assert!(!qualities(&gst::Caps::from_str(c).unwrap())[0].jpeg);
    }

    #[test]
    fn ranges_become_the_usual_sizes() {
        assert_eq!(
            labels("video/x-raw,format=I420,width=[1,4096],height=[1,4096],framerate=[0/1,60/1]"),
            ["4K · 60 fps", "4K · 30 fps", "1080p · 60 fps", "1080p · 30 fps", "720p · 60 fps", "720p · 30 fps", "480p · 60 fps", "480p · 30 fps"]
        );
    }

    #[test]
    fn made_up_cameras_parse() {
        let c = test_cameras("Desk camera|USB · 4K|smpte|3840x2160@30,1920x1080@120;broken|x");
        assert_eq!(c.len(), 1);
        assert!(c[0].fast);
        assert_eq!(summary(&c[0].qualities), "4K at 30, 1080p at 120");
    }
}
