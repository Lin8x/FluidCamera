//! Recording: encodes frames and sound into a file while the camera keeps running on its own.
//!
//! The recorder is a separate pipeline that is handed frames. Starting, pausing or stopping it never
//! touches the camera, so the preview doesn't blink and photos can be taken meanwhile.
use crate::camera::{now, on_system_clock};
use crate::frame::Frame;
use anyhow::{Context, Result, anyhow, bail};
use gst::ClockTime;
use gst::prelude::*;
use gst_video::prelude::*;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

/// How frame times become times in the file.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Pace {
    /// As it happened.
    Real,
    /// Every frame counts as 1/30 s (timelapse).
    Count,
    /// Slowed down this many times (slow motion).
    Slow(u32),
}

#[derive(Clone, Debug)]
pub struct Plan {
    pub path: PathBuf,
    pub size: (u32, u32),
    pub fps: i32,
    pub sound: bool,
    pub pace: Pace,
    /// Loop recording: seconds per file, and how many files are kept.
    pub ring: Option<(u32, u32)>,
}

/// H.264 encoders from fastest to most widely available, with the settings for a bitrate (kbit/s) and
/// a key frame every two seconds. VP8 is always there, in a WebM file.
fn encoder(name: &str, kbps: u32, fps: i32) -> String {
    let gop = fps * 2;
    match name {
        "vah264enc" | "vah264lpenc" => format!("{name} bitrate={kbps} key-int-max={gop} ! h264parse"),
        "mfh264enc" => format!("{name} bitrate={kbps} gop-size={gop} rc-mode=pcvbr max-bitrate={} ! h264parse", kbps * 3 / 2),
        "nvh264enc" => format!("{name} bitrate={kbps} gop-size={gop} ! h264parse"),
        "x264enc" => format!("{name} bitrate={kbps} key-int-max={gop} speed-preset=superfast bframes=0 rc-lookahead=5 sync-lookahead=0 threads=4 ! h264parse"),
        "openh264enc" => format!("{name} bitrate={} gop-size={gop} complexity=low rate-control=bitrate ! h264parse", kbps * 1000),
        _ => format!("vp8enc target-bitrate={} keyframe-max-dist={gop} deadline=1 cpu-used=8 threads=4 end-usage=vbr", kbps * 1000),
    }
}
#[cfg(not(windows))]
pub const ENCODERS: [&str; 6] = ["vah264enc", "vah264lpenc", "nvh264enc", "x264enc", "openh264enc", "vp8enc"];
/// Media Foundation brings the graphics card's encoder, and Windows' own where there is none.
#[cfg(windows)]
pub const ENCODERS: [&str; 2] = ["mfh264enc", "vp8enc"];

fn kbps(size: (u32, u32), fps: i32) -> u32 {
    (size.0 as f64 * size.1 as f64 * fps.clamp(15, 60) as f64 * 0.13 / 1000.0) as u32
}

/// The best encoder that really works here at this size. Hardware encoders are often installed but not
/// usable, so each is tried on a few made-up frames once and the answer remembered.
pub fn best_encoder(size: (u32, u32), fps: i32) -> &'static str {
    type Tried = Vec<((u32, u32), &'static str)>;
    static KNOWN: OnceLock<Mutex<Tried>> = OnceLock::new();
    let known = KNOWN.get_or_init(Default::default);
    let mut known = known.lock().unwrap();
    if let Some((_, e)) = known.iter().find(|(s, _)| *s == size) {
        return e;
    }
    let wish = std::env::var("FLUIDCAMERA_ENCODER").ok();
    let found = ENCODERS
        .into_iter()
        .filter(|e| wish.as_deref().is_none_or(|w| w == *e))
        .find(|e| gst::ElementFactory::find(e).is_some() && works(e, size, fps))
        .unwrap_or("vp8enc");
    known.push((size, found));
    found
}

fn works(name: &str, size: (u32, u32), fps: i32) -> bool {
    let text = format!(
        "videotestsrc num-buffers=3 ! video/x-raw,format=I420,width={},height={},framerate={fps}/1 ! videoconvert ! {} ! fakesink",
        size.0,
        size.1,
        encoder(name, 4000, fps)
    );
    let Ok(p) = gst::parse::launch(&text) else { return false };
    let ok = p.set_state(gst::State::Playing).is_ok()
        && p.bus().is_some_and(|b| {
            b.timed_pop_filtered(ClockTime::from_seconds(4), &[gst::MessageType::Eos, gst::MessageType::Error]).is_some_and(|m| m.type_() == gst::MessageType::Eos)
        });
    let _ = p.set_state(gst::State::Null);
    ok
}

fn sound_encoder(webm: bool) -> &'static str {
    let have = |n: &str| gst::ElementFactory::find(n).is_some();
    match () {
        _ if webm => "opusenc bitrate=128000",
        _ if have("mfaacenc") => "mfaacenc bitrate=160000 ! aacparse",
        _ if have("fdkaacenc") => "fdkaacenc bitrate=160000 ! aacparse",
        _ if have("avenc_aac") => "avenc_aac bitrate=160000 ! aacparse",
        _ if have("voaacenc") => "voaacenc bitrate=160000 ! aacparse",
        _ => "opusenc bitrate=128000 ! opusparse",
    }
}

/// Which file ending recordings of this size get (mp4 with H.264, webm with VP8).
pub fn extension(size: (u32, u32), fps: i32) -> &'static str {
    if best_encoder(size, fps) == "vp8enc" { "webm" } else { "mp4" }
}

struct Times {
    start: Option<ClockTime>,
    skipped: ClockTime,
    paused: Option<ClockTime>,
    frames: u64,
    last: ClockTime,
}

pub struct Recorder {
    pipeline: gst::Pipeline,
    video: gst_app::AppSrc,
    sound: Option<gst_app::AppSrc>,
    times: Mutex<Times>,
    pub plan: Plan,
    files: Arc<Mutex<Vec<PathBuf>>>,
    ended: Arc<Mutex<Option<Result<(), String>>>>,
}

impl Recorder {
    /// Gets a file ready. `first` only gives the picture's colour encoding. `failed` runs (once, on another
    /// thread) if writing stops working, for example because the disk is full.
    pub fn start(plan: Plan, first: &Frame, failed: impl Fn(String) + Send + Sync + 'static) -> Result<Self> {
        if let Some(d) = plan.path.parent() {
            std::fs::create_dir_all(d).with_context(|| format!("can't create {}", d.display()))?;
        }
        // Opening a finished recording again would empty it.
        if plan.path.is_file() {
            bail!("{} already exists", plan.path.display());
        }
        let out_fps = if plan.pace == Pace::Real { plan.fps } else { 30 };
        let enc = best_encoder(plan.size, out_fps);
        let webm = plan.path.extension().is_some_and(|e| e == "webm");
        let mux = if webm { "webmmux" } else { "mp4mux" };
        // A file that is cut off (a crash, an empty battery) still plays: it is written in short pieces and
        // turned into an ordinary MP4 at the end.
        let mux_set = if webm { "" } else { "fragment-duration=1000 fragment-mode=first-moov-then-finalise" };
        let sink = if let Some((secs, keep)) = plan.ring {
            format!(
                "splitmuxsink name=mux max-size-time={} max-files={keep} send-keyframe-requests=true muxer-factory={mux} muxer-properties=\"properties,{}\"",
                secs as u64 * 1_000_000_000,
                if webm { "streamable=false".into() } else { mux_set.replace(' ', ",") }
            )
        } else {
            format!("{mux} name=mux {mux_set} ! filesink name=file")
        };
        let (vpad, apad) = match (plan.ring.is_some(), webm) {
            (true, _) => ("mux.video", "mux.audio_0"),
            _ => ("mux.", "mux."),
        };
        let mut text = format!(
            "{sink} appsrc name=v format=time max-buffers=8 max-bytes=0 leaky-type=downstream ! queue max-size-buffers=4 max-size-bytes=0 max-size-time=0 ! videoconvert n-threads=2 ! {} ! queue max-size-buffers=0 max-size-bytes=0 max-size-time=8000000000 ! {vpad} ",
            encoder(enc, kbps(plan.size, out_fps), out_fps)
        );
        if plan.sound {
            text += &format!(
                "appsrc name=a format=time max-bytes=4000000 ! queue ! audioconvert ! audioresample ! {} ! queue max-size-buffers=0 max-size-bytes=0 max-size-time=8000000000 ! {apad}",
                sound_encoder(webm)
            );
        }
        let pipeline = gst::parse::launch(&text)?.downcast::<gst::Pipeline>().map_err(|_| anyhow!("not a pipeline"))?;
        on_system_clock(&pipeline);
        let files = Arc::new(Mutex::new(vec![]));
        if let Some(f) = pipeline.by_name("file") {
            f.set_property("location", path_text(&plan.path)?);
            files.lock().unwrap().push(plan.path.clone());
        } else if let Some(m) = pipeline.by_name("mux") {
            let (stem, ext) = (plan.path.with_extension(""), if webm { "webm" } else { "mp4" });
            let (stem, files) = (path_text(&stem)?.to_string(), files.clone());
            let keep = plan.ring.map_or(1, |r| r.1) as usize;
            m.connect("format-location", false, move |a| {
                let n: u32 = a[1].get().unwrap_or(0);
                let p = format!("{stem}_{:03}.{ext}", n + 1);
                let mut l = files.lock().unwrap();
                l.push(p.clone().into());
                // splitmuxsink deletes the oldest file itself; this list only has to agree with it.
                let extra = l.len().saturating_sub(keep);
                l.drain(..extra);
                Some(p.to_value())
            });
        }
        let source = |n: &str| pipeline.by_name(n).and_downcast::<gst_app::AppSrc>();
        let video = source("v").context("no video input")?;
        let vi = first.vf.info();
        let info = gst_video::VideoInfo::builder(gst_video::VideoFormat::I420, plan.size.0, plan.size.1)
            .fps(gst::Fraction::new(out_fps, 1))
            .colorimetry(&vi.colorimetry())
            .build()?;
        video.set_caps(Some(&info.to_caps()?));
        let sound = source("a");
        if let Some(a) = &sound {
            a.set_caps(Some(&Mic::caps()));
        }
        let ended = Arc::new(Mutex::new(None));
        let e2 = ended.clone();
        pipeline.bus().context("no bus")?.set_sync_handler(move |_, m| {
            match m.view() {
                gst::MessageView::Eos(_) => *e2.lock().unwrap() = Some(Ok(())),
                gst::MessageView::Error(e) => {
                    let why = format!("{} ({})", e.error(), e.debug().unwrap_or_default());
                    let mut l = e2.lock().unwrap();
                    if l.is_none() {
                        eprintln!("recorder: {why}");
                        *l = Some(Err(why.clone()));
                        failed(why);
                    }
                }
                _ => {}
            }
            gst::BusSyncReply::Drop
        });
        if pipeline.set_state(gst::State::Playing).is_err() {
            let _ = pipeline.set_state(gst::State::Null);
            bail!("the video encoder didn't start");
        }
        let times = Times { start: None, skipped: ClockTime::ZERO, paused: None, frames: 0, last: ClockTime::ZERO };
        Ok(Self { pipeline, video, sound, times: Mutex::new(times), plan, files, ended })
    }

    /// Adds one finished picture (already `plan.size`).
    pub fn video(&self, f: &Frame) {
        let mut t = self.times.lock().unwrap();
        if t.paused.is_some() {
            return;
        }
        let start = *t.start.get_or_insert(f.t);
        let step = ClockTime::SECOND / 30;
        let at = match self.plan.pace {
            Pace::Real => match f.t.checked_sub(start + t.skipped) {
                Some(at) => at,
                None => return,
            },
            Pace::Count => step * t.frames,
            Pace::Slow(n) => match f.t.checked_sub(start + t.skipped) {
                Some(at) => at * n as u64,
                None => return,
            },
        };
        // Two frames with the same time would confuse the muxer.
        if t.frames > 0 && at <= t.last {
            return;
        }
        t.frames += 1;
        t.last = at;
        drop(t);
        let mut b = f.vf.buffer_owned();
        // The picture's memory stays shared; only the times differ.
        let m = b.make_mut();
        m.set_pts(at);
        m.set_dts(ClockTime::NONE);
        m.set_duration(ClockTime::NONE);
        let _ = self.video.push_buffer(b);
    }

    /// Adds sound taken at clock time `at`.
    pub fn sound(&self, b: &gst::Buffer, at: ClockTime) {
        let Some(a) = &self.sound else { return };
        let t = self.times.lock().unwrap();
        let (None, Some(start)) = (t.paused, t.start) else { return };
        let Some(at) = at.checked_sub(start + t.skipped) else { return };
        drop(t);
        let mut b = b.copy();
        let m = b.make_mut();
        m.set_pts(at);
        m.set_dts(ClockTime::NONE);
        let _ = a.push_buffer(b);
    }

    /// The microphone is gone: finish the sound track so the video can go on without it.
    pub fn end_sound(&self) {
        if let Some(a) = &self.sound {
            let _ = a.end_of_stream();
        }
    }

    pub fn pause(&self, on: bool) {
        let mut t = self.times.lock().unwrap();
        let n = now().unwrap_or(ClockTime::ZERO);
        match (on, t.paused) {
            (true, None) => t.paused = Some(n),
            (false, Some(p)) => {
                t.skipped += n.saturating_sub(p);
                t.paused = None;
            }
            _ => {}
        }
    }
    pub fn paused(&self) -> bool {
        self.times.lock().unwrap().paused.is_some()
    }

    /// How long it has been recording, without the pauses.
    pub fn elapsed(&self) -> Duration {
        let t = self.times.lock().unwrap();
        let Some(s) = t.start else { return Duration::ZERO };
        let end = t.paused.or_else(now).unwrap_or(s);
        Duration::from_nanos(end.saturating_sub(s + t.skipped).nseconds())
    }

    /// Finishes the file and returns what was written. Waits for the encoder to catch up.
    pub fn stop(self) -> Result<Vec<PathBuf>> {
        let _ = self.video.end_of_stream();
        self.end_sound();
        let wait = Instant::now();
        let end = loop {
            if let Some(e) = self.ended.lock().unwrap().take() {
                break e;
            }
            if wait.elapsed() > Duration::from_secs(20) {
                break Err("the encoder didn't finish in time".into());
            }
            std::thread::sleep(Duration::from_millis(10));
        };
        let _ = self.pipeline.set_state(gst::State::Null);
        let frames = self.times.lock().unwrap().frames;
        let files: Vec<_> = self.files.lock().unwrap().drain(..).filter(|p| std::fs::metadata(p).is_ok_and(|m| m.len() > 0)).collect();
        if frames == 0 || files.is_empty() {
            for f in &files {
                let _ = std::fs::remove_file(f);
            }
            bail!("nothing was recorded");
        }
        if let Err(e) = end {
            // The part that was written still plays, so it is kept.
            eprintln!("recorder: ended early: {e}");
        }
        Ok(files)
    }
}

impl Drop for Recorder {
    fn drop(&mut self) {
        let _ = self.pipeline.set_state(gst::State::Null);
    }
}

fn path_text(p: &Path) -> Result<&str> {
    p.to_str().context("the folder's name isn't readable text")
}

/// A running microphone. Used for recording, and for the level meter while its panel is open.
pub struct Mic {
    pipeline: gst::Pipeline,
}
pub type OnSound = Arc<dyn Fn(&gst::Buffer, ClockTime) + Send + Sync>;

impl Mic {
    pub fn caps() -> gst::Caps {
        gst::Caps::builder("audio/x-raw")
            .field("format", "S16LE")
            .field("rate", 48000i32)
            .field("channels", 2i32)
            .field("layout", "interleaved")
            .field("channel-mask", gst::Bitmask::new(3))
            .build()
    }
    /// `level` gets 0..=1 ten times a second; `lost` runs if the microphone goes away.
    pub fn start(id: &str, sound: OnSound, level: impl Fn(f64) + Send + Sync + 'static, lost: impl Fn() + Send + Sync + 'static) -> Result<Self> {
        let src = if let Some(t) = id.strip_prefix("test:") {
            format!("audiotestsrc is-live=true {t}")
        } else if cfg!(windows) {
            "wasapi2src name=src provide-clock=false buffer-time=200000 latency-time=20000".into()
        } else {
            "pulsesrc name=src client-name=FluidCamera provide-clock=false buffer-time=200000 latency-time=20000".into()
        };
        let p = gst::parse::launch(&format!(
            "{src} ! audioconvert ! audioresample ! capsfilter name=c ! level interval=100000000 ! appsink name=out sync=false max-buffers=50 drop=true"
        ))?
        .downcast::<gst::Pipeline>()
        .map_err(|_| anyhow!("not a pipeline"))?;
        on_system_clock(&p);
        if let Some(s) = p.by_name("src")
            && !id.is_empty()
        {
            s.set_property("device", id);
        }
        p.by_name("c").context("no filter")?.set_property("caps", Self::caps());
        let out = p.by_name("out").and_downcast::<gst_app::AppSink>().context("no sink")?;
        out.set_callbacks(
            gst_app::AppSinkCallbacks::builder()
                .new_sample(move |s| {
                    let sample = s.pull_sample().map_err(|_| gst::FlowError::Eos)?;
                    if let Some(b) = sample.buffer_owned()
                        && let Some(t) = b.pts().or_else(now)
                    {
                        sound(&b, t);
                    }
                    Ok(gst::FlowSuccess::Ok)
                })
                .build(),
        );
        p.bus().context("no bus")?.set_sync_handler(move |_, m| {
            match m.view() {
                gst::MessageView::Element(e) => {
                    if let Some(s) = e.structure().filter(|s| s.name() == "level")
                        && let Ok(v) = s.get::<gst::glib::ValueArray>("rms")
                    {
                        let db = v.iter().filter_map(|v| v.get::<f64>().ok()).fold(-90.0, f64::max);
                        level(((db + 54.0) / 54.0).clamp(0.0, 1.0));
                    }
                }
                gst::MessageView::Error(e) => {
                    eprintln!("microphone: {} ({})", e.error(), e.debug().unwrap_or_default());
                    lost();
                }
                _ => {}
            }
            gst::BusSyncReply::Drop
        });
        if p.set_state(gst::State::Playing).is_err() {
            let _ = p.set_state(gst::State::Null);
            bail!("the microphone didn't start");
        }
        Ok(Self { pipeline: p })
    }
}
impl Drop for Mic {
    fn drop(&mut self) {
        if let Some(b) = self.pipeline.bus() {
            b.unset_sync_handler();
        }
        let _ = self.pipeline.set_state(gst::State::Null);
    }
}

/// A recorded file's length and one picture from it, for the captures list.
pub fn peek(path: &Path) -> Result<(Duration, crate::frame::Rgb)> {
    let p = gst::parse::launch(
        "uridecodebin name=d ! videoconvert ! videoscale ! video/x-raw,format=RGB,pixel-aspect-ratio=1/1 ! appsink name=out sync=false max-buffers=1",
    )?
    .downcast::<gst::Pipeline>()
    .map_err(|_| anyhow!("not a pipeline"))?;
    let uri = gst::glib::filename_to_uri(path, None)?;
    p.by_name("d").context("no decoder")?.set_property("uri", uri.as_str());
    let out = p.by_name("out").and_downcast::<gst_app::AppSink>().context("no sink")?;
    let go = || -> Result<_> {
        p.set_state(gst::State::Paused)?;
        let sample = out.try_pull_preroll(ClockTime::from_seconds(8)).context("no picture in this file")?;
        let len = p.query_duration::<ClockTime>().unwrap_or(ClockTime::ZERO);
        let info = gst_video::VideoInfo::from_caps(sample.caps().context("no caps")?)?;
        let f = Frame::new(sample.buffer_owned().context("no picture")?, &info, ClockTime::ZERO)?;
        Ok((Duration::from_nanos(len.nseconds()), f.to_rgb()?))
    };
    let r = go();
    let _ = p.set_state(gst::State::Null);
    r
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::frame::tests::test_frame;

    fn plan(path: PathBuf) -> Plan {
        Plan { path, size: (320, 180), fps: 30, sound: false, pace: Pace::Real, ring: None }
    }
    /// Feeds `n` frames that claim to be `step` apart.
    fn feed(r: &Recorder, n: u64, step: ClockTime) {
        let info = test_frame(320, 180, |_, _| 0).vf.info().clone();
        for i in 0..n {
            let f = test_frame(320, 180, |x, _| (x as u64 + i * 4) as u8);
            r.video(&Frame::new(f.vf.buffer_owned(), &info, ClockTime::SECOND + step * i).unwrap());
            // The input drops frames when they come faster than they can be encoded, as with a real camera.
            std::thread::sleep(Duration::from_millis(3));
        }
    }

    #[test]
    fn records_a_playable_file_of_the_right_length() {
        let d = tempfile::tempdir().unwrap();
        let first = test_frame(320, 180, |_, _| 0);
        let ext = extension((320, 180), 30);
        let r = Recorder::start(plan(d.path().join("a").with_extension(ext)), &first, |e| panic!("{e}")).unwrap();
        feed(&r, 60, ClockTime::SECOND / 30);
        let f = r.stop().unwrap();
        let (len, pic) = peek(&f[0]).unwrap();
        assert!((1.8..2.2).contains(&len.as_secs_f64()), "{len:?}");
        assert_eq!((pic.w, pic.h), (320, 180));
        assert!(Recorder::start(plan(f[0].clone()), &first, |_| ()).is_err(), "never writes over a recording");
        assert!(peek(&f[0]).is_ok());
    }

    #[test]
    fn timelapse_and_slow_motion_change_the_length() {
        let d = tempfile::tempdir().unwrap();
        let first = test_frame(320, 180, |_, _| 0);
        for (pace, step, want) in [(Pace::Count, ClockTime::from_seconds(10), 1.0), (Pace::Slow(4), ClockTime::SECOND / 120, 1.0)] {
            let mut p = plan(d.path().join(format!("x{}", step.nseconds())).with_extension(extension((320, 180), 30)));
            p.pace = pace;
            let r = Recorder::start(p, &first, |e| panic!("{e}")).unwrap();
            feed(&r, 30, step);
            let (len, _) = peek(&r.stop().unwrap()[0]).unwrap();
            assert!((want - 0.2..want + 0.2).contains(&len.as_secs_f64()), "{pace:?}: {len:?}");
        }
    }

    #[test]
    fn sound_and_picture_from_live_sources_with_a_pause() {
        use crate::{camera::Capture, devices::test_cameras};
        gst::init().unwrap();
        let d = tempfile::tempdir().unwrap();
        let cam = &test_cameras("T|x|ball|320x180@30")[0];
        let rec: Arc<Mutex<Option<Recorder>>> = Default::default();
        let (r1, r2) = (rec.clone(), rec.clone());
        let mut p = plan(d.path().join("s").with_extension(extension((320, 180), 30)));
        p.sound = true;
        let camera = Capture::start(
            cam,
            &cam.qualities[0],
            Arc::new(move |f| {
                r1.lock().unwrap().get_or_insert_with(|| Recorder::start(p.clone(), &f, |e| panic!("{e}")).unwrap()).video(&f);
            }),
            Arc::new(|t| panic!("{t:?}")),
        )
        .unwrap();
        let loud = Arc::new(Mutex::new(0.0));
        let l2 = loud.clone();
        let _m = Mic::start(
            "test:volume=0.5",
            Arc::new(move |b, t| {
                if let Some(r) = r2.lock().unwrap().as_ref() {
                    r.sound(b, t)
                }
            }),
            move |v| *l2.lock().unwrap() = v,
            || panic!("lost"),
        )
        .unwrap();
        std::thread::sleep(Duration::from_millis(1200));
        rec.lock().unwrap().as_ref().unwrap().pause(true);
        std::thread::sleep(Duration::from_millis(1000));
        rec.lock().unwrap().as_ref().unwrap().pause(false);
        std::thread::sleep(Duration::from_millis(800));
        drop(camera);
        let r = rec.lock().unwrap().take().unwrap();
        let e = r.elapsed().as_secs_f64();
        let f = r.stop().unwrap();
        assert!((1.6..2.4).contains(&e), "{e}");
        let (len, _) = peek(&f[0]).unwrap();
        assert!((1.6..2.5).contains(&len.as_secs_f64()), "{len:?}");
        assert!(*loud.lock().unwrap() > 0.5);
    }

    #[test]
    fn loop_recording_keeps_only_the_newest_files() {
        let d = tempfile::tempdir().unwrap();
        let first = test_frame(320, 180, |_, _| 0);
        let mut p = plan(d.path().join("BG_1").with_extension(extension((320, 180), 30)));
        p.ring = Some((1, 2));
        let r = Recorder::start(p, &first, |e| panic!("{e}")).unwrap();
        feed(&r, 150, ClockTime::SECOND / 30);
        let files = r.stop().unwrap();
        let on_disk = std::fs::read_dir(d.path()).unwrap().count();
        assert_eq!(files.len(), 2, "{files:?}");
        assert!(on_disk <= 3, "{on_disk} files left");
        assert!(peek(&files[1]).is_ok());
    }

    // Only Linux has a file that is always full.
    #[cfg(target_os = "linux")]
    #[test]
    fn a_full_disk_is_reported() {
        let first = test_frame(320, 180, |_, _| 0);
        let (tx, rx) = std::sync::mpsc::channel();
        let mut p = plan("/dev/full".into());
        p.path = "/dev/full".into();
        let Ok(r) = Recorder::start(p, &first, move |e| drop(tx.send(e))) else { return };
        feed(&r, 90, ClockTime::SECOND / 30);
        assert!(rx.recv_timeout(Duration::from_secs(5)).is_ok());
    }
}
