//! One running camera: opens it, unpacks its pictures and hands each one on as a [`Frame`].
use crate::devices::{Camera, Quality, Source};
use crate::frame::Frame;
use anyhow::{Context, Result, anyhow};
use gst::prelude::*;
use serde::Serialize;
use std::sync::Arc;

/// Why there's no picture. The window has a screen for each.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Trouble {
    /// No camera is connected (or it was just unplugged).
    None,
    /// Another app has it.
    Busy,
    /// The system doesn't let this user or sandbox open it.
    Perm,
    /// Anything else, with details in the log.
    Failed,
}

pub type OnFrame = Arc<dyn Fn(Arc<Frame>) + Send + Sync>;
pub type OnTrouble = Arc<dyn Fn(Trouble) + Send + Sync>;

pub struct Capture {
    pipeline: gst::Pipeline,
}

/// All pipelines run on the system clock with their times counted from zero of that clock, so a camera's
/// and a microphone's times can be compared directly.
pub fn on_system_clock(p: &gst::Pipeline) {
    p.use_clock(Some(&gst::SystemClock::obtain()));
    p.set_start_time(gst::ClockTime::NONE);
    p.set_base_time(gst::ClockTime::ZERO);
}

fn quote(s: &str) -> String {
    format!("\"{}\"", s.replace('\\', "\\\\").replace('"', "\\\""))
}

/// The pipeline text for a camera at a quality.
fn describe(cam: &Camera, q: &Quality) -> String {
    let size = format!("width={},height={},framerate={}/{}", q.w, q.h, q.rate.0, q.rate.1);
    let caps = if q.jpeg { format!("image/jpeg,{size} ! jpegdec") } else { format!("video/x-raw,{size}") };
    let src = match &cam.source {
        Source::V4l2(p) => format!("v4l2src name=src device={} do-timestamp=true ! {caps}", quote(p)),
        Source::PipeWire(n) => format!("pipewiresrc name=src target-object={} do-timestamp=true ! {caps}", quote(n)),
        // It gives every picture the time it was taken itself.
        Source::Mf(p) => format!("mfvideosrc name=src device-path={} ! {caps}", quote(p)),
        Source::Test(s) if s.ends_with(".png") => format!(
            "filesrc location={} ! pngdec ! videoconvert ! videoscale ! video/x-raw,format=I420,width={},height={},pixel-aspect-ratio=1/1 ! imagefreeze is-live=true ! video/x-raw,framerate={}/{}",
            quote(s),
            q.w,
            q.h,
            q.rate.0,
            q.rate.1
        ),
        Source::Test(s) => format!("videotestsrc name=src is-live=true pattern={s} ! video/x-raw,format=I420,{size}"),
    };
    format!("{src} ! videoconvert n-threads=2 ! video/x-raw,format=I420 ! appsink name=out sync=false max-buffers=2 drop=true enable-last-sample=false")
}

/// Windows' numbers for a camera that another app has, or just took.
const BUSY: [&str; 3] = ["0xc00d3704", "0xc00d3ea3", "0x80070020"];

/// What a GStreamer error means for the person looking at the window.
pub fn trouble(e: &gst::glib::Error, debug: &str) -> Trouble {
    let d = debug.to_lowercase();
    if e.matches(gst::ResourceError::Busy) || d.contains("device or resource busy") || d.contains("is busy") || BUSY.iter().any(|b| d.contains(b)) {
        Trouble::Busy
    } else if e.matches(gst::ResourceError::NotAuthorized) || d.contains("permission denied") || d.contains("operation not permitted") || d.contains("0x80070005") {
        Trouble::Perm
    } else if e.matches(gst::ResourceError::NotFound) || d.contains("no such device") || d.contains("no such file") || d.contains("target not found") {
        Trouble::None
    } else {
        Trouble::Failed
    }
}

impl Capture {
    /// Opens the camera. Returns once it has been asked to start; pictures and problems arrive through the callbacks.
    pub fn start(cam: &Camera, q: &Quality, on_frame: OnFrame, on_trouble: OnTrouble) -> Result<Self> {
        let pipeline = gst::parse::launch(&describe(cam, q))?.downcast::<gst::Pipeline>().map_err(|_| anyhow!("not a pipeline"))?;
        on_system_clock(&pipeline);
        let sink = pipeline.by_name("out").and_downcast::<gst_app::AppSink>().context("no sink")?;
        let mut info: Option<(gst::Caps, gst_video::VideoInfo)> = None;
        sink.set_callbacks(
            gst_app::AppSinkCallbacks::builder()
                .new_sample(move |s| {
                    let sample = s.pull_sample().map_err(|_| gst::FlowError::Eos)?;
                    let caps = sample.caps().ok_or(gst::FlowError::Error)?;
                    if info.as_ref().is_none_or(|(c, _)| c.as_ref() != caps) {
                        // Every frame says 30 a second, whatever the camera does: its own time says when it was taken, and
                        // pictures from two cameras with different speeds could not be put together otherwise.
                        let mut same = caps.to_owned();
                        same.make_mut().set("framerate", gst::Fraction::new(30, 1));
                        let i = gst_video::VideoInfo::from_caps(&same).map_err(|_| gst::FlowError::NotNegotiated)?;
                        info = Some((caps.to_owned(), i));
                    }
                    let vi = &info.as_ref().expect("just set").1;
                    let buf = sample.buffer_owned().ok_or(gst::FlowError::Error)?;
                    let t = buf.pts().or_else(now).unwrap_or(gst::ClockTime::ZERO);
                    if let Ok(f) = Frame::new(buf, vi, t) {
                        on_frame(f);
                    }
                    Ok(gst::FlowSuccess::Ok)
                })
                .build(),
        );
        let bus = pipeline.bus().context("no bus")?;
        bus.set_sync_handler(move |_, msg| {
            match msg.view() {
                gst::MessageView::Error(e) => {
                    let debug = e.debug().map(|d| d.to_string()).unwrap_or_default();
                    eprintln!("camera: {} ({debug})", e.error());
                    on_trouble(trouble(&e.error(), &debug));
                }
                gst::MessageView::Eos(_) => on_trouble(Trouble::None),
                _ => {}
            }
            gst::BusSyncReply::Drop
        });
        // A failure here is also reported on the bus, with the reason.
        let _ = pipeline.set_state(gst::State::Playing);
        Ok(Self { pipeline })
    }
}

pub fn now() -> Option<gst::ClockTime> {
    Some(gst::SystemClock::obtain().time())
}

impl Drop for Capture {
    fn drop(&mut self) {
        if let Some(b) = self.pipeline.bus() {
            b.unset_sync_handler();
        }
        let _ = self.pipeline.set_state(gst::State::Null);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::devices::test_cameras;
    use std::sync::mpsc;
    use std::time::Duration;

    #[test]
    fn frames_arrive_with_clock_times() {
        gst::init().unwrap();
        let cam = &test_cameras("Test|x|ball|320x180@30")[0];
        let (tx, rx) = mpsc::channel();
        let before = now().unwrap();
        let _c = Capture::start(cam, &cam.qualities[0], Arc::new(move |f| drop(tx.send(f))), Arc::new(|t| panic!("{t:?}"))).unwrap();
        let a = rx.recv_timeout(Duration::from_secs(5)).unwrap();
        let b = rx.recv_timeout(Duration::from_secs(5)).unwrap();
        assert_eq!((a.width(), a.height()), (320, 180));
        assert!(a.t >= before && b.t > a.t, "{before} {} {}", a.t, b.t);
        assert!((b.t - a.t).mseconds() < 200);
    }

    #[test]
    fn a_missing_camera_says_so() {
        gst::init().unwrap();
        let mut cam = test_cameras("Test|x|ball|320x180@30").remove(0);
        cam.source = if cfg!(windows) { Source::Mf("\\\\?\\usb#not-there".into()) } else { Source::V4l2("/dev/video-that-does-not-exist".into()) };
        let (tx, rx) = mpsc::channel();
        let _c = Capture::start(
            &cam,
            &cam.qualities[0].clone(),
            Arc::new(|_| ()),
            Arc::new(move |t| {
                let _ = tx.send(t);
            }),
        )
        .unwrap();
        // Windows doesn't say why; the camera list notices what is missing there.
        assert_eq!(rx.recv_timeout(Duration::from_secs(5)).unwrap(), if cfg!(windows) { Trouble::Failed } else { Trouble::None });
    }

    #[test]
    fn errors_map_to_the_right_screen() {
        gst::init().unwrap();
        let e = |k| gst::glib::Error::new(k, "x");
        assert_eq!(trouble(&e(gst::ResourceError::Busy), ""), Trouble::Busy);
        assert_eq!(trouble(&e(gst::ResourceError::OpenReadWrite), "Cannot open: Permission denied"), Trouble::Perm);
        assert_eq!(trouble(&e(gst::ResourceError::Failed), "system error: Device or resource busy"), Trouble::Busy);
        assert_eq!(trouble(&e(gst::ResourceError::Read), "odd"), Trouble::Failed);
    }
}
