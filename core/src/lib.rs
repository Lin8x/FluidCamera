//! FluidCamera's shared core. It knows cameras, files and settings, and nothing about any window.
//! The app talks to it through [`engine::Engine`]: commands in, events out, both as JSON.
pub mod camera;
pub mod check;
pub mod controls;
#[cfg(target_os = "linux")]
pub mod desktop;
#[cfg(windows)]
#[path = "windows.rs"]
pub mod desktop;
pub mod devices;
pub mod engine;
pub mod frame;
pub mod library;
pub mod lock;
pub mod photo;
pub mod play;
pub mod qr;
pub mod record;
pub mod scan;
pub mod settings;
pub mod updates;

pub use {gst, gst_video};
