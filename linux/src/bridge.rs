//! Where Rust and Qt meet: one QML object that passes commands and events as JSON text, and the plain
//! functions the C++ preview uses to get at camera frames.
use cxx_qt::{CxxQtThread, Threading};
use cxx_qt_lib::QString;
use fluidcamera_core::engine::{Engine, View};
use fluidcamera_core::frame::Frame;
use fluidcamera_core::gst_video;
use serde_json::Value;
use std::ffi::{CString, c_void};
use std::pin::Pin;
use std::sync::{Arc, Mutex, OnceLock};

#[cxx_qt::bridge]
mod ffi {
    unsafe extern "C++" {
        include!("cxx-qt-lib/qstring.h");
        type QString = cxx_qt_lib::QString;
    }
    extern "RustQt" {
        #[qobject]
        #[qml_element]
        #[qml_singleton]
        type Core = super::CoreRust;

        /// Something happened; `data` is JSON.
        #[qsignal]
        fn told(self: Pin<&mut Core>, name: &QString, data: &QString);

        /// Runs a command. Both the arguments and the answer are JSON.
        #[qinvokable]
        fn call(self: &Core, command: &QString, args: &QString) -> QString;

        /// The window is ready for events.
        #[qinvokable]
        fn listen(self: Pin<&mut Core>);
    }
    impl cxx_qt::Threading for Core {}
}

#[derive(Default)]
pub struct CoreRust;

pub static ENGINE: OnceLock<Engine> = OnceLock::new();

/// Events that came before the window was ready wait here.
enum Out {
    Early(Vec<(String, Value)>),
    Window(CxxQtThread<ffi::Core>),
}
static OUT: Mutex<Out> = Mutex::new(Out::Early(vec![]));

pub fn emit(name: &str, v: Value) {
    match &mut *OUT.lock().unwrap() {
        Out::Early(l) => l.push((name.into(), v)),
        Out::Window(t) => send(t, name, &v),
    }
}
fn send(t: &CxxQtThread<ffi::Core>, name: &str, v: &Value) {
    let (n, d) = (name.to_owned(), v.to_string());
    let _ = t.queue(move |c| c.told(&QString::from(&n), &QString::from(&d)));
}

impl ffi::Core {
    fn call(&self, command: &QString, args: &QString) -> QString {
        let a = serde_json::from_str(&args.to_string()).unwrap_or(Value::Null);
        let r = ENGINE.get().map_or(Value::Null, |e| e.call(&command.to_string(), &a));
        QString::from(&r.to_string())
    }
    fn listen(self: Pin<&mut Self>) {
        let t = self.qt_thread();
        let mut o = OUT.lock().unwrap();
        if let Out::Early(l) = &*o {
            l.iter().for_each(|(n, v)| send(&t, n, v));
        }
        *o = Out::Window(t);
    }
}

// ---- for cpp/ ----

unsafe extern "C" {
    pub fn fc_run(argc: i32, argv: *mut *mut std::ffi::c_char, version: *const std::ffi::c_char) -> i32;
    fn fc_poke(view: i32);
    fn fc_draw_frame(id: *const std::ffi::c_char, w: i32, h: i32, rgba: *mut u8) -> bool;
}
pub fn poke(view: usize) {
    // SAFETY: may be called from any thread.
    unsafe { fc_poke(view as i32) }
}
/// Draws a photo frame with Qt's painter.
pub fn draw_frame(id: &str, w: u32, h: u32) -> Option<Vec<u8>> {
    let id = CString::new(id).ok()?;
    let mut px = vec![0; w as usize * h as usize * 4];
    // SAFETY: `px` holds w × h four-byte pixels, which is what the function fills.
    unsafe { fc_draw_frame(id.as_ptr(), w as i32, h as i32, px.as_mut_ptr()) }.then_some(px)
}

/// Mirrors `FcFrame` in cpp/core.h.
#[repr(C)]
pub struct FcFrame {
    plane: [*const u8; 3],
    stride: [i32; 3],
    width: i32,
    height: i32,
    colour: [f32; 12],
    serial: u64,
    keep: *mut c_void,
}

fn view(n: i32) -> Option<&'static View> {
    ENGINE.get().filter(|_| (0..3).contains(&n)).map(|e| e.view(n as usize))
}

/// How to get red, green and blue from a frame's brightness and colour values.
fn colour(f: &Frame) -> [f32; 12] {
    use gst_video::prelude::*;
    let c = f.vf.info().colorimetry();
    let (kr, kb) = match c.matrix() {
        gst_video::VideoColorMatrix::Bt709 => (0.2126, 0.0722),
        gst_video::VideoColorMatrix::Bt2020 => (0.2627, 0.0593),
        _ => (0.299, 0.114),
    };
    let kg = 1.0 - kr - kb;
    let (ys, y0, cs) = if c.range() == gst_video::VideoColorRange::Range0_255 { (1.0, 0.0, 1.0) } else { (255.0 / 219.0, 16.0 / 255.0, 255.0 / 224.0) };
    let (rv, bu) = (2.0 * (1.0 - kr) * cs, 2.0 * (1.0 - kb) * cs);
    let (gu, gv) = (-bu * kb / kg, -rv * kr / kg);
    let half = 128.0 / 255.0;
    let o = -y0 * ys;
    [ys, 0.0, rv, o - rv * half, ys, gu, gv, o - (gu + gv) * half, ys, bu, 0.0, o - bu * half]
}

/// # Safety
/// `out` must point to an `FcFrame`. The result has to be given back with [`fc_frame_release`].
#[unsafe(no_mangle)]
pub unsafe extern "C" fn fc_frame_acquire(n: i32, seen: u64, out: *mut FcFrame) -> bool {
    use gst_video::prelude::*;
    let Some((Some(f), serial)) = view(n).map(|v| v.latest()) else { return false };
    if serial == seen {
        return false;
    }
    let p = std::array::from_fn(|i| f.vf.plane_data(i as u32).map_or(std::ptr::null(), |d| d.as_ptr()));
    let stride = std::array::from_fn(|i| f.vf.plane_stride()[i]);
    let v = FcFrame { plane: p, stride, width: f.width() as i32, height: f.height() as i32, colour: colour(&f), serial, keep: Arc::into_raw(f) as *mut c_void };
    // SAFETY: the caller passes room for one.
    unsafe { out.write(v) };
    true
}
/// # Safety
/// `keep` must come from [`fc_frame_acquire`], once.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn fc_frame_release(keep: *mut c_void) {
    // SAFETY: made by Arc::into_raw above.
    drop(unsafe { Arc::from_raw(keep as *const Frame) });
}
/// # Safety
/// `width` and `height` must point to one number each.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn fc_frame_size(n: i32, width: *mut i32, height: *mut i32) -> bool {
    let Some((Some(f), _)) = view(n).map(|v| v.latest()) else { return false };
    // SAFETY: as documented.
    unsafe {
        *width = f.width() as i32;
        *height = f.height() as i32;
    }
    true
}
/// # Safety
/// `out` must hold `stride` × `height` bytes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn fc_frame_rgb(n: i32, out: *mut u8, stride: i32, width: i32, height: i32) -> bool {
    let Some((Some(f), _)) = view(n).map(|v| v.latest()) else { return false };
    if (f.width() as i32, f.height() as i32) != (width, height) || stride < width * 4 {
        return false;
    }
    let Ok(p) = f.to_rgb() else { return false };
    // SAFETY: as documented.
    let out = unsafe { std::slice::from_raw_parts_mut(out, stride as usize * height as usize) };
    for (row, src) in out.chunks_mut(stride as usize).zip(p.px.chunks(width as usize * 3)) {
        for (d, s) in row.chunks_exact_mut(4).zip(src.chunks_exact(3)) {
            d.copy_from_slice(&[s[2], s[1], s[0], 255]);
        }
    }
    true
}

/// Reads one line from standard input for the tests; -1 at the end.
/// # Safety
/// `out` must hold `size` bytes.
#[cfg(feature = "testing")]
#[unsafe(no_mangle)]
pub unsafe extern "C" fn fc_test_line(out: *mut u8, size: i32) -> i32 {
    let mut l = vec![];
    let mut b = [0u8];
    use std::io::Read;
    // One byte at a time: a buffered reader would swallow lines the notifier then never reports.
    #[cfg(unix)]
    let mut f = {
        use std::os::fd::FromRawFd;
        std::mem::ManuallyDrop::new(unsafe { std::fs::File::from_raw_fd(0) })
    };
    #[cfg(windows)]
    let mut f = std::io::stdin();
    loop {
        match f.read(&mut b) {
            Ok(1) if b[0] == b'\n' => break,
            Ok(1) => l.push(b[0]),
            _ if l.is_empty() => return -1,
            _ => break,
        }
    }
    let n = l.len().min(size as usize);
    // SAFETY: as documented.
    unsafe { std::ptr::copy_nonoverlapping(l.as_ptr(), out, n) };
    n as i32
}
