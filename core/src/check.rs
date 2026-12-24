//! `fluidcamera --check`: records a second of made-up picture and sound and plays it back, to show that every part
//! of GStreamer the app needs is really there. Opens no camera and no microphone. The package tests run it on clean
//! systems, and it helps with bug reports.
use crate::frame::{Rgb, blank};
use crate::record::{Mic, Pace, Plan, Recorder, best_encoder, extension, peek};
use anyhow::{Context, Result, anyhow, bail, ensure};
use gst::prelude::*;
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::time::Duration;

/// Plays a file to the end through the same player the window uses, and says how loud it got (0..=1).
fn play(path: &Path) -> Result<f64> {
    let p = gst::ElementFactory::make("playbin3").build()?;
    let uri = gst::glib::filename_to_uri(path, None)?;
    p.set_property("uri", uri.as_str());
    p.set_property("video-sink", gst::ElementFactory::make("fakesink").property("sync", true).build()?);
    p.set_property("audio-filter", gst::ElementFactory::make("level").property("interval", 50_000_000u64).build()?);
    p.set_state(gst::State::Playing)?;
    let bus = p.bus().context("no bus")?;
    let mut loud = 0f64;
    let end = loop {
        let Some(m) = bus.timed_pop(gst::ClockTime::from_seconds(8)) else { break Err(anyhow!("playing never ended")) };
        match m.view() {
            gst::MessageView::Eos(_) => break Ok(()),
            gst::MessageView::Error(e) => break Err(anyhow!("{} ({})", e.error(), e.debug().unwrap_or_default())),
            gst::MessageView::Element(e) => {
                if let Some(s) = e.structure() {
                    if s.name() == "missing-plugin" {
                        break Err(anyhow!("missing: {}", s.get::<String>("name").unwrap_or_default()));
                    }
                    if let Ok(v) = s.get::<gst::glib::ValueArray>("rms") {
                        loud = v.iter().filter_map(|v| v.get::<f64>().ok()).fold(loud, |l, db| l.max(10f64.powf(db / 20.0)));
                    }
                }
            }
            _ => {}
        }
    };
    let _ = p.set_state(gst::State::Null);
    end.map(|_| loud)
}

fn record(dir: &Path, name: &str, ring: Option<(u32, u32)>) -> Result<std::path::PathBuf> {
    let size = (640, 360);
    let info = gst_video::VideoInfo::builder(gst_video::VideoFormat::I420, size.0, size.1).fps(gst::Fraction::new(30, 1)).build()?;
    let frame = |t| crate::frame::Frame::new(blank(&info)?.into_buffer(), &info, t);
    let now = || crate::camera::now().unwrap_or(gst::ClockTime::ZERO);
    let failed: Arc<Mutex<Option<String>>> = Default::default();
    let f2 = failed.clone();
    let plan = Plan { path: dir.join(name).with_extension(extension(size, 30)), size, fps: 30, sound: true, pace: Pace::Real, ring };
    let r = Arc::new(Recorder::start(plan, &*frame(now())?, move |e| *f2.lock().unwrap() = Some(e))?);
    let r2 = r.clone();
    let mic = Mic::start("test:volume=0.5", Arc::new(move |b, t| r2.sound(b, t)), |_| (), || ())?;
    for _ in 0..36 {
        r.video(&*frame(now())?);
        std::thread::sleep(Duration::from_millis(33));
    }
    drop(mic);
    let r = Arc::into_inner(r).context("the recorder is still in use")?;
    let files = r.stop()?;
    if let Some(e) = failed.lock().unwrap().take() {
        bail!(e);
    }
    files.into_iter().next().context("no file")
}

/// Runs everything and prints a line for each part. True if all of it works.
pub fn run() -> bool {
    let _ = gst::init();
    let dir = std::env::temp_dir().join(format!("fluidcamera-check-{}", std::process::id()));
    let _ = std::fs::create_dir_all(&dir);
    let mut good = true;
    let mut say = |what: &str, r: Result<String>| match r {
        Ok(t) => println!("ok    {what}: {t}"),
        Err(e) => {
            good = false;
            println!("FAIL  {what}: {e:#}");
        }
    };
    #[cfg(not(windows))]
    let parts = ["v4l2src", "jpegdec", "pulsesrc", "pulsesink", "autoaudiosink", "level", "imagefreeze", "splitmuxsink", "oggdemux", "vorbisdec"];
    #[cfg(windows)]
    let parts = ["mfvideosrc", "jpegdec", "wasapi2src", "wasapi2sink", "autoaudiosink", "level", "imagefreeze", "splitmuxsink", "avdec_h264", "avdec_aac", "opusdec"];
    let gone: Vec<&str> = parts.into_iter().filter(|p| gst::ElementFactory::find(p).is_none()).collect();
    say("parts", if gone.is_empty() { Ok(format!("all {}", parts.len())) } else { Err(anyhow!("missing: {}", gone.join(", "))) });
    say("video encoder", Ok(best_encoder((640, 360), 30).into()));
    let one = record(&dir, "check", None);
    if let Ok(f) = &one {
        say(
            "a recording's length and picture",
            peek(f).and_then(|(l, p)| {
                ensure!((0.8..2.0).contains(&l.as_secs_f64()) && p.w == 640, "{l:?}, {}×{}", p.w, p.h);
                Ok(format!("{:.1} s", l.as_secs_f64()))
            }),
        );
        say(
            "playing it with sound",
            play(f).and_then(|l| {
                ensure!(l > 0.1, "it is silent");
                Ok(format!("loudness {l:.2}"))
            }),
        );
    }
    say("recording with sound", one.map(|f| f.extension().unwrap_or_default().to_string_lossy().into_owned()));
    say(
        "loop recording",
        record(&dir, "loop", Some((300, 2))).and_then(|f| play(&f)).and_then(|l| {
            ensure!(l > 0.1, "it is silent");
            Ok("plays".into())
        }),
    );
    say("photos", crate::photo::jpeg(&Rgb::new(64, 64, [200, 100, 50]), 90, None).map(|j| format!("{} bytes", j.len())));
    let _ = std::fs::remove_dir_all(&dir);
    good
}

#[cfg(test)]
#[test]
fn everything_works_where_the_tests_run() {
    assert!(run());
}
