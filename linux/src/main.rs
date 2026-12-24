//! FluidCamera for Linux.
mod bridge;

use fluidcamera_core::engine::Engine;
use std::ffi::CString;

const VERSION: &str = env!("CARGO_PKG_VERSION");
const HELP: &str = "FluidCamera, a private camera

  fluidcamera                 open the window
  fluidcamera --photo         take a photo now
  fluidcamera --bg-video      start or stop background video
  fluidcamera --bg-photos     start or stop background photos
  fluidcamera --version

If FluidCamera is already open, it does what you ask in that window.";

fn main() {
    let mut command = None;
    for a in std::env::args().skip(1) {
        match a.as_str() {
            "--photo" | "--bg-video" | "--bg-photos" => command = Some(a[2..].to_string()),
            "--version" | "-V" => return println!("FluidCamera {VERSION}"),
            "--help" | "-h" => return println!("{HELP}"),
            _ => {
                eprintln!("Unknown option {a}. See fluidcamera --help");
                std::process::exit(2);
            }
        }
    }
    let Some(engine) = Engine::start(VERSION, command.as_deref(), Box::new(bridge::emit), Box::new(bridge::draw_frame)) else {
        // Another window is open and has the command now.
        return;
    };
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
    // Skips the teardown of libraries that don't expect to be unloaded; everything of ours is saved and closed.
    std::process::exit(code);
}
