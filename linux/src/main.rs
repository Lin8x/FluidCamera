//! FluidCamera for Linux and Windows.
// No terminal window next to the real one. The tests talk to the program through its terminal.
#![cfg_attr(all(windows, not(feature = "testing")), windows_subsystem = "windows")]
mod bridge;

use fluidcamera_core::engine::Engine;
use std::ffi::CString;

const VERSION: &str = env!("CARGO_PKG_VERSION");
const HELP: &str = "FluidCamera, a private camera

  fluidcamera                 open the window
  fluidcamera --photo         take a photo now
  fluidcamera --bg-video      start or stop background video
  fluidcamera --bg-photos     start or stop background photos
  fluidcamera --check         see whether video and sound work here (opens no camera or microphone)
  fluidcamera --version

If FluidCamera is already open, it does what you ask in that window.";

const GST: [&str; 3] = ["GST_PLUGIN_SYSTEM_PATH_1_0", "GST_PLUGIN_SCANNER_1_0", "GST_REGISTRY_1_0"];

#[cfg(not(windows))]
/// The AppImage and the tarball carry GStreamer's plugins in ../lib.
fn use_bundled_plugins() -> bool {
    let Some(root) = std::env::current_exe().ok().and_then(|e| Some(e.parent()?.parent()?.to_path_buf())) else { return false };
    if !root.join("share/fluidcamera-bundle").is_file() {
        return false;
    }
    let plugins = root.join("lib/gstreamer-1.0");
    let values = [plugins.clone(), plugins.join("gst-plugin-scanner"), fluidcamera_core::settings::cache_dir().join("gstreamer.bin")];
    let _ = std::fs::create_dir_all(fluidcamera_core::settings::cache_dir());
    // SAFETY: the first thing the program does; there is only one thread.
    unsafe { GST.iter().zip(values).for_each(|(k, v)| std::env::set_var(k, v)) };
    true
}

/// On Windows everything lies next to the program. Plugins are read in this process the first time, since the
/// separate program for that would open a terminal window.
#[cfg(windows)]
fn use_bundled_plugins() -> bool {
    let Some(root) = std::env::current_exe().ok().and_then(|e| Some(e.parent()?.to_path_buf())) else { return false };
    if !root.join("fluidcamera-bundle").is_file() {
        return false;
    }
    let cache = fluidcamera_core::settings::cache_dir();
    let _ = std::fs::create_dir_all(&cache);
    // SAFETY: the first thing the program does; there is only one thread.
    unsafe {
        std::env::set_var(GST[0], root.join("lib\\gstreamer-1.0"));
        std::env::set_var(GST[2], cache.join("gstreamer.bin"));
        std::env::set_var("GST_REGISTRY_FORK", "no");
    }
    true
}

fn main() {
    #[cfg(windows)]
    {
        fluidcamera_core::desktop::use_terminal();
        fluidcamera_core::desktop::name_process();
    }
    let mut command = None;
    for a in std::env::args().skip(1) {
        match a.as_str() {
            "--photo" | "--bg-video" | "--bg-photos" => command = Some(a[2..].to_string()),
            "--check" => {
                use_bundled_plugins();
                std::process::exit(!fluidcamera_core::check::run() as i32);
            }
            "--version" | "-V" => return println!("FluidCamera {VERSION}"),
            "--help" | "-h" => return println!("{HELP}"),
            _ => {
                eprintln!("Unknown option {a}. See fluidcamera --help");
                std::process::exit(2);
            }
        }
    }
    // Camera pictures are megabytes each and come thirty times a second. Handing them back to the system instead of
    // keeping them for later saves tens of megabytes.
    #[cfg(target_env = "gnu")]
    // SAFETY: plain numbers, before any other thread exists.
    unsafe {
        libc::mallopt(libc::M_ARENA_MAX, 2);
        libc::mallopt(libc::M_MMAP_THRESHOLD, 512 * 1024);
        libc::mallopt(libc::M_TRIM_THRESHOLD, 1024 * 1024);
    }
    let bundled = use_bundled_plugins();
    let Some(engine) = Engine::start(VERSION, command.as_deref(), Box::new(bridge::emit), Box::new(bridge::draw_frame)) else {
        // Another window is open and has the command now.
        return;
    };
    if bundled {
        // Apps started from here (an editor, the file manager) must not find our plugins.
        // SAFETY: GStreamer has read them, and nothing else reads the environment at this moment.
        unsafe { GST.iter().for_each(|k| std::env::remove_var(k)) };
    }
    for n in 0..3 {
        engine.view(n).on_change(move || bridge::poke(n));
    }
    let engine = bridge::ENGINE.get_or_init(|| engine);
    if let Some(c) = command {
        bridge::emit("do", c.into());
    }
    let args: Vec<CString> = std::env::args_os().map(|a| CString::new(a.into_encoded_bytes()).unwrap_or_default()).collect();
    let mut argv: Vec<_> = args.iter().map(|a| a.as_ptr().cast_mut()).chain([std::ptr::null_mut()]).collect();
    let version = CString::new(VERSION).unwrap_or_default();
    // SAFETY: argv is a null-ended list that lives until the call returns, as C expects.
    let code = unsafe { bridge::fc_run(args.len() as i32, argv.as_mut_ptr(), version.as_ptr()) };
    engine.shutdown();
    #[cfg(windows)]
    fluidcamera_core::updates::finish();
    // Skips the teardown of libraries that don't expect to be unloaded; everything of ours is saved and closed.
    std::process::exit(code);
}
