//! Plays a recorded video inside the window, through the same kind of frames as the camera.
use crate::frame::Frame;
use anyhow::{Context, Result, anyhow};
use gst::prelude::*;
use std::path::Path;
use std::sync::Arc;

pub struct Player {
    pipeline: gst::Element,
}

impl Player {
    pub fn open(path: &Path, on_frame: impl Fn(Arc<Frame>) + Send + Sync + 'static, ended: impl Fn() + Send + Sync + 'static) -> Result<Self> {
        let sink = gst::parse::bin_from_description(
            "videoconvert n-threads=2 ! video/x-raw,format=I420,pixel-aspect-ratio=1/1 ! appsink name=out max-buffers=2 enable-last-sample=false",
            true,
        )?;
        let on_frame = Arc::new(on_frame);
        let show = move |s: gst::Sample| -> Option<()> {
            let info = gst_video::VideoInfo::from_caps(s.caps()?).ok()?;
            on_frame(Frame::new(s.buffer_owned()?, &info, gst::ClockTime::ZERO).ok()?);
            Some(())
        };
        let s2 = show.clone();
        sink.by_name("out").and_downcast::<gst_app::AppSink>().context("no sink")?.set_callbacks(
            gst_app::AppSinkCallbacks::builder()
                .new_sample(move |s| {
                    show(s.pull_sample().map_err(|_| gst::FlowError::Eos)?);
                    Ok(gst::FlowSuccess::Ok)
                })
                // The first picture shows while still paused.
                .new_preroll(move |s| {
                    s2(s.pull_preroll().map_err(|_| gst::FlowError::Eos)?);
                    Ok(gst::FlowSuccess::Ok)
                })
                .build(),
        );
        let uri = gst::glib::filename_to_uri(path, None)?;
        let p = gst::ElementFactory::make("playbin3").property("uri", uri.as_str()).property("video-sink", &sink).build().map_err(|e| anyhow!("{e}"))?;
        p.bus().context("no bus")?.set_sync_handler(move |_, m| {
            match m.view() {
                gst::MessageView::Eos(_) => ended(),
                gst::MessageView::Error(e) => {
                    eprintln!("player: {} ({})", e.error(), e.debug().unwrap_or_default());
                    ended();
                }
                _ => {}
            }
            gst::BusSyncReply::Drop
        });
        let me = Self { pipeline: p };
        me.pipeline.set_state(gst::State::Paused)?;
        Ok(me)
    }
    pub fn play(&self, on: bool) {
        // Playing again after the end starts over.
        if let (true, Some((at, len))) = (on, self.position())
            && len > 0.0
            && at >= len - 0.05
        {
            self.seek(0.0);
        }
        let _ = self.pipeline.set_state(if on { gst::State::Playing } else { gst::State::Paused });
    }
    pub fn seek(&self, seconds: f64) {
        let t = gst::ClockTime::from_nseconds((seconds.max(0.0) * 1e9) as u64);
        let _ = self.pipeline.seek_simple(gst::SeekFlags::FLUSH | gst::SeekFlags::ACCURATE, t);
    }
    /// Seconds played and total length.
    pub fn position(&self) -> Option<(f64, f64)> {
        let s = |t: gst::ClockTime| t.nseconds() as f64 / 1e9;
        Some((s(self.pipeline.query_position::<gst::ClockTime>()?), s(self.pipeline.query_duration::<gst::ClockTime>()?)))
    }
}
impl Drop for Player {
    fn drop(&mut self) {
        if let Some(b) = self.pipeline.bus() {
            b.unset_sync_handler();
        }
        let _ = self.pipeline.set_state(gst::State::Null);
    }
}

#[cfg(windows)]
pub use crate::desktop::click as shutter_sound;

/// The desktop's own shutter sound, at the notification volume. Silent if the desktop has none.
#[cfg(not(windows))]
pub fn shutter_sound() {
    let dirs = std::env::var("XDG_DATA_DIRS").unwrap_or_else(|_| "/usr/local/share:/usr/share".into());
    let Some(f) = dirs.split(':').map(|d| Path::new(d).join("sounds/freedesktop/stereo/camera-shutter.oga")).find(|f| f.is_file()) else { return };
    std::thread::spawn(move || {
        let play = || -> Option<()> {
            let p = gst::parse::launch("filesrc name=f ! oggdemux ! vorbisdec ! audioconvert ! audioresample ! pulsesink name=s client-name=FluidCamera")
                .ok()?
                .downcast::<gst::Pipeline>()
                .ok()?;
            p.by_name("f")?.set_property("location", f.to_str()?);
            p.by_name("s")?.set_property("stream-properties", gst::Structure::builder("p").field("media.role", "event").build());
            let _ = p.set_state(gst::State::Playing);
            p.bus()?.timed_pop_filtered(gst::ClockTime::from_seconds(3), &[gst::MessageType::Eos, gst::MessageType::Error]);
            let _ = p.set_state(gst::State::Null);
            Some(())
        };
        play();
    });
}
